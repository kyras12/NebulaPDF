package nebulapdf;

import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Arrays;

/**
 * Something the user added to a page. Coordinates are PDF points (1/72 inch) measured from the
 * top-left corner of the page as it is shown on screen.
 */
abstract class Element {

    abstract Rectangle2D bounds();

    abstract void paint(Graphics2D g);

    abstract boolean hit(Point2D p, double tolerance);

    abstract void moveBy(double dx, double dy);

    /** Stretch this element so that its box goes from {@code from} to {@code to}. */
    abstract void resize(Rectangle2D from, Rectangle2D to);

    /** The page was turned 90 degrees clockwise; {@code oldHeight} is the page height before turning. */
    abstract void rotatePage(double oldHeight);

    abstract void write(PdfSession.PdfOut out) throws IOException;

    abstract Element copy();

    boolean keepsAspect() {
        return false;
    }

    Color color() {
        return null;
    }

    void setColor(Color c) {
    }

    float lineWidth() {
        return 0;
    }

    void setLineWidth(float w) {
    }

    // --- helpers ---

    static double mapX(double v, Rectangle2D from, Rectangle2D to) {
        if (from.getWidth() < 1e-9) return v - from.getX() + to.getX();
        return to.getX() + (v - from.getX()) * to.getWidth() / from.getWidth();
    }

    static double mapY(double v, Rectangle2D from, Rectangle2D to) {
        if (from.getHeight() < 1e-9) return v - from.getY() + to.getY();
        return to.getY() + (v - from.getY()) * to.getHeight() / from.getHeight();
    }

    static Rectangle2D.Double rotateRect(Rectangle2D r, double oldHeight) {
        return new Rectangle2D.Double(oldHeight - r.getMaxY(), r.getX(), r.getHeight(), r.getWidth());
    }

    /** Moves a left edge so that something {@code w} wide stays on a page {@code pageW} wide, if it fits. */
    static double keepInside(double left, double w, double pageW) {
        if (w >= pageW) return (pageW - w) / 2;
        return Math.max(0, Math.min(left, pageW - w));
    }

    static Rectangle2D.Double grow(Rectangle2D r, double d) {
        return new Rectangle2D.Double(r.getX() - d, r.getY() - d, r.getWidth() + 2 * d, r.getHeight() + 2 * d);
    }

    static Rectangle2D.Double rect(double x1, double y1, double x2, double y2) {
        return new Rectangle2D.Double(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1));
    }

    static Path2D smoothPath(double[] xs, double[] ys, int n) {
        Path2D.Double p = new Path2D.Double();
        if (n == 0) return p;
        p.moveTo(xs[0], ys[0]);
        if (n == 1) {
            p.lineTo(xs[0], ys[0]);
            return p;
        }
        if (n == 2) {
            p.lineTo(xs[1], ys[1]);
            return p;
        }
        for (int i = 1; i < n - 1; i++) {
            p.quadTo(xs[i], ys[i], (xs[i] + xs[i + 1]) / 2, (ys[i] + ys[i + 1]) / 2);
        }
        p.lineTo(xs[n - 1], ys[n - 1]);
        return p;
    }

    /** Freehand drawing. */
    static final class Ink extends Element {
        double[] xs = new double[32], ys = new double[32];
        int n;
        Color color;
        float width;

        Ink(Color color, float width) {
            this.color = color;
            this.width = width;
        }

        void add(double x, double y) {
            if (n == xs.length) {
                xs = Arrays.copyOf(xs, n * 2);
                ys = Arrays.copyOf(ys, n * 2);
            }
            xs[n] = x;
            ys[n] = y;
            n++;
        }

        Path2D path() {
            return smoothPath(xs, ys, n);
        }

        @Override
        Rectangle2D bounds() {
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                minX = Math.min(minX, xs[i]);
                minY = Math.min(minY, ys[i]);
                maxX = Math.max(maxX, xs[i]);
                maxY = Math.max(maxY, ys[i]);
            }
            double p = width / 2.0;
            return new Rectangle2D.Double(minX - p, minY - p, maxX - minX + 2 * p, maxY - minY + 2 * p);
        }

        @Override
        void paint(Graphics2D g) {
            g.setColor(color);
            g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path());
        }

        @Override
        boolean hit(Point2D p, double tol) {
            double lim = width / 2.0 + tol;
            if (n == 1) return p.distance(xs[0], ys[0]) <= lim;
            for (int i = 0; i + 1 < n; i++) {
                if (Line2D.ptSegDist(xs[i], ys[i], xs[i + 1], ys[i + 1], p.getX(), p.getY()) <= lim) return true;
            }
            return false;
        }

        @Override
        void moveBy(double dx, double dy) {
            for (int i = 0; i < n; i++) {
                xs[i] += dx;
                ys[i] += dy;
            }
        }

        @Override
        void resize(Rectangle2D from, Rectangle2D to) {
            for (int i = 0; i < n; i++) {
                xs[i] = mapX(xs[i], from, to);
                ys[i] = mapY(ys[i], from, to);
            }
        }

        @Override
        void rotatePage(double oldHeight) {
            for (int i = 0; i < n; i++) {
                double x = xs[i];
                xs[i] = oldHeight - ys[i];
                ys[i] = x;
            }
        }

        @Override
        void write(PdfSession.PdfOut out) throws IOException {
            PDPageContentStream cs = out.cs;
            cs.setStrokingColor(color);
            cs.setLineWidth(width);
            cs.setLineCapStyle(1);
            cs.setLineJoinStyle(1);
            out.path(path());
            cs.stroke();
        }

        @Override
        Element copy() {
            Ink c = new Ink(color, width);
            c.xs = Arrays.copyOf(xs, Math.max(n, 2));
            c.ys = Arrays.copyOf(ys, Math.max(n, 2));
            c.n = n;
            return c;
        }

        @Override
        Color color() {
            return color;
        }

        @Override
        void setColor(Color c) {
            color = c;
        }

        @Override
        float lineWidth() {
            return width;
        }

        @Override
        void setLineWidth(float w) {
            width = w;
        }
    }

    /** A filled rectangle: a see-through highlight, or an opaque white-out cover. */
    static final class Fill extends Element {
        enum Kind { HIGHLIGHT, WHITEOUT }

        final Kind kind;
        Rectangle2D.Double r;
        Color color;

        Fill(Kind kind, Rectangle2D r, Color color) {
            this.kind = kind;
            this.r = new Rectangle2D.Double(r.getX(), r.getY(), r.getWidth(), r.getHeight());
            this.color = color;
        }

        @Override
        Rectangle2D bounds() {
            return (Rectangle2D) r.clone();
        }

        @Override
        void paint(Graphics2D g) {
            g.setColor(color);
            if (kind == Kind.HIGHLIGHT) {
                Composite old = g.getComposite();
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.42f));
                g.fill(r);
                g.setComposite(old);
            } else {
                g.fill(r);
            }
        }

        @Override
        boolean hit(Point2D p, double tol) {
            return grow(r, tol).contains(p);
        }

        @Override
        void moveBy(double dx, double dy) {
            r.x += dx;
            r.y += dy;
        }

        @Override
        void resize(Rectangle2D from, Rectangle2D to) {
            r.setRect(to);
        }

        @Override
        void rotatePage(double oldHeight) {
            r = rotateRect(r, oldHeight);
        }

        @Override
        void write(PdfSession.PdfOut out) throws IOException {
            if (kind == Kind.HIGHLIGHT) out.alpha(0.5f, 1f, true);
            out.cs.setNonStrokingColor(color);
            out.cs.addRect((float) r.x, out.y(r.getMaxY()), (float) r.width, (float) r.height);
            out.cs.fill();
        }

        @Override
        Element copy() {
            return new Fill(kind, r, color);
        }

        @Override
        Color color() {
            return color;
        }

        @Override
        void setColor(Color c) {
            color = c;
        }
    }

    /** Rectangle, ellipse, line or arrow outline. */
    static final class Figure extends Element {
        enum Kind { RECT, ELLIPSE, LINE, ARROW }

        final Kind kind;
        double x1, y1, x2, y2;
        Color color;
        float width;

        Figure(Kind kind, double x1, double y1, double x2, double y2, Color color, float width) {
            this.kind = kind;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.color = color;
            this.width = width;
        }

        boolean isLine() {
            return kind == Kind.LINE || kind == Kind.ARROW;
        }

        double length() {
            return Math.hypot(x2 - x1, y2 - y1);
        }

        boolean bigEnough() {
            return isLine() ? length() >= 4 : Math.abs(x2 - x1) >= 3 && Math.abs(y2 - y1) >= 3;
        }

        private double headLength() {
            return Math.min(Math.max(10, width * 3.5), Math.max(length(), 0.01));
        }

        Path2D head() {
            double len = Math.max(length(), 1e-6);
            double ux = (x2 - x1) / len, uy = (y2 - y1) / len;
            double hl = headLength(), hw = hl * 0.55;
            double bx = x2 - ux * hl, by = y2 - uy * hl;
            Path2D.Double p = new Path2D.Double();
            p.moveTo(x2, y2);
            p.lineTo(bx - uy * hw, by + ux * hw);
            p.lineTo(bx + uy * hw, by - ux * hw);
            p.closePath();
            return p;
        }

        java.awt.Shape outline() {
            return switch (kind) {
                case RECT -> rect(x1, y1, x2, y2);
                case ELLIPSE -> {
                    Rectangle2D r = rect(x1, y1, x2, y2);
                    yield new Ellipse2D.Double(r.getX(), r.getY(), r.getWidth(), r.getHeight());
                }
                case LINE -> new Line2D.Double(x1, y1, x2, y2);
                case ARROW -> {
                    double len = Math.max(length(), 1e-6);
                    double back = headLength() * 0.8;
                    yield new Line2D.Double(x1, y1, x2 - (x2 - x1) / len * back, y2 - (y2 - y1) / len * back);
                }
            };
        }

        @Override
        Rectangle2D bounds() {
            double pad = width / 2.0 + (kind == Kind.ARROW ? headLength() * 0.55 : 0);
            return grow(rect(x1, y1, x2, y2), pad);
        }

        @Override
        void paint(Graphics2D g) {
            g.setColor(color);
            g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(outline());
            if (kind == Kind.ARROW && length() > 0.5) g.fill(head());
        }

        @Override
        boolean hit(Point2D p, double tol) {
            if (isLine()) return Line2D.ptSegDist(x1, y1, x2, y2, p.getX(), p.getY()) <= width / 2.0 + tol + 2;
            return grow(rect(x1, y1, x2, y2), width / 2.0 + tol).contains(p);
        }

        @Override
        void moveBy(double dx, double dy) {
            x1 += dx;
            x2 += dx;
            y1 += dy;
            y2 += dy;
        }

        @Override
        void resize(Rectangle2D from, Rectangle2D to) {
            x1 = mapX(x1, from, to);
            x2 = mapX(x2, from, to);
            y1 = mapY(y1, from, to);
            y2 = mapY(y2, from, to);
        }

        @Override
        void rotatePage(double oldHeight) {
            double ax = x1, bx = x2;
            x1 = oldHeight - y1;
            y1 = ax;
            x2 = oldHeight - y2;
            y2 = bx;
        }

        @Override
        void write(PdfSession.PdfOut out) throws IOException {
            PDPageContentStream cs = out.cs;
            cs.setStrokingColor(color);
            cs.setLineWidth(width);
            cs.setLineCapStyle(1);
            cs.setLineJoinStyle(1);
            out.path(outline());
            cs.stroke();
            if (kind == Kind.ARROW && length() > 0.5) {
                cs.setNonStrokingColor(color);
                out.path(head());
                cs.fill();
            }
        }

        @Override
        Element copy() {
            return new Figure(kind, x1, y1, x2, y2, color, width);
        }

        @Override
        Color color() {
            return color;
        }

        @Override
        void setColor(Color c) {
            color = c;
        }

        @Override
        float lineWidth() {
            return width;
        }

        @Override
        void setLineWidth(float w) {
            width = w;
        }
    }

    /**
     * Typed text. When it replaces text that was already in the PDF, {@code cover} hides the
     * original words underneath.
     */
    static final class Text extends Element {
        String text = "";
        double x, y;
        float size;
        FontRegistry.Family family;
        boolean bold;
        Color color;
        Rectangle2D.Double cover;
        Color coverColor;

        Text(FontRegistry.Family family, boolean bold, float size, Color color) {
            this.family = family;
            this.bold = bold;
            this.size = size;
            this.color = color;
        }

        Font font() {
            return FontRegistry.awt(family, bold, size);
        }

        FontRegistry.Metrics metrics() {
            return FontRegistry.metrics(family, bold);
        }

        String[] lines() {
            return text.split("\n", -1);
        }

        double lineHeight() {
            return metrics().lineHeight() * size;
        }

        double textWidth() {
            Font f = font();
            double w = 0;
            for (String l : lines()) w = Math.max(w, f.getStringBounds(l, FontRegistry.FRC).getWidth());
            return w;
        }

        @Override
        Rectangle2D bounds() {
            return new Rectangle2D.Double(x, y, Math.max(textWidth(), size * 0.6), lines().length * lineHeight());
        }

        void paintCover(Graphics2D g) {
            if (cover != null) {
                g.setColor(coverColor);
                g.fill(cover);
            }
        }

        @Override
        void paint(Graphics2D g) {
            paintCover(g);
            g.setFont(font());
            g.setColor(color);
            FontRegistry.Metrics m = metrics();
            String[] ls = lines();
            for (int i = 0; i < ls.length; i++) {
                if (ls[i].isEmpty()) continue;
                g.drawString(ls[i], (float) x, (float) (y + (m.ascent() + i * m.lineHeight()) * size));
            }
        }

        @Override
        boolean hit(Point2D p, double tol) {
            return grow(bounds(), tol).contains(p);
        }

        @Override
        void moveBy(double dx, double dy) {
            x += dx;
            y += dy;
        }

        @Override
        void resize(Rectangle2D from, Rectangle2D to) {
            if (from.getHeight() > 1e-6) {
                size = (float) Math.max(4, Math.min(400, size * to.getHeight() / from.getHeight()));
            }
            x = to.getX();
            y = to.getY();
        }

        @Override
        void rotatePage(double oldHeight) {
            // Text stays upright so it can still be read and edited; only its position turns with the page.
            Rectangle2D b = bounds();
            double cx = oldHeight - b.getCenterY(), cy = b.getCenterX();
            x = keepInside(cx - b.getWidth() / 2, b.getWidth(), oldHeight);
            y = cy - b.getHeight() / 2;
            if (cover != null) cover = rotateRect(cover, oldHeight);
        }

        @Override
        void write(PdfSession.PdfOut out) throws IOException {
            PDPageContentStream cs = out.cs;
            if (cover != null) {
                cs.setNonStrokingColor(coverColor);
                cs.addRect((float) cover.x, out.y(cover.getMaxY()), (float) cover.width, (float) cover.height);
                cs.fill();
            }
            PDFont f = out.font(family, bold);
            FontRegistry.Metrics m = metrics();
            cs.setNonStrokingColor(color);
            String[] ls = lines();
            for (int i = 0; i < ls.length; i++) {
                String s = FontRegistry.sanitize(f, ls[i]);
                if (s.isEmpty()) continue;
                cs.beginText();
                cs.setFont(f, size);
                cs.newLineAtOffset((float) x, out.y(y + (m.ascent() + i * m.lineHeight()) * size));
                cs.showText(s);
                cs.endText();
            }
        }

        @Override
        Element copy() {
            Text t = new Text(family, bold, size, color);
            t.text = text;
            t.x = x;
            t.y = y;
            t.cover = cover == null ? null : (Rectangle2D.Double) cover.clone();
            t.coverColor = coverColor;
            return t;
        }

        @Override
        boolean keepsAspect() {
            return true;
        }

        @Override
        Color color() {
            return color;
        }

        @Override
        void setColor(Color c) {
            color = c;
        }
    }

    /** A picture or signature. */
    static final class Picture extends Element {
        final BufferedImage image;
        final BufferedImage preview;
        final byte[] jpeg;
        final boolean photo;
        double x, y, w, h;

        Picture(BufferedImage image, byte[] jpeg, boolean photo) {
            this(image, ImageUtil.preview(image, 1600), jpeg, photo);
        }

        private Picture(BufferedImage image, BufferedImage preview, byte[] jpeg, boolean photo) {
            this.image = image;
            this.preview = preview;
            this.jpeg = jpeg;
            this.photo = photo;
        }

        @Override
        Rectangle2D bounds() {
            return new Rectangle2D.Double(x, y, w, h);
        }

        @Override
        void paint(Graphics2D g) {
            AffineTransform at = new AffineTransform();
            at.translate(x, y);
            at.scale(w / preview.getWidth(), h / preview.getHeight());
            Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(preview, at, null);
            if (old != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
        }

        @Override
        boolean hit(Point2D p, double tol) {
            return grow(bounds(), tol).contains(p);
        }

        @Override
        void moveBy(double dx, double dy) {
            x += dx;
            y += dy;
        }

        @Override
        void resize(Rectangle2D from, Rectangle2D to) {
            x = to.getX();
            y = to.getY();
            w = Math.max(2, to.getWidth());
            h = Math.max(2, to.getHeight());
        }

        @Override
        void rotatePage(double oldHeight) {
            double cx = oldHeight - (y + h / 2), cy = x + w / 2;
            x = keepInside(cx - w / 2, w, oldHeight);
            y = cy - h / 2;
        }

        @Override
        void write(PdfSession.PdfOut out) throws IOException {
            PDImageXObject xo = out.image(this);
            out.cs.drawImage(xo, (float) x, out.y(y + h), (float) w, (float) h);
        }

        @Override
        Element copy() {
            Picture p = new Picture(image, preview, jpeg, photo);
            p.x = x;
            p.y = y;
            p.w = w;
            p.h = h;
            return p;
        }

        @Override
        boolean keepsAspect() {
            return true;
        }
    }
}
