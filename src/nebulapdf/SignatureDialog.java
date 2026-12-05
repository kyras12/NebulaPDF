package nebulapdf;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static nebulapdf.I18n.t;

/** Lets the user draw or type a signature. Returns it as a transparent picture. */
final class SignatureDialog extends Ui.BaseDialog {
    /** The signing area always looks like paper, also in dark mode, so the ink looks the way it will on the page. */
    private static final Color PAPER = new Color(0xFDFDFE);
    private static final Color PAPER_LINE = new Color(0xC3C7D4);
    private static final Color PAPER_HINT = new Color(0x9A9FAD);

    private static BufferedImage lastSignature;
    private static Font scriptFont;

    private BufferedImage result;
    private boolean drawMode = true;
    private Color ink = new Color(0x111827);

    private final Pad pad = new Pad();
    private final Ui.Field nameField = new Ui.Field("");
    private final TypedPreview typed = new TypedPreview();
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final Ui.FlatButton drawTab = new Ui.FlatButton(t("Draw it"), Icons.get("draw", 18), Ui.FlatButton.Style.TOOL).size(36, 14);
    private final Ui.FlatButton typeTab = new Ui.FlatButton(t("Type it"), Icons.get("text", 18), Ui.FlatButton.Style.TOOL).size(36, 14);
    private final Ui.FlatButton addButton = new Ui.FlatButton(t("Add signature"), Icons.get("check", 18), Ui.FlatButton.Style.PRIMARY).size(40, 18);
    private final JPanel inkRow = Ui.row(FlowLayout.LEFT, 2);

    static BufferedImage ask(Window owner) {
        SignatureDialog d = new SignatureDialog(owner);
        d.setVisible(true);
        return d.result;
    }

    private SignatureDialog(Window owner) {
        super(owner, t("Add your signature"));
        root.setLayout(new BorderLayout(0, 14));

        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.add(Ui.label(t("Add your signature"), Font.BOLD, 18f, Theme.TEXT));
        head.add(Box.createVerticalStrut(4));
        head.add(Ui.label(t("Draw it with your mouse or trackpad, or type your name."), Font.PLAIN, 13.5f, Theme.MUTED));
        head.add(Box.createVerticalStrut(12));
        JPanel tabs = Ui.row(FlowLayout.LEFT, 4);
        tabs.add(drawTab);
        tabs.add(typeTab);
        tabs.setAlignmentX(LEFT_ALIGNMENT);
        head.add(tabs);
        root.add(head, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.setOpaque(false);
        cardPanel.setOpaque(false);
        cardPanel.add(pad, "draw");
        JPanel typePanel = new JPanel(new BorderLayout(0, 10));
        typePanel.setOpaque(false);
        nameField.setFont(Theme.font(Font.PLAIN, 16f));
        if (Settings.userName != null && !Settings.userName.isBlank()) nameField.setText(Settings.userName.trim());
        nameField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                typedChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                typedChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                typedChanged();
            }
        });
        typePanel.add(nameField, BorderLayout.NORTH);
        typePanel.add(typed, BorderLayout.CENTER);
        cardPanel.add(typePanel, "type");
        center.add(cardPanel, BorderLayout.CENTER);

        JPanel options = new JPanel(new BorderLayout());
        options.setOpaque(false);
        JPanel inkWrap = Ui.row(FlowLayout.LEFT, 6);
        inkWrap.add(Ui.label(t("Ink"), Font.PLAIN, 13f, Theme.MUTED));
        inkWrap.add(inkRow);
        options.add(inkWrap, BorderLayout.WEST);
        Ui.FlatButton clear = new Ui.FlatButton(t("Clear"), Icons.get("close", 16), Ui.FlatButton.Style.GHOST).size(32, 10);
        clear.addActionListener(e -> {
            pad.clear();
            nameField.setText("");
            updateState();
        });
        options.add(clear, BorderLayout.EAST);
        center.add(options, BorderLayout.SOUTH);
        root.add(center, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        if (lastSignature != null) {
            Ui.FlatButton reuse = new Ui.FlatButton(t("Use my last signature"), null, Ui.FlatButton.Style.LINK).size(36, 4);
            reuse.addActionListener(e -> {
                result = lastSignature;
                dispose();
            });
            footer.add(reuse, BorderLayout.WEST);
        }
        JPanel buttons = Ui.row(FlowLayout.RIGHT, 8);
        Ui.FlatButton cancel = new Ui.FlatButton(t("Cancel"), null, Ui.FlatButton.Style.SECONDARY).size(40, 18);
        cancel.addActionListener(e -> dispose());
        addButton.addActionListener(e -> finish());
        buttons.add(cancel);
        buttons.add(addButton);
        footer.add(buttons, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        drawTab.addActionListener(e -> setMode(true));
        typeTab.addActionListener(e -> setMode(false));

        buildInkRow();
        setMode(true);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    private void buildInkRow() {
        inkRow.removeAll();
        for (Color c : new Color[]{new Color(0x111827), new Color(0x1D4ED8)}) {
            inkRow.add(new Ui.Swatch(c, c.getRGB() == ink.getRGB(), () -> {
                ink = c;
                buildInkRow();
                pad.repaint();
                typed.repaint();
            }));
        }
        inkRow.revalidate();
        inkRow.repaint();
    }

    private void setMode(boolean draw) {
        drawMode = draw;
        drawTab.setActive(draw);
        typeTab.setActive(!draw);
        cards.show(cardPanel, draw ? "draw" : "type");
        if (!draw) {
            nameField.requestFocusInWindow();
            nameField.selectAll();
        }
        updateState();
    }

    private void typedChanged() {
        typed.repaint();
        updateState();
    }

    private void updateState() {
        addButton.setEnabled(drawMode ? !pad.strokes.isEmpty() : !nameField.getText().isBlank());
    }

    private void finish() {
        BufferedImage img = drawMode ? renderDrawn() : renderTyped();
        if (img == null) return;
        result = img;
        lastSignature = img;
        dispose();
    }

    private static Font scriptFont() {
        if (scriptFont == null) {
            Set<String> names = Set.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            for (String n : new String[]{"Segoe Script", "Lucida Handwriting", "Ink Free", "Brush Script MT", "Freestyle Script",
                    "Snell Roundhand", "Bradley Hand", "Apple Chancery", "URW Chancery L", "Z003"}) {
                if (names.contains(n)) {
                    scriptFont = new Font(n, Font.PLAIN, 12);
                    break;
                }
            }
            if (scriptFont == null) scriptFont = new Font(Font.SERIF, Font.ITALIC, 12);
        }
        return scriptFont;
    }

    private BufferedImage renderDrawn() {
        if (pad.strokes.isEmpty()) return null;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (List<Point2D.Double> s : pad.strokes) {
            for (Point2D.Double p : s) {
                minX = Math.min(minX, p.x);
                minY = Math.min(minY, p.y);
                maxX = Math.max(maxX, p.x);
                maxY = Math.max(maxY, p.y);
            }
        }
        double padding = Pad.STROKE * 2;
        int scale = 4;
        int w = (int) Math.ceil((maxX - minX + 2 * padding) * scale), h = (int) Math.ceil((maxY - minY + 2 * padding) * scale);
        BufferedImage img = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(scale, scale);
        g.translate(-minX + padding, -minY + padding);
        pad.paintStrokes(g);
        g.dispose();
        return img;
    }

    private BufferedImage renderTyped() {
        String s = nameField.getText().trim();
        if (s.isEmpty()) return null;
        Font f = scriptFont().deriveFont(150f);
        TextLayout tl = new TextLayout(s, f, new FontRenderContext(null, true, true));
        Rectangle2D b = tl.getBounds();
        int padding = 14;
        BufferedImage img = new BufferedImage((int) Math.ceil(b.getWidth()) + 2 * padding, (int) Math.ceil(b.getHeight()) + 2 * padding,
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setColor(ink);
        tl.draw(g, (float) (padding - b.getX()), (float) (padding - b.getY()));
        g.dispose();
        return img;
    }

    private static void paintPaper(Graphics2D g, int w, int h) {
        g.setColor(PAPER);
        g.fill(new RoundRectangle2D.Double(0, 0, w - 1, h - 1, 16, 16));
        g.setColor(Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 2, h - 2, 16, 16));
    }

    /** The area you sign on. */
    private final class Pad extends JComponent {
        static final float STROKE = 2.8f;
        final List<List<Point2D.Double>> strokes = new ArrayList<>();

        Pad() {
            setPreferredSize(new Dimension(580, 220));
            setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    List<Point2D.Double> s = new ArrayList<>();
                    s.add(new Point2D.Double(e.getX(), e.getY()));
                    strokes.add(s);
                    repaint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (strokes.isEmpty()) return;
                    List<Point2D.Double> s = strokes.get(strokes.size() - 1);
                    Point2D.Double last = s.get(s.size() - 1);
                    if (last.distance(e.getX(), e.getY()) >= 1.5) {
                        s.add(new Point2D.Double(e.getX(), e.getY()));
                        repaint();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    updateState();
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        void clear() {
            strokes.clear();
            repaint();
        }

        void paintStrokes(Graphics2D g) {
            g.setColor(ink);
            g.setStroke(new BasicStroke(STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (List<Point2D.Double> s : strokes) {
                double[] xs = new double[Math.max(2, s.size())], ys = new double[Math.max(2, s.size())];
                for (int i = 0; i < s.size(); i++) {
                    xs[i] = s.get(i).x;
                    ys[i] = s.get(i).y;
                }
                int n = s.size();
                if (n == 1) {
                    xs[1] = xs[0];
                    ys[1] = ys[0];
                    n = 2;
                }
                g.draw(Element.smoothPath(xs, ys, n));
            }
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            paintPaper(g, w, h);
            double base = h * 0.72;
            g.setColor(PAPER_LINE);
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{5f, 5f}, 0f));
            g.draw(new Line2D.Double(46, base, w - 30, base));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(24, base - 12, 34, base - 2));
            g.draw(new Line2D.Double(34, base - 12, 24, base - 2));
            if (strokes.isEmpty()) {
                g.setColor(PAPER_HINT);
                g.setFont(Theme.font(Font.PLAIN, 15f));
                FontMetrics fm = g.getFontMetrics();
                String s = t("Sign here");
                g.drawString(s, (w - fm.stringWidth(s)) / 2, (int) (base - 30));
            }
            Graphics2D sg = (Graphics2D) g.create();
            sg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            paintStrokes(sg);
            sg.dispose();
            g.dispose();
        }
    }

    /** Shows the typed name in a handwriting-style font. */
    private final class TypedPreview extends JComponent {
        TypedPreview() {
            setPreferredSize(new Dimension(580, 160));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            paintPaper(g, w, h);
            String s = nameField.getText().trim();
            if (s.isEmpty()) {
                g.setColor(PAPER_HINT);
                g.setFont(Theme.font(Font.PLAIN, 15f));
                FontMetrics fm = g.getFontMetrics();
                String hint = t("Your signature will appear here");
                g.drawString(hint, (w - fm.stringWidth(hint)) / 2, h / 2 + fm.getAscent() / 2);
            } else {
                float size = 54f;
                Font f = scriptFont().deriveFont(size);
                FontMetrics fm = g.getFontMetrics(f);
                while (fm.stringWidth(s) > w - 40 && size > 14) {
                    size -= 2;
                    f = scriptFont().deriveFont(size);
                    fm = g.getFontMetrics(f);
                }
                g.setFont(f);
                g.setColor(ink);
                g.drawString(s, (w - fm.stringWidth(s)) / 2, h / 2 + fm.getAscent() / 3);
            }
            g.dispose();
        }
    }
}
