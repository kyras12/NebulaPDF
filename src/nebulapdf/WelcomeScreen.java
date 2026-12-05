package nebulapdf;

import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RadialGradientPaint;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.time.LocalTime;
import java.util.List;

import static nebulapdf.I18n.f;
import static nebulapdf.I18n.t;

/** The first screen: a side bar with every feature, a big drop area and the most recent files. */
final class WelcomeScreen extends JPanel {
    // Not called WIDTH: inside the inner component classes that name would mean ImageObserver.WIDTH (= 1).
    private static final int MAIN_WIDTH = 720;
    private static final int SIDEBAR_WIDTH = 250;

    private final AppFrame app;
    private final boolean recentView;
    private final DropZone zone = new DropZone();

    WelcomeScreen(AppFrame app, List<File> recent, boolean recentView) {
        super(new BorderLayout());
        this.app = app;
        this.recentView = recentView;
        setBackground(Theme.BG);
        add(buildSidebar(), BorderLayout.WEST);
        add(buildMain(recent), BorderLayout.CENTER);

        new DropTarget(this, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override
            public void dragEnter(DropTargetDragEvent e) {
                zone.setHot(true);
            }

            @Override
            public void dragExit(DropTargetEvent e) {
                zone.setHot(false);
            }

            @Override
            public void drop(DropTargetDropEvent e) {
                zone.setHot(false);
                if (!e.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    e.rejectDrop();
                    return;
                }
                e.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    List<?> files = (List<?>) e.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    e.dropComplete(true);
                    for (Object o : files) {
                        if (o instanceof File f) {
                            SwingUtilities.invokeLater(() -> app.openFile(f));
                            break;
                        }
                    }
                } catch (Exception ex) {
                    e.dropComplete(false);
                }
            }
        }, true);
    }

    /** Shows "Opening..." while a file loads; null goes back to normal. */
    void setBusy(String message) {
        zone.setBusy(message);
    }

    // =================================================================== side bar

    private JComponent buildSidebar() {
        JPanel side = new JPanel(new BorderLayout());
        side.setBackground(Theme.SURFACE);
        side.setBorder(new MatteBorder(0, 0, 0, 1, Theme.BORDER));
        side.setPreferredSize(new Dimension(SIDEBAR_WIDTH, 10));

        JPanel top = Ui.column();
        top.setBorder(new EmptyBorder(18, 16, 6, 16));
        JPanel brand = new JPanel(new BorderLayout(10, 0));
        brand.setOpaque(false);
        brand.add(new JLabel(Icons.logo(30)), BorderLayout.WEST);
        brand.add(Ui.label("NebulaPDF", Font.BOLD, 17f, Theme.TEXT), BorderLayout.CENTER);
        brand.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        top.add(Ui.left(brand));
        top.add(Box.createVerticalStrut(18));
        JPanel openWrap = new JPanel(new BorderLayout());
        openWrap.setOpaque(false);
        Ui.FlatButton open = new Ui.FlatButton(t("Open a PDF"), Icons.get("upload", 18), Ui.FlatButton.Style.PRIMARY).size(40, 14)
                .tip(t("Choose a PDF from your computer (Ctrl+O)"));
        open.addActionListener(e -> app.chooseAndOpen(null, t("Choose a PDF to edit"), null));
        openWrap.add(open, BorderLayout.CENTER);
        openWrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        top.add(Ui.left(openWrap));
        top.add(Box.createVerticalStrut(10));
        side.add(top, BorderLayout.NORTH);

        JPanel nav = Ui.column();
        nav.setOpaque(true);
        nav.setBackground(Theme.SURFACE);
        nav.setBorder(new EmptyBorder(0, 12, 12, 12));
        nav.add(new Nav.Item("home", t("Home"), () -> app.showHome(false)).selected(!recentView));
        nav.add(new Nav.Item("addpage", t("New blank PDF"), app::openBlank).tip(t("Start with an empty page")));
        nav.add(new Nav.Item("clock", t("Recent files"), () -> app.showHome(true)).selected(recentView));
        nav.add(Nav.section(t("Tools")));
        addTool(nav, EditorScreen.Tool.TEXT, "text", t("Edit text"), t("Change words in a PDF or add new text"),
                t("Choose a PDF to edit its text"), null);
        addTool(nav, EditorScreen.Tool.DRAW, "draw", t("Draw"), t("Draw freehand on a PDF"), t("Choose a PDF to draw on"), null);
        addTool(nav, EditorScreen.Tool.HIGHLIGHT, "highlight", t("Highlight"), t("Mark important text"), t("Choose a PDF to highlight"), null);
        addTool(nav, EditorScreen.Tool.SHAPES, "shapes", t("Shapes"), t("Add boxes, circles, lines and arrows"),
                t("Choose a PDF to add shapes to"), null);
        addTool(nav, EditorScreen.Tool.IMAGE, "image", t("Add image"), t("Put a picture on a page"), t("Choose a PDF to add a picture to"), null);
        addTool(nav, EditorScreen.Tool.SIGN, "sign", t("Sign"), t("Draw or type your signature"), t("Choose a PDF to sign"), null);
        addTool(nav, EditorScreen.Tool.WHITEOUT, "whiteout", t("White-out"), t("Cover up anything on a page"),
                t("Choose a PDF to white-out"), null);
        addTool(nav, EditorScreen.Tool.SELECT, "pages", t("Organize pages"), t("Rotate, add or delete pages"),
                t("Choose a PDF to organize"), t("Use the page list on the left to rotate, add or delete pages."));
        nav.add(Box.createVerticalGlue());
        JScrollPane sp = Ui.scroll(nav, Theme.SURFACE);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        side.add(sp, BorderLayout.CENTER);

        side.add(Nav.footer(app, 12), BorderLayout.SOUTH);
        return side;
    }

    private void addTool(JPanel nav, EditorScreen.Tool tool, String icon, String label, String tip, String chooserTitle, String hint) {
        nav.add(new Nav.Item(icon, label, () -> app.chooseAndOpen(tool, chooserTitle, hint)).tip(tip));
    }

    // =================================================================== main area

    private JComponent buildMain(List<File> recent) {
        JPanel col = new JPanel() {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                int avail = getParent() == null ? MAIN_WIDTH : getParent().getWidth() - 96;
                return new Dimension(Math.max(360, Math.min(MAIN_WIDTH, avail)), d.height);
            }
        };
        col.setOpaque(false);
        col.setLayout(new javax.swing.BoxLayout(col, javax.swing.BoxLayout.Y_AXIS));

        if (!recentView) {
            String name = Settings.userName == null ? "" : Settings.userName.trim();
            String hello = greeting();
            col.add(Ui.left(Ui.label(name.isEmpty() ? t(hello) : f(hello + ", {0}", name), Font.BOLD, 28f, Theme.TEXT)));
            col.add(Box.createVerticalStrut(6));
            col.add(Ui.left(Ui.label(t("Open a PDF to add text, drawings, pictures and signatures."), Font.PLAIN, 15f, Theme.MUTED)));
            col.add(Box.createVerticalStrut(26));
            col.add(Ui.left(zone));
            if (Settings.showRecent && !recent.isEmpty()) {
                col.add(Box.createVerticalStrut(30));
                JPanel head = new JPanel(new BorderLayout());
                head.setOpaque(false);
                head.add(Ui.label(t("Recent files"), Font.BOLD, 15f, Theme.TEXT), BorderLayout.WEST);
                if (recent.size() > 4) {
                    Ui.FlatButton all = new Ui.FlatButton(t("See all"), null, Ui.FlatButton.Style.LINK).size(24, 4);
                    all.addActionListener(e -> app.showHome(true));
                    head.add(all, BorderLayout.EAST);
                }
                head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
                col.add(Ui.left(head));
                col.add(Box.createVerticalStrut(8));
                for (File f : recent.subList(0, Math.min(4, recent.size()))) col.add(Ui.left(new RecentRow(f, false)));
            }
        } else {
            JPanel head = new JPanel(new BorderLayout());
            head.setOpaque(false);
            head.add(Ui.label(t("Recent files"), Font.BOLD, 28f, Theme.TEXT), BorderLayout.WEST);
            if (!recent.isEmpty()) {
                Ui.FlatButton clear = new Ui.FlatButton(t("Clear list"), Icons.get("trash", 16), Ui.FlatButton.Style.GHOST).size(34, 12);
                clear.addActionListener(e -> app.clearRecent());
                head.add(clear, BorderLayout.EAST);
            }
            head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
            col.add(Ui.left(head));
            col.add(Box.createVerticalStrut(6));
            col.add(Ui.left(Ui.label(t("PDFs you opened or saved lately. Click one to open it again."), Font.PLAIN, 15f, Theme.MUTED)));
            col.add(Box.createVerticalStrut(22));
            if (recent.isEmpty()) {
                col.add(Ui.left(new EmptyState()));
            } else {
                for (File f : recent) col.add(Ui.left(new RecentRow(f, true)));
            }
        }

        JPanel main = new JPanel(new GridBagLayout()) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                int w = getWidth(), h = getHeight();
                g.setColor(Theme.BG);
                g.fillRect(0, 0, w, h);
                float r = Math.max(w, h);
                Color a = Theme.ACCENT;
                int strength = Theme.dark() ? 34 : 40;
                g.setPaint(new RadialGradientPaint(new Point2D.Float(w * 0.95f, h * 0.02f), r * 0.55f, new float[]{0f, 1f},
                        new Color[]{Theme.alpha(a, strength), Theme.alpha(a, 0)}));
                g.fillRect(0, 0, w, h);
                g.setPaint(new RadialGradientPaint(new Point2D.Float(w * 0.05f, h * 1.0f), r * 0.45f, new float[]{0f, 1f},
                        new Color[]{Theme.alpha(new Color(0xA855F7), strength - 10), Theme.alpha(new Color(0xA855F7), 0)}));
                g.fillRect(0, 0, w, h);
                g.dispose();
            }
        };
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.NORTH;
        c.weightx = 1;
        c.weighty = 1;
        c.insets = new Insets(52, 48, 40, 48);
        main.add(col, c);
        JScrollPane sp = Ui.scroll(main, Theme.BG);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        return sp;
    }

    private static String greeting() {
        int h = LocalTime.now().getHour();
        if (h < 5) return "Good evening";
        if (h < 12) return "Good morning";
        if (h < 18) return "Good afternoon";
        return "Good evening";
    }

    // =================================================================== pieces

    /** The big dashed area you can click or drop a file onto. */
    private final class DropZone extends JPanel {
        private boolean hot, hover;
        private final JLabel title = Ui.label(t("Drag and drop a PDF here"), Font.BOLD, 19f, Theme.TEXT);
        private final JLabel or = Ui.label(t("or"), Font.PLAIN, 13.5f, Theme.MUTED);
        private final Ui.FlatButton choose = new Ui.FlatButton(t("Choose a PDF"), Icons.get("file", 18), Ui.FlatButton.Style.PRIMARY).size(44, 24);
        private final JLabel note = Ui.label(t("Your files stay on this computer."), Font.PLAIN, 12.5f, Theme.MUTED);

        DropZone() {
            setOpaque(false);
            setLayout(new GridBagLayout());
            JPanel inner = Ui.column();
            inner.add(centered(new JLabel(Icons.get("upload", 46, Theme.ACCENT_TEXT))));
            inner.add(Box.createVerticalStrut(14));
            inner.add(centered(title));
            inner.add(Box.createVerticalStrut(8));
            inner.add(centered(or));
            inner.add(Box.createVerticalStrut(10));
            choose.setFont(Theme.font(Font.BOLD, 15f));
            choose.addActionListener(e -> app.chooseAndOpen(null, t("Choose a PDF to edit"), null));
            inner.add(centered(choose));
            inner.add(Box.createVerticalStrut(16));
            inner.add(centered(note));
            add(inner);
            setPreferredSize(new Dimension(MAIN_WIDTH, 270));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 270));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (choose.isEnabled()) app.chooseAndOpen(null, t("Choose a PDF to edit"), null);
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
        }

        private JComponent centered(JComponent c) {
            c.setAlignmentX(Component.CENTER_ALIGNMENT);
            return c;
        }

        void setHot(boolean h) {
            hot = h;
            repaint();
        }

        void setBusy(String message) {
            boolean busy = message != null;
            title.setText(busy ? message : t("Drag and drop a PDF here"));
            or.setVisible(!busy);
            choose.setVisible(!busy);
            choose.setEnabled(!busy);
            note.setText(busy ? t("This only takes a moment.") : t("Your files stay on this computer."));
            setCursor(Cursor.getPredefinedCursor(busy ? Cursor.WAIT_CURSOR : Cursor.HAND_CURSOR));
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            RoundRectangle2D shape = new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 22, 22);
            Color fill = Theme.dark() ? Theme.SURFACE : new Color(255, 255, 255, 225);
            if (hot) fill = Theme.ACCENT_SOFT;
            else if (hover) fill = Theme.mix(Theme.SURFACE, Theme.ACCENT, Theme.dark() ? 0.06 : 0.03);
            g.setColor(fill);
            g.fill(shape);
            g.setColor(hot || hover ? Theme.ACCENT_TEXT : Theme.dark() ? Theme.BORDER_STRONG : new Color(0xC3C7D4));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{8f, 7f}, 0f));
            g.draw(shape);
            g.dispose();
        }
    }

    /** One clickable line in a list of recent files. */
    private final class RecentRow extends JComponent {
        private final File file;
        private final boolean removable;
        private boolean hover, hoverRemove;

        RecentRow(File file, boolean removable) {
            this.file = file;
            this.removable = removable;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(file.getAbsolutePath());
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    hoverRemove = false;
                    repaint();
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    boolean r = removable && removeArea(e.getX());
                    if (r != hoverRemove) {
                        hoverRemove = r;
                        repaint();
                    }
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    if (removable && removeArea(e.getX())) app.removeRecent(file);
                    else app.openFile(file);
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        private boolean removeArea(int x) {
            return x >= getWidth() - 46;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(MAIN_WIDTH, 60);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, 60);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            if (hover) {
                g.setColor(Theme.dark() ? Theme.SURFACE : Color.WHITE);
                g.fill(new RoundRectangle2D.Double(0, 3, w, h - 6, 14, 14));
                g.setColor(Theme.BORDER);
                g.draw(new RoundRectangle2D.Double(0.5, 3.5, w - 1, h - 7, 14, 14));
            }
            g.setColor(Theme.ACCENT_SOFT);
            g.fill(new RoundRectangle2D.Double(12, (h - 36) / 2.0, 36, 36, 10, 10));
            Icons.get("file", 20, Theme.ACCENT_TEXT).paintIcon(this, g, 20, (h - 20) / 2);
            int textMax = w - 80 - (removable ? 40 : 0);
            g.setFont(Theme.font(Font.BOLD, 14f));
            g.setColor(Theme.TEXT);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(Ui.ellipsize(file.getName(), fm, textMax), 62, h / 2 - 3);
            g.setFont(Theme.font(Font.PLAIN, 12f));
            g.setColor(Theme.MUTED);
            fm = g.getFontMetrics();
            File parent = file.getAbsoluteFile().getParentFile();
            g.drawString(Ui.ellipsize(parent == null ? "" : parent.getPath(), fm, textMax), 62, h / 2 + fm.getAscent());
            if (removable && hover) {
                int bx = w - 40, by = (h - 28) / 2;
                if (hoverRemove) {
                    g.setColor(Theme.HOVER);
                    g.fill(new RoundRectangle2D.Double(bx, by, 28, 28, 8, 8));
                }
                g.setColor(hoverRemove ? Theme.TEXT : Theme.MUTED);
                Icons.get("close", 16).paintIcon(this, g, bx + 6, by + 6);
            }
            g.dispose();
        }
    }

    /** Shown when there are no recent files. */
    private static final class EmptyState extends JComponent {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(MAIN_WIDTH, 180);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, 180);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            g.setColor(Theme.dark() ? Theme.SURFACE : Color.WHITE);
            g.fill(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 18, 18));
            g.setColor(Theme.BORDER);
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 18, 18));
            Icons.get("clock", 34, Theme.FAINT).paintIcon(this, g, (w - 34) / 2, 42);
            g.setFont(Theme.font(Font.BOLD, 15f));
            g.setColor(Theme.TEXT);
            FontMetrics fm = g.getFontMetrics();
            String s = t("No recent files yet");
            g.drawString(s, (w - fm.stringWidth(s)) / 2, 106);
            g.setFont(Theme.font(Font.PLAIN, 13f));
            g.setColor(Theme.MUTED);
            fm = g.getFontMetrics();
            String s2 = t("Files you open will show up here.");
            g.drawString(s2, (w - fm.stringWidth(s2)) / 2, 130);
            g.dispose();
        }
    }
}
