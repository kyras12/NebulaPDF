package nebulapdf;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One page in the editor: where it came from in the original file, how it is turned, and what
 * the user added to it. Rendering caches are only touched on the Swing thread.
 */
final class PageModel {
    /** Index in the original PDF, or -1 for a blank page the user added. */
    final int srcIndex;
    /** Size of the (unrotated) visible page area in points. */
    final float baseW, baseH;
    /** The rotation stored in the original file (the renderer already applies this). */
    final int baseRotation;
    int rotation;
    List<Element> elements = new ArrayList<>();

    // Rendering caches (Swing thread only, apart from the volatile flags read by the render thread).
    BufferedImage image;
    double imageScale;
    int imageRotation;
    boolean renderPending;
    volatile double pendingScale;
    int pendingRotation;
    volatile boolean visible = true;
    BufferedImage thumb;
    int thumbRotation;
    boolean thumbPending;
    List<TextGlyph> glyphs;
    boolean glyphsPending;
    private List<TextRun> runs;
    private int runsRotation = -1;

    PageModel(int srcIndex, float baseW, float baseH, int rotation) {
        this.srcIndex = srcIndex;
        this.baseW = baseW;
        this.baseH = baseH;
        this.baseRotation = rotation;
        this.rotation = rotation;
    }

    double width() {
        return rotation % 180 == 0 ? baseW : baseH;
    }

    double height() {
        return rotation % 180 == 0 ? baseH : baseW;
    }

    boolean imageFresh() {
        return image != null && imageRotation == rotation;
    }

    /** Lines of existing text on the page, in screen coordinates, or null while still being read. */
    List<TextRun> runs() {
        if (glyphs == null) return null;
        if (runs == null || runsRotation != rotation) {
            runs = buildRuns(glyphs, rotation, baseW, baseH);
            runsRotation = rotation;
        }
        return runs;
    }

    /** One character of existing PDF text, in unrotated PDF space (origin bottom-left of the crop box). */
    record TextGlyph(float u, float v, float dirX, float dirY, float width, float size, float ascent, float descent,
                     String text, String fontName) {

        static TextGlyph of(TextPosition tp) {
            Matrix m = tp.getTextMatrix();
            float u = m.getTranslateX(), v = m.getTranslateY();
            float a = m.getValue(0, 0), b = m.getValue(0, 1);
            float len = (float) Math.hypot(a, b);
            if (len == 0) {
                a = 1;
                b = 0;
                len = 1;
            }
            float w = (float) Math.hypot(tp.getEndX() - u, tp.getEndY() - v);
            float size = m.getScalingFactorY();
            if (!(size > 0)) size = tp.getFontSizeInPt();
            float asc = 0.8f, desc = 0.2f;
            String name = "";
            PDFont f = tp.getFont();
            if (f != null) {
                if (f.getName() != null) name = f.getName();
                PDFontDescriptor fd = f.getFontDescriptor();
                if (fd != null) {
                    float fa = fd.getAscent() / 1000f, fdsc = Math.abs(fd.getDescent()) / 1000f;
                    if (fa > 0.5f && fa < 1.15f) asc = fa;
                    if (fdsc > 0.05f && fdsc < 0.4f) desc = fdsc;
                }
            }
            return new TextGlyph(u, v, a / len, b / len, w, size, asc, desc, tp.getUnicode(), name);
        }
    }

    /** A run of existing text on one line, in screen coordinates (points, top-left origin). */
    record TextRun(double x, double top, double w, double h, double baseline, double size, String text,
                   boolean bold, FontRegistry.Family family) {
        Rectangle2D box() {
            return new Rectangle2D.Double(x, top, w, h);
        }
    }

    /** Converts unrotated PDF coordinates to screen coordinates for a page shown with the given rotation. */
    static double[] toDisplay(double u, double v, int rot, double bw, double bh) {
        return switch (rot) {
            case 90 -> new double[]{v, u};
            case 180 -> new double[]{bw - u, v};
            case 270 -> new double[]{bh - v, bw - u};
            default -> new double[]{u, bh - v};
        };
    }

    static double[] dirToDisplay(double a, double b, int rot) {
        return switch (rot) {
            case 90 -> new double[]{b, a};
            case 180 -> new double[]{-a, b};
            case 270 -> new double[]{-b, -a};
            default -> new double[]{a, -b};
        };
    }

    static List<TextRun> buildRuns(List<TextGlyph> glyphs, int rot, float bw, float bh) {
        record G(double x, double y, double w, double size, double asc, double desc, String text, String font) {}

        List<G> gs = new ArrayList<>();
        for (TextGlyph t : glyphs) {
            if (t.text() == null || t.text().isBlank()) continue;
            if (t.size() < 1 || t.size() > 500) continue;
            double[] d = dirToDisplay(t.dirX(), t.dirY(), rot);
            if (d[0] < 0.985) continue; // only text running left-to-right on screen
            double[] o = toDisplay(t.u(), t.v(), rot, bw, bh);
            gs.add(new G(o[0], o[1], Math.max(t.width(), t.size() * 0.1), t.size(), t.ascent(), t.descent(), t.text(), t.fontName()));
        }
        gs.sort(Comparator.comparingDouble(G::y));

        List<List<G>> lines = new ArrayList<>();
        List<G> cur = null;
        double refY = 0, refSize = 0;
        for (G g : gs) {
            if (cur == null || Math.abs(g.y() - refY) > 0.35 * Math.max(g.size(), refSize)) {
                cur = new ArrayList<>();
                lines.add(cur);
                refY = g.y();
                refSize = g.size();
            }
            cur.add(g);
        }

        List<TextRun> out = new ArrayList<>();
        for (List<G> line : lines) {
            line.sort(Comparator.comparingDouble(G::x));
            List<G> run = new ArrayList<>();
            for (G g : line) {
                if (!run.isEmpty()) {
                    G prev = run.get(run.size() - 1);
                    double gap = g.x() - (prev.x() + prev.w());
                    double s = Math.max(prev.size(), g.size());
                    if (gap > 1.6 * s || Math.abs(g.size() - prev.size()) > 0.3 * s) {
                        out.add(makeRun(run.stream().map(x -> new double[]{x.x(), x.y(), x.w(), x.size(), x.asc(), x.desc()}).toList(),
                                run.stream().map(G::text).toList(), run.stream().map(G::font).toList()));
                        run = new ArrayList<>();
                    }
                }
                run.add(g);
            }
            if (!run.isEmpty()) {
                out.add(makeRun(run.stream().map(x -> new double[]{x.x(), x.y(), x.w(), x.size(), x.asc(), x.desc()}).toList(),
                        run.stream().map(G::text).toList(), run.stream().map(G::font).toList()));
            }
        }
        return out;
    }

    /** geo entries are {x, baselineY, width, size, ascent, descent}. */
    private static TextRun makeRun(List<double[]> geo, List<String> texts, List<String> fonts) {
        StringBuilder sb = new StringBuilder();
        double top = Double.MAX_VALUE, bottom = -Double.MAX_VALUE, right = -Double.MAX_VALUE;
        double[] prev = null;
        int boldCount = 0;
        for (int i = 0; i < geo.size(); i++) {
            double[] g = geo.get(i);
            if (prev != null) {
                double gap = g[0] - (prev[0] + prev[2]);
                if (gap > 0.2 * Math.max(prev[3], g[3]) && sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
            }
            sb.append(texts.get(i));
            top = Math.min(top, g[1] - g[4] * g[3]);
            bottom = Math.max(bottom, g[1] + g[5] * g[3]);
            right = Math.max(right, g[0] + g[2]);
            if (FontRegistry.looksBold(fonts.get(i))) boldCount++;
            prev = g;
        }
        double[] sizes = geo.stream().mapToDouble(g -> g[3]).sorted().toArray();
        double[] baselines = geo.stream().mapToDouble(g -> g[1]).sorted().toArray();
        double size = sizes[sizes.length / 2];
        double baseline = baselines[baselines.length / 2];
        double x = geo.get(0)[0];
        return new TextRun(x, top, right - x, bottom - top, baseline, size, sb.toString().trim(),
                boldCount * 2 > geo.size(), FontRegistry.guess(fonts.get(0)));
    }
}
