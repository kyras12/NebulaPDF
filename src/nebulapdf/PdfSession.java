package nebulapdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * An open document: the original file (kept unchanged in memory), the pages shown in the editor,
 * a background thread that draws pages, and the code that writes the edited PDF.
 */
final class PdfSession {

    /** The PDF's author has blocked changes. */
    static final class LockedException extends IOException {
        LockedException() {
            super("This PDF is protected against changes.");
        }
    }

    /** Everything needed to save one page, copied so saving can run in the background. */
    record PagePlan(int srcIndex, float baseW, float baseH, int rotation, double height, List<Element> elements) {}

    final File sourceFile;
    String displayName;
    File saveTarget;
    final List<PageModel> pages = new ArrayList<>();

    private final byte[] sourceBytes;
    private final String password;
    private final PDDocument doc;
    private final PDFRenderer renderer;
    private final Worker worker = new Worker();
    private final LinkedHashMap<PageModel, Boolean> imageLru = new LinkedHashMap<>(16, 0.75f, true);
    private final LinkedHashMap<PageModel, Boolean> thumbLru = new LinkedHashMap<>(16, 0.75f, true);

    private PdfSession(File file, byte[] bytes, String password, PDDocument doc, String name) {
        this.sourceFile = file;
        this.sourceBytes = bytes;
        this.password = password == null ? "" : password;
        this.doc = doc;
        this.displayName = name;
        if (doc != null) {
            renderer = new PDFRenderer(doc);
            renderer.setSubsamplingAllowed(true);
        } else {
            renderer = null;
        }
    }

    static PdfSession open(File file, byte[] bytes, String password) throws IOException {
        PDDocument d = Loader.loadPDF(bytes, password);
        try {
            if (d.isEncrypted() && !d.getCurrentAccessPermission().canModify()) throw new LockedException();
            int n = d.getNumberOfPages();
            if (n == 0) throw new IOException("This PDF has no pages.");
            PdfSession s = new PdfSession(file, bytes, password, d, file.getName());
            for (int i = 0; i < n; i++) {
                PDPage p = d.getPage(i);
                PDRectangle cb = p.getCropBox();
                s.pages.add(new PageModel(i, cb.getWidth(), cb.getHeight(), p.getRotation()));
            }
            return s;
        } catch (IOException | RuntimeException e) {
            d.close();
            throw e;
        }
    }

    static PdfSession blank() {
        PdfSession s = new PdfSession(null, null, "", null, I18n.t("Untitled") + ".pdf");
        String country = Locale.getDefault().getCountry();
        boolean letter = country.equals("US") || country.equals("CA") || country.equals("MX") || country.equals("PH");
        s.pages.add(letter ? new PageModel(-1, 612, 792, 0) : new PageModel(-1, 595.28f, 841.89f, 0));
        return s;
    }

    /** Builds PDFBox's list of system fonts early, so the first PDF opens faster. */
    static void warmUpFonts() {
        Thread t = new Thread(() -> {
            try {
                FontMappers.instance().getFontBoxFont("Helvetica", null);
            } catch (Throwable ignored) {
                // only a speed-up
            }
        }, "font-warmup");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    void close() {
        worker.shutdown(() -> {
            try {
                if (doc != null) doc.close();
            } catch (IOException ignored) {
                // nothing useful to do
            }
        });
    }

    // ------------------------------------------------------------------ rendering

    /** Keeps very large pages from using huge amounts of memory. */
    double clampScale(PageModel pm, double scale) {
        double maxPixels = 24e6;
        double area = (double) pm.baseW * pm.baseH;
        if (area * scale * scale > maxPixels) scale = Math.sqrt(maxPixels / area);
        return Math.round(scale * 1000) / 1000.0;
    }

    void requestRender(PageModel pm, double scale, Runnable onDone) {
        int rot = pm.rotation;
        if (pm.renderPending && pm.pendingScale == scale && pm.pendingRotation == rot) return;
        pm.renderPending = true;
        pm.pendingScale = scale;
        pm.pendingRotation = rot;
        worker.submit(true, () -> {
            BufferedImage img;
            try {
                img = renderPage(pm, scale, rot);
            } catch (Throwable t) {
                img = errorImage(pm, scale, rot);
            }
            BufferedImage done = img;
            SwingUtilities.invokeLater(() -> {
                if (pm.pendingScale != scale || pm.pendingRotation != rot) return; // a newer request replaced this one
                pm.renderPending = false;
                pm.image = done;
                pm.imageScale = scale;
                pm.imageRotation = rot;
                touch(imageLru, pm, 14, true);
                onDone.run();
            });
        }, () -> pm.visible && pm.pendingScale == scale, () -> SwingUtilities.invokeLater(() -> {
            if (pm.pendingScale == scale && pm.pendingRotation == rot) pm.renderPending = false;
        }));
    }

    /** Marks a page image as recently used so it is kept in memory. */
    void touchImage(PageModel pm) {
        if (imageLru.containsKey(pm)) imageLru.get(pm);
    }

    void requestThumb(PageModel pm, double scale, Runnable onDone) {
        if (pm.thumbPending) return;
        pm.thumbPending = true;
        int rot = pm.rotation;
        worker.submit(false, () -> {
            BufferedImage img;
            try {
                img = renderPage(pm, scale, rot);
            } catch (Throwable t) {
                img = errorImage(pm, scale, rot);
            }
            BufferedImage done = img;
            SwingUtilities.invokeLater(() -> {
                pm.thumbPending = false;
                pm.thumb = done;
                pm.thumbRotation = rot;
                touch(thumbLru, pm, 400, false);
                onDone.run();
            });
        }, null, null);
    }

    void requestGlyphs(PageModel pm, Runnable onDone) {
        if (pm.glyphs != null || pm.glyphsPending) return;
        if (pm.srcIndex < 0 || doc == null) {
            pm.glyphs = List.of();
            return;
        }
        pm.glyphsPending = true;
        worker.submit(true, () -> {
            List<PageModel.TextGlyph> g = extractGlyphs(pm.srcIndex);
            SwingUtilities.invokeLater(() -> {
                pm.glyphs = g;
                pm.glyphsPending = false;
                onDone.run();
            });
        }, null, null);
    }

    private static void touch(LinkedHashMap<PageModel, Boolean> lru, PageModel pm, int max, boolean image) {
        lru.put(pm, Boolean.TRUE);
        Iterator<PageModel> it = lru.keySet().iterator();
        while (lru.size() > max && it.hasNext()) {
            PageModel old = it.next();
            it.remove();
            if (image) old.image = null;
            else old.thumb = null;
        }
    }

    /** Runs on the render thread only. */
    private BufferedImage renderPage(PageModel pm, double scale, int rot) throws IOException {
        if (pm.srcIndex < 0 || renderer == null) {
            int w = Math.max(1, (int) Math.round(pm.baseW * scale)), h = Math.max(1, (int) Math.round(pm.baseH * scale));
            boolean swap = rot % 180 != 0;
            BufferedImage img = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, img.getWidth(), img.getHeight());
            g.dispose();
            return img;
        }
        BufferedImage img = renderer.renderImage(pm.srcIndex, (float) scale, ImageType.RGB);
        int extra = ((rot - pm.baseRotation) % 360 + 360) % 360;
        return extra == 0 ? img : rotateImage(img, extra);
    }

    private static BufferedImage rotateImage(BufferedImage img, int degrees) {
        int w = img.getWidth(), h = img.getHeight();
        boolean swap = degrees % 180 != 0;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        switch (degrees) {
            case 90 -> {
                g.translate(h, 0);
                g.rotate(Math.PI / 2);
            }
            case 180 -> {
                g.translate(w, h);
                g.rotate(Math.PI);
            }
            case 270 -> {
                g.translate(0, w);
                g.rotate(-Math.PI / 2);
            }
            default -> { }
        }
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return out;
    }

    private static BufferedImage errorImage(PageModel pm, double scale, int rot) {
        double w = (rot % 180 == 0 ? pm.baseW : pm.baseH) * scale, h = (rot % 180 == 0 ? pm.baseH : pm.baseW) * scale;
        BufferedImage img = new BufferedImage(Math.max(1, (int) w), Math.max(1, (int) h), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setColor(Theme.MUTED);
        g.setFont(Theme.font(Font.PLAIN, (float) Math.max(8, 13 * scale)));
        String msg = I18n.t("This page couldn't be displayed");
        int tw = g.getFontMetrics().stringWidth(msg);
        g.drawString(msg, (img.getWidth() - tw) / 2, img.getHeight() / 2);
        g.dispose();
        return img;
    }

    /** Runs on the render thread only. */
    private List<PageModel.TextGlyph> extractGlyphs(int index) {
        List<PageModel.TextGlyph> out = new ArrayList<>();
        try {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    for (TextPosition tp : positions) out.add(PageModel.TextGlyph.of(tp));
                }
            };
            stripper.setStartPage(index + 1);
            stripper.setEndPage(index + 1);
            stripper.getText(doc);
        } catch (Exception | LinkageError e) {
            // Text we can't read simply can't be clicked to edit; everything else still works.
        }
        return out;
    }

    // ------------------------------------------------------------------ saving

    List<PagePlan> plan() {
        List<PagePlan> plan = new ArrayList<>();
        for (PageModel pm : pages) {
            List<Element> copies = new ArrayList<>();
            for (Element e : pm.elements) copies.add(e.copy());
            plan.add(new PagePlan(pm.srcIndex, pm.baseW, pm.baseH, pm.rotation, pm.height(), copies));
        }
        return plan;
    }

    /** Writes the edited PDF. Safe to call from a background thread. */
    void write(List<PagePlan> plan, File out) throws IOException {
        PDDocument d = sourceBytes != null ? Loader.loadPDF(sourceBytes, password) : new PDDocument();
        try {
            List<PDPage> original = new ArrayList<>();
            for (PDPage p : d.getPages()) original.add(p);

            List<PDPage> finalPages = new ArrayList<>();
            for (PagePlan pp : plan) {
                PDPage p = pp.srcIndex() >= 0 ? original.get(pp.srcIndex()) : new PDPage(new PDRectangle(pp.baseW(), pp.baseH()));
                finalPages.add(p);
            }
            if (!finalPages.equals(original)) {
                // Pages may inherit settings from their parent; copy them onto the page before re-ordering.
                for (PDPage p : original) {
                    COSDictionary dict = p.getCOSObject();
                    for (COSName key : new COSName[]{COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE}) {
                        if (!dict.containsKey(key)) {
                            COSBase inherited = PDPageTree.getInheritableAttribute(dict, key);
                            if (inherited != null) dict.setItem(key, inherited);
                        }
                    }
                }
                PDPageTree tree = d.getPages();
                for (PDPage p : original) tree.remove(p);
                for (PDPage p : finalPages) tree.add(p);
            }
            for (int i = 0; i < plan.size(); i++) finalPages.get(i).setRotation(plan.get(i).rotation());

            Map<String, PDFont> fonts = new HashMap<>();
            Map<BufferedImage, PDImageXObject> images = new IdentityHashMap<>();
            for (int i = 0; i < plan.size(); i++) {
                PagePlan pp = plan.get(i);
                if (pp.elements().isEmpty()) continue;
                PDPage page = finalPages.get(i);
                try (PDPageContentStream cs = new PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.saveGraphicsState();
                    cs.transform(displayToUser(pp.rotation(), page.getCropBox()));
                    PdfOut o = new PdfOut(d, cs, (float) pp.height(), fonts, images);
                    for (Element e : pp.elements()) {
                        cs.saveGraphicsState();
                        e.write(o);
                        cs.restoreGraphicsState();
                    }
                    cs.restoreGraphicsState();
                }
            }

            if (d.isEncrypted()) {
                // Keep the file protected the same way it was.
                StandardProtectionPolicy policy;
                if (password.isEmpty()) {
                    AccessPermission perms = new AccessPermission(d.getCurrentAccessPermission().getPermissionBytes());
                    policy = new StandardProtectionPolicy(UUID.randomUUID().toString(), "", perms);
                } else {
                    policy = new StandardProtectionPolicy(password, password, new AccessPermission());
                }
                policy.setEncryptionKeyLength(128);
                policy.setPreferAES(true);
                d.protect(policy);
            }

            // Write to a temporary file first so a failed save never damages an existing file.
            File target = out.getAbsoluteFile();
            File tmp = new File(target.getParentFile(), target.getName() + ".saving");
            d.save(tmp);
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp.toPath());
            }
        } finally {
            d.close();
        }
    }

    /**
     * Maps screen coordinates (points, origin bottom-left of the page as shown) into the page's own
     * PDF coordinates, taking the page rotation into account.
     */
    static Matrix displayToUser(int rot, PDRectangle cb) {
        float w = cb.getWidth(), h = cb.getHeight(), ox = cb.getLowerLeftX(), oy = cb.getLowerLeftY();
        return switch (rot) {
            case 90 -> new Matrix(0, 1, -1, 0, w + ox, oy);
            case 180 -> new Matrix(-1, 0, 0, -1, w + ox, h + oy);
            case 270 -> new Matrix(0, -1, 1, 0, ox, h + oy);
            default -> new Matrix(1, 0, 0, 1, ox, oy);
        };
    }

    /** What elements use to write themselves into a page. */
    static final class PdfOut {
        final PDDocument doc;
        final PDPageContentStream cs;
        final float pageHeight;
        private final Map<String, PDFont> fonts;
        private final Map<BufferedImage, PDImageXObject> images;

        PdfOut(PDDocument doc, PDPageContentStream cs, float pageHeight, Map<String, PDFont> fonts,
               Map<BufferedImage, PDImageXObject> images) {
            this.doc = doc;
            this.cs = cs;
            this.pageHeight = pageHeight;
            this.fonts = fonts;
            this.images = images;
        }

        /** Converts a top-down screen y into a bottom-up PDF y. */
        float y(double screenY) {
            return (float) (pageHeight - screenY);
        }

        PDFont font(FontRegistry.Family family, boolean bold) throws IOException {
            String k = family.name() + (bold ? "-bold" : "");
            PDFont f = fonts.get(k);
            if (f == null) {
                f = FontRegistry.pdfFont(doc, family, bold);
                fonts.put(k, f);
            }
            return f;
        }

        PDImageXObject image(Element.Picture p) throws IOException {
            PDImageXObject xo = images.get(p.image);
            if (xo == null) {
                if (p.jpeg != null) {
                    xo = JPEGFactory.createFromByteArray(doc, p.jpeg);
                } else if (p.photo && !p.image.getColorModel().hasAlpha()) {
                    xo = JPEGFactory.createFromImage(doc, p.image, 0.9f);
                } else {
                    xo = LosslessFactory.createFromImage(doc, p.image);
                }
                images.put(p.image, xo);
            }
            return xo;
        }

        void alpha(float fill, float stroke, boolean multiply) throws IOException {
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(fill);
            gs.setStrokingAlphaConstant(stroke);
            if (multiply) gs.setBlendMode(BlendMode.MULTIPLY);
            cs.setGraphicsStateParameters(gs);
        }

        /** Adds a Java2D shape (in screen coordinates) to the current PDF path. */
        void path(java.awt.Shape s) throws IOException {
            PathIterator it = s.getPathIterator(null);
            double[] c = new double[6];
            double cx = 0, cy = 0, sx = 0, sy = 0;
            while (!it.isDone()) {
                switch (it.currentSegment(c)) {
                    case PathIterator.SEG_MOVETO -> {
                        cs.moveTo((float) c[0], y(c[1]));
                        cx = sx = c[0];
                        cy = sy = c[1];
                    }
                    case PathIterator.SEG_LINETO -> {
                        cs.lineTo((float) c[0], y(c[1]));
                        cx = c[0];
                        cy = c[1];
                    }
                    case PathIterator.SEG_QUADTO -> {
                        double c1x = cx + 2.0 / 3 * (c[0] - cx), c1y = cy + 2.0 / 3 * (c[1] - cy);
                        double c2x = c[2] + 2.0 / 3 * (c[0] - c[2]), c2y = c[3] + 2.0 / 3 * (c[1] - c[3]);
                        cs.curveTo((float) c1x, y(c1y), (float) c2x, y(c2y), (float) c[2], y(c[3]));
                        cx = c[2];
                        cy = c[3];
                    }
                    case PathIterator.SEG_CUBICTO -> {
                        cs.curveTo((float) c[0], y(c[1]), (float) c[2], y(c[3]), (float) c[4], y(c[5]));
                        cx = c[4];
                        cy = c[5];
                    }
                    case PathIterator.SEG_CLOSE -> {
                        cs.closePath();
                        cx = sx;
                        cy = sy;
                    }
                    default -> { }
                }
                it.next();
            }
        }
    }

    // ------------------------------------------------------------------ background thread

    /** One thread does all PDF reading and drawing, newest requests first. */
    private static final class Worker {
        private record Task(Runnable run, BooleanSupplier wanted, Runnable cancelled) {}

        private final ArrayDeque<Task> high = new ArrayDeque<>();
        private final ArrayDeque<Task> low = new ArrayDeque<>();
        private boolean closed;

        Worker() {
            Thread t = new Thread(this::loop, "pdf-render");
            t.setDaemon(true);
            t.start();
        }

        synchronized void submit(boolean urgent, Runnable run, BooleanSupplier wanted, Runnable cancelled) {
            if (closed) return;
            (urgent ? high : low).addLast(new Task(run, wanted, cancelled));
            notifyAll();
        }

        synchronized void shutdown(Runnable last) {
            high.clear();
            low.clear();
            high.addLast(new Task(last, null, null));
            closed = true;
            notifyAll();
        }

        private void loop() {
            while (true) {
                Task task;
                synchronized (this) {
                    while (high.isEmpty() && low.isEmpty()) {
                        if (closed) return;
                        try {
                            wait();
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    task = !high.isEmpty() ? high.pollLast() : low.pollLast();
                }
                if (task.wanted() != null && !task.wanted().getAsBoolean()) {
                    if (task.cancelled() != null) task.cancelled().run();
                    continue;
                }
                try {
                    task.run().run();
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
        }
    }
}
