package nebulapdf;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Small vector icons drawn in code, so the app needs no image files and stays sharp at any screen scale. */
final class Icons {
    private Icons() {}

    interface Painter {
        void paint(Graphics2D g);
    }

    /** Draws on a 24x24 grid using the color it is given (or the current graphics color). */
    static final class VectorIcon implements Icon {
        private final int size;
        private final Painter painter;
        private final Color color;

        VectorIcon(int size, Painter painter, Color color) {
            this.size = size;
            this.painter = painter;
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            if (color != null) g.setColor(color);
            g.translate(x, y);
            double s = size / 24.0;
            g.scale(s, s);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            painter.paint(g);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }

    static Icon get(String name, int size) {
        return new VectorIcon(size, painter(name), null);
    }

    static Icon get(String name, int size, Color color) {
        return new VectorIcon(size, painter(name), color);
    }

    private static Path2D poly(boolean closed, double... p) {
        Path2D.Double path = new Path2D.Double();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i + 1 < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        if (closed) path.closePath();
        return path;
    }

    private static void line(Graphics2D g, double x1, double y1, double x2, double y2) {
        g.draw(new Line2D.Double(x1, y1, x2, y2));
    }

    private static Path2D star(double cx, double cy, double outer, double inner) {
        Path2D.Double p = new Path2D.Double();
        for (int i = 0; i < 8; i++) {
            double r = i % 2 == 0 ? outer : inner;
            double a = Math.toRadians(i * 45 - 90);
            double x = cx + r * Math.cos(a), y = cy + r * Math.sin(a);
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    private static Painter painter(String name) {
        return switch (name) {
            case "select" -> g -> g.draw(poly(true, 6, 3.5, 6, 18.5, 10, 14.8, 12.8, 20.5, 15.3, 19.3, 12.6, 13.7, 17.8, 13.7));
            case "text" -> g -> {
                line(g, 5, 5, 19, 5);
                line(g, 5, 5, 5, 7.5);
                line(g, 19, 5, 19, 7.5);
                line(g, 12, 5, 12, 19.5);
                line(g, 9, 19.5, 15, 19.5);
            };
            case "draw" -> g -> {
                g.draw(poly(true, 4, 20, 4.6, 15.6, 15.5, 4.7, 19.3, 8.5, 8.4, 19.4));
                line(g, 13.4, 6.8, 17.2, 10.6);
            };
            case "highlight" -> g -> {
                g.draw(poly(true, 6.4, 13.2, 14.6, 5, 19, 9.4, 10.8, 17.6));
                g.draw(poly(true, 6.4, 13.2, 10.8, 17.6, 7.6, 19.2, 4.8, 16.4));
                line(g, 13, 20.5, 20.5, 20.5);
            };
            case "shapes" -> g -> {
                g.draw(new Rectangle2D.Double(3.5, 10.5, 9.5, 9.5));
                g.draw(new Ellipse2D.Double(11, 3.5, 9.5, 9.5));
            };
            case "image" -> g -> {
                g.draw(new RoundRectangle2D.Double(3, 4.5, 18, 15, 4, 4));
                g.draw(new Ellipse2D.Double(7, 8, 3.4, 3.4));
                g.draw(poly(false, 3.5, 17, 9, 12, 13, 15.5, 15.5, 13.5, 20.5, 17.5));
            };
            case "sign" -> g -> {
                Path2D.Double p = new Path2D.Double();
                p.moveTo(3, 16);
                p.curveTo(5, 9, 7.5, 6, 8.5, 9);
                p.curveTo(9.5, 12, 7, 17, 9, 17);
                p.curveTo(11, 17, 12, 12, 13.5, 12.5);
                p.curveTo(15, 13, 14.5, 16, 16.5, 15.5);
                p.curveTo(18, 15, 19, 13.5, 21, 13.5);
                g.draw(p);
                line(g, 3, 20.5, 21, 20.5);
            };
            case "whiteout" -> g -> {
                g.draw(poly(true, 9, 19.5, 3.8, 14.3, 13.3, 4.8, 19.8, 11.3, 11.6, 19.5));
                line(g, 8.5, 9.6, 15, 16.1);
                line(g, 9, 19.5, 20, 19.5);
            };
            case "undo" -> Icons::undo;
            case "redo" -> g -> {
                g.translate(24, 0);
                g.scale(-1, 1);
                undo(g);
            };
            case "save" -> g -> {
                line(g, 12, 3.5, 12, 14.5);
                g.draw(poly(false, 7.5, 10, 12, 14.5, 16.5, 10));
                Path2D.Double p = new Path2D.Double();
                p.moveTo(4, 14.5);
                p.lineTo(4, 18.5);
                p.quadTo(4, 20.5, 6, 20.5);
                p.lineTo(18, 20.5);
                p.quadTo(20, 20.5, 20, 18.5);
                p.lineTo(20, 14.5);
                g.draw(p);
            };
            case "back" -> g -> {
                line(g, 19, 12, 5, 12);
                g.draw(poly(false, 11, 6, 5, 12, 11, 18));
            };
            case "plus" -> g -> {
                line(g, 12, 5, 12, 19);
                line(g, 5, 12, 19, 12);
            };
            case "minus" -> g -> line(g, 5, 12, 19, 12);
            case "rotate" -> g -> {
                g.draw(new Arc2D.Double(4.5, 4.5, 15, 15, 45, 290, Arc2D.OPEN));
                double px = 12 + 7.5 * Math.cos(Math.toRadians(45)), py = 12 - 7.5 * Math.sin(Math.toRadians(45));
                g.draw(poly(false, px, py - 4.2, px, py, px - 4.2, py));
            };
            case "trash" -> g -> {
                line(g, 4, 7, 20, 7);
                g.draw(poly(false, 9, 7, 9, 4.5, 15, 4.5, 15, 7));
                g.draw(poly(false, 6, 7, 7, 20, 17, 20, 18, 7));
                line(g, 10, 11, 10, 16);
                line(g, 14, 11, 14, 16);
            };
            case "addpage" -> g -> {
                g.draw(poly(true, 6, 3, 14, 3, 18.5, 7.5, 18.5, 21, 6, 21));
                line(g, 12.25, 10, 12.25, 17);
                line(g, 8.75, 13.5, 15.75, 13.5);
            };
            case "file" -> g -> {
                g.draw(poly(true, 6, 3, 14, 3, 19, 8, 19, 21, 6, 21));
                g.draw(poly(false, 14, 3, 14, 8, 19, 8));
            };
            case "upload" -> g -> {
                g.draw(poly(true, 6, 2.5, 14, 2.5, 19, 7.5, 19, 21.5, 6, 21.5));
                g.draw(poly(false, 14, 2.5, 14, 7.5, 19, 7.5));
                line(g, 12.5, 18, 12.5, 11);
                g.draw(poly(false, 9.5, 14, 12.5, 11, 15.5, 14));
            };
            case "check" -> g -> g.draw(poly(false, 5, 12.5, 10, 17.5, 19, 7));
            case "rect" -> g -> g.draw(new Rectangle2D.Double(4, 6, 16, 12));
            case "ellipse" -> g -> g.draw(new Ellipse2D.Double(3.5, 5.5, 17, 13));
            case "line" -> g -> line(g, 5, 19, 19, 5);
            case "arrow" -> g -> {
                line(g, 5, 19, 18.5, 5.5);
                g.draw(poly(false, 11, 5.5, 18.5, 5.5, 18.5, 13));
            };
            case "chevron" -> g -> g.draw(poly(false, 7, 10, 12, 15, 17, 10));
            case "fit" -> g -> {
                g.draw(poly(false, 4, 9, 4, 4, 9, 4));
                g.draw(poly(false, 15, 4, 20, 4, 20, 9));
                g.draw(poly(false, 20, 15, 20, 20, 15, 20));
                g.draw(poly(false, 9, 20, 4, 20, 4, 15));
            };
            case "copy" -> g -> {
                g.draw(new RoundRectangle2D.Double(8.5, 8.5, 12, 12, 3, 3));
                g.draw(poly(false, 15.5, 8.5, 15.5, 5.5, 13.5, 3.5, 5.5, 3.5, 3.5, 5.5, 3.5, 13.5, 5.5, 15.5, 8.5, 15.5));
            };
            case "folder" -> g -> g.draw(poly(true, 3, 6, 3, 19, 21, 19, 21, 8, 11.5, 8, 9.5, 5.5, 4, 5.5));
            case "close" -> g -> {
                line(g, 6, 6, 18, 18);
                line(g, 18, 6, 6, 18);
            };
            case "sparkle" -> g -> g.fill(star(12, 12, 9, 2.4));
            case "gear" -> g -> {
                g.draw(gear());
                g.draw(new Ellipse2D.Double(9, 9, 6, 6));
            };
            case "user" -> g -> {
                g.draw(new Ellipse2D.Double(8.2, 3.8, 7.6, 7.6));
                Path2D.Double p = new Path2D.Double();
                p.moveTo(4.5, 20.5);
                p.curveTo(4.5, 15.6, 8, 13.8, 12, 13.8);
                p.curveTo(16, 13.8, 19.5, 15.6, 19.5, 20.5);
                g.draw(p);
            };
            case "home" -> g -> {
                g.draw(poly(false, 3.5, 11.5, 12, 4, 20.5, 11.5));
                g.draw(poly(false, 5.8, 9.6, 5.8, 20, 18.2, 20, 18.2, 9.6));
                g.draw(poly(false, 10, 20, 10, 14.5, 14, 14.5, 14, 20));
            };
            case "clock" -> g -> {
                g.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                g.draw(poly(false, 12, 7.5, 12, 12, 15.5, 14));
            };
            case "globe" -> g -> {
                g.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                g.draw(new Ellipse2D.Double(8.2, 3.5, 7.6, 17));
                line(g, 3.5, 12, 20.5, 12);
            };
            case "moon" -> g -> {
                Area a = new Area(new Ellipse2D.Double(3.5, 4, 16.5, 16.5));
                a.subtract(new Area(new Ellipse2D.Double(9.5, 1.2, 14, 14)));
                g.draw(a);
            };
            case "sun" -> g -> {
                g.draw(new Ellipse2D.Double(8, 8, 8, 8));
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45);
                    line(g, 12 + 6.4 * Math.cos(a), 12 + 6.4 * Math.sin(a), 12 + 8.8 * Math.cos(a), 12 + 8.8 * Math.sin(a));
                }
            };
            case "monitor" -> g -> {
                g.draw(new RoundRectangle2D.Double(3, 4, 18, 12.5, 3, 3));
                line(g, 12, 16.5, 12, 20);
                line(g, 8, 20, 16, 20);
            };
            case "keyboard" -> g -> {
                g.draw(new RoundRectangle2D.Double(2.5, 6, 19, 12, 3, 3));
                for (double x = 6; x <= 18; x += 3) {
                    line(g, x, 10, x + 0.01, 10);
                    line(g, x, 13, x + 0.01, 13);
                }
                line(g, 8.5, 15.6, 15.5, 15.6);
            };
            case "info" -> g -> {
                g.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                line(g, 12, 11, 12, 16.5);
                line(g, 12, 7.9, 12, 7.95);
            };
            case "power" -> g -> {
                g.draw(new Arc2D.Double(4.5, 5, 15, 15, 120, 300, Arc2D.OPEN));
                line(g, 12, 3.5, 12, 11);
            };
            case "pages" -> g -> {
                g.draw(new RoundRectangle2D.Double(4, 4, 7, 7, 2, 2));
                g.draw(new RoundRectangle2D.Double(13, 4, 7, 7, 2, 2));
                g.draw(new RoundRectangle2D.Double(4, 13, 7, 7, 2, 2));
                g.draw(new RoundRectangle2D.Double(13, 13, 7, 7, 2, 2));
            };
            case "palette" -> g -> {
                Path2D.Double p = new Path2D.Double();
                p.moveTo(12, 3.5);
                p.curveTo(6.5, 3.5, 3.5, 7.5, 3.5, 12);
                p.curveTo(3.5, 16.8, 7.2, 20.5, 11.5, 20.5);
                p.curveTo(13, 20.5, 13.6, 19.5, 13.2, 18.4);
                p.curveTo(12.7, 17.2, 13.3, 15.8, 15, 15.8);
                p.lineTo(17, 15.8);
                p.curveTo(19, 15.8, 20.5, 14.3, 20.5, 12);
                p.curveTo(20.5, 7.3, 16.7, 3.5, 12, 3.5);
                p.closePath();
                g.draw(p);
                for (double[] d : new double[][]{{8, 11.5}, {10.5, 7.6}, {15, 7.8}, {17.2, 11.5}}) {
                    g.fill(new Ellipse2D.Double(d[0] - 1.2, d[1] - 1.2, 2.4, 2.4));
                }
            };
            case "help" -> g -> {
                g.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                Path2D.Double p = new Path2D.Double();
                p.moveTo(9.6, 9.6);
                p.curveTo(9.6, 6.6, 14.4, 6.6, 14.4, 9.6);
                p.curveTo(14.4, 11.6, 12, 11.6, 12, 13.8);
                g.draw(p);
                line(g, 12, 16.8, 12, 16.85);
            };
            case "chevron-up" -> g -> g.draw(poly(false, 7, 14, 12, 9, 17, 14));
            case "chevron-right" -> g -> g.draw(poly(false, 10, 7, 15, 12, 10, 17));
            default -> g -> { };
        };
    }

    /** A cog wheel with eight teeth. */
    private static Path2D gear() {
        Path2D.Double p = new Path2D.Double();
        double[][] tooth = {{7.0, -0.31}, {9.6, -0.17}, {9.6, 0.17}, {7.0, 0.31}};
        for (int i = 0; i < 8; i++) {
            double c = Math.toRadians(i * 45);
            for (int k = 0; k < 4; k++) {
                double r = tooth[k][0], a = c + tooth[k][1];
                double x = 12 + r * Math.cos(a), y = 12 + r * Math.sin(a);
                if (i == 0 && k == 0) p.moveTo(x, y);
                else p.lineTo(x, y);
            }
        }
        p.closePath();
        return p;
    }

    private static void undo(Graphics2D g) {
        g.draw(poly(false, 8.5, 4.5, 4.5, 8.5, 8.5, 12.5));
        Path2D.Double p = new Path2D.Double();
        p.moveTo(4.5, 8.5);
        p.lineTo(14, 8.5);
        p.curveTo(17.6, 8.5, 20, 11, 20, 14.25);
        p.curveTo(20, 17.5, 17.6, 20, 14, 20);
        p.lineTo(9, 20);
        g.draw(p);
    }

    /** The app logo: a document with a little star on a violet gradient tile. */
    static Icon logo(int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.translate(x, y);
                double s = size / 24.0;
                g.scale(s, s);
                g.setPaint(new GradientPaint(0, 0, new Color(0x6366F1), 24, 24, new Color(0x9333EA)));
                g.fill(new RoundRectangle2D.Double(0, 0, 24, 24, 7, 7));
                g.setColor(Color.WHITE);
                g.fill(poly(true, 6.5, 4.5, 13.6, 4.5, 17.5, 8.4, 17.5, 19.5, 6.5, 19.5));
                g.setColor(new Color(0xC7D2FE));
                g.fill(poly(true, 13.6, 4.5, 17.5, 8.4, 13.6, 8.4));
                g.setColor(new Color(0x6366F1));
                g.fill(star(12, 13.8, 3.9, 1.0));
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    static List<Image> appImages() {
        List<Image> list = new ArrayList<>();
        for (int s : new int[]{16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            logo(s).paintIcon(null, g, 0, 0);
            g.dispose();
            list.add(img);
        }
        return list;
    }
}
