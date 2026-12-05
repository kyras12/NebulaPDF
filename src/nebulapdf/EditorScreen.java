package nebulapdf;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelListener;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import static nebulapdf.I18n.f;
import static nebulapdf.I18n.t;

/** The editing screen: toolbar, tool options, page list, the pages themselves, and the status bar. */
final class EditorScreen extends JPanel {

    enum Tool {
        SELECT("Select", "select", "Select, move, resize or delete things you added"),
        TEXT("Text", "text", "Add new text, or click existing text to change it"),
        DRAW("Draw", "draw", "Draw freehand with your mouse"),
        HIGHLIGHT("Highlight", "highlight", "Highlight text with a see-through marker"),
        SHAPES("Shapes", "shapes", "Add boxes, circles, lines and arrows"),
        IMAGE("Image", "image", "Insert a picture from your computer"),
        SIGN("Sign", "sign", "Draw or type your signature and place it on the page"),
        WHITEOUT("White-out", "whiteout", "Cover up anything on the page with white");

        final String label, icon, tip;

        Tool(String label, String icon, String tip) {
            this.label = label;
            this.icon = icon;
            this.tip = tip;
        }
    }

    private static final Color[] INK = {new Color(0x111111), new Color(0x2563EB), new Color(0xDC2626), new Color(0x16A34A),
            new Color(0xEA580C), new Color(0x7C3AED), Color.WHITE};
    private static final Color[] HIGHLIGHTS = {new Color(0xFFE14D), new Color(0x86EFAC), new Color(0xF9A8D4), new Color(0x93C5FD),
            new Color(0xFDBA74)};
    private static final double[] ZOOMS = {0.25, 0.33, 0.5, 0.67, 0.75, 0.9, 1.0, 1.1, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0, 4.0};
    private static final float[] SIZES = {8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 32, 36, 48, 60, 72};
    private static final String MOVE_HINT = "Drag to move it. Drag a corner to resize it. Press Delete to remove it.";

    /** A saved copy of the document's state, for undo and redo. */
    record PageState(PageModel page, int rotation, List<Element> elements) {}

    record DocState(List<PageState> pages) {}

    private enum Drag { NONE, MOVE, RESIZE, CREATE }

    private final AppFrame app;
    private final PdfSession session;
    private final PagesPanel pagesPanel = new PagesPanel();
    private final JScrollPane scroll;
    private final List<PageView> views = new ArrayList<>();
    private final Map<PageModel, PageView> viewOf = new HashMap<>();
    private final DefaultListModel<PageModel> thumbModel = new DefaultListModel<>();
    private final JList<PageModel> thumbList = new JList<>(thumbModel);
    private final Map<Tool, Ui.FlatButton> toolButtons = new EnumMap<>(Tool.class);
    private final JPanel optionsBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    private JLabel fileLabel, saveStateLabel, pageLabel;
    private Ui.FlatButton undoButton, redoButton, zoomButton, deletePageButton, saveButton;

    private Tool tool = Tool.SELECT;
    private double zoom = 1.0;
    private boolean zoomInitialized;
    private PageModel currentPage;
    private boolean syncingThumbs;

    // Remembered tool settings.
    private Color textColor = INK[0], drawColor = INK[1], highlightColor = HIGHLIGHTS[0], shapeColor = INK[2];
    private float drawWidth = 3f, shapeWidth = 2.5f, textSize = 14f;
    private FontRegistry.Family textFamily = FontRegistry.Family.SANS;
    private boolean textBold;
    private Element.Figure.Kind shapeKind = Element.Figure.Kind.RECT;

    // Selection and mouse dragging.
    private PageModel selPage;
    private Element selected;
    private Drag drag = Drag.NONE;
    private int dragHandle;
    private Point2D.Double dragStart, dragLast;
    private Rectangle2D dragStartBounds;
    private boolean dragChanged;
    private PageModel createPage;
    private Element creating;
    private boolean creatingPreview;
    private PageModel hoverPage;
    private PageModel.TextRun hoverRun;

    // Typing in a text box.
    private JTextArea editor;
    private PageModel editPage;
    private Element.Text editText;
    private DocState editBefore;
    private String editOriginal;
    private boolean editAdded, editStyleChanged;

    // Undo / redo and saving.
    private final ArrayDeque<DocState> undoStack = new ArrayDeque<>();
    private final ArrayDeque<DocState> redoStack = new ArrayDeque<>();
    private int changes, savedChanges;
    private boolean everSaved, saving;

    EditorScreen(AppFrame app, PdfSession session, Tool initial, String hint) {
        super(new BorderLayout());
        this.app = app;
        this.session = session;
        scroll = new JScrollPane(pagesPanel);
        optionsBar.setOpaque(false);
        setupThumbList();
        installWheelZoom();
        installKeys();
        installDrop();
        scroll.getViewport().addChangeListener(e -> onViewportChanged());
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (!zoomInitialized && scroll.getViewport().getWidth() > 100) {
                    zoomInitialized = true;
                    zoom = Math.min(fitWidthZoom(), 1.5);
                    refreshZoom();
                }
            }
        });
        pagesPanel.setFocusable(true);

        currentPage = session.pages.get(0);
        buildChrome();
        rebuildPages();
        setTool(initial == null || initial == Tool.IMAGE || initial == Tool.SIGN ? Tool.SELECT : initial);
        if (initial == Tool.IMAGE) SwingUtilities.invokeLater(this::chooseImage);
        else if (initial == Tool.SIGN) SwingUtilities.invokeLater(this::addSignature);
        if (hint != null) SwingUtilities.invokeLater(() -> Ui.Toast.show(this, hint, null, null));
    }

    double zoom() {
        return zoom;
    }

    PdfSession session() {
        return session;
    }

    void close() {
        commitEdit();
        session.close();
    }

    /** Rebuilds the bars around the pages in the current colors and language; the document and history are kept. */
    void restyle() {
        buildChrome();
        thumbList.repaint();
        repaintViews();
    }

    // =================================================================== layout

    private void buildChrome() {
        removeAll();
        setBackground(Theme.BG);
        toolButtons.clear();
        JPanel north = new JPanel(new BorderLayout());
        north.add(buildTopBar(), BorderLayout.NORTH);
        north.add(buildOptionsBar(), BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);
        add(buildSidebar(), BorderLayout.WEST);
        Ui.styleScroll(scroll, Theme.CANVAS);
        pagesPanel.setBackground(Theme.CANVAS);
        add(scroll, BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
        for (Map.Entry<Tool, Ui.FlatButton> en : toolButtons.entrySet()) en.getValue().setActive(en.getKey() == tool);
        deletePageButton.setEnabled(session.pages.size() > 1);
        updateHistoryButtons();
        updateSaveState();
        updatePageStatus();
        refreshZoom();
        refreshOptions();
        revalidate();
        repaint();
    }

    private JComponent buildTopBar() {
        JPanel bar = new JPanel(new BorderLayout(10, 0));
        bar.setBackground(Theme.SURFACE);
        bar.setBorder(new CompoundBorder(new MatteBorder(0, 0, 1, 0, Theme.BORDER), new EmptyBorder(6, 10, 6, 12)));

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
        Ui.FlatButton back = new Ui.FlatButton(null, Icons.get("back", 20), Ui.FlatButton.Style.GHOST).size(40, 10)
                .tip(t("Back to the start screen"));
        back.addActionListener(e -> app.goHome());
        left.add(back);
        left.add(Box.createHorizontalStrut(8));
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        fileLabel = Ui.label(session.displayName, Font.BOLD, 14f, Theme.TEXT);
        saveStateLabel = Ui.label(" ", Font.PLAIN, 12f, Theme.MUTED);
        names.add(fileLabel);
        names.add(saveStateLabel);
        left.add(names);

        JPanel tools = new JPanel(new GridBagLayout());
        tools.setOpaque(false);
        JPanel toolRow = Ui.row(FlowLayout.CENTER, 2);
        for (Tool tl : Tool.values()) {
            Ui.FlatButton b = new Ui.FlatButton(t(tl.label), Icons.get(tl.icon, 22), Ui.FlatButton.Style.TOOL).vertical().tip(t(tl.tip));
            b.addActionListener(e -> toolClicked(tl));
            toolButtons.put(tl, b);
            toolRow.add(b);
            if (tl == Tool.SELECT) toolRow.add(Ui.divider());
        }
        tools.add(toolRow);

        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.X_AXIS));
        undoButton = new Ui.FlatButton(null, Icons.get("undo", 20), Ui.FlatButton.Style.GHOST).size(38, 0).tip(t("Undo") + " (Ctrl+Z)");
        undoButton.addActionListener(e -> undo());
        redoButton = new Ui.FlatButton(null, Icons.get("redo", 20), Ui.FlatButton.Style.GHOST).size(38, 0).tip(t("Redo") + " (Ctrl+Y)");
        redoButton.addActionListener(e -> redo());
        saveButton = new Ui.FlatButton(t("Save"), Icons.get("save", 18), Ui.FlatButton.Style.PRIMARY).size(38, 16)
                .tip(t("Save your PDF") + " (Ctrl+S)");
        saveButton.setEnabled(!saving);
        saveButton.addActionListener(e -> save(false, null));
        Ui.FlatButton more = new Ui.FlatButton(null, Icons.get("chevron", 16), Ui.FlatButton.Style.PRIMARY).size(38, 0)
                .tip(t("More ways to save"));
        more.addActionListener(e -> showSaveMenu(more));
        right.add(undoButton);
        right.add(redoButton);
        right.add(Box.createHorizontalStrut(10));
        right.add(saveButton);
        right.add(Box.createHorizontalStrut(2));
        right.add(more);

        bar.add(left, BorderLayout.WEST);
        bar.add(tools, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JComponent buildOptionsBar() {
        JPanel wrap = new JPanel(new GridBagLayout());
        wrap.setBackground(Theme.SUBTLE);
        wrap.setBorder(new CompoundBorder(new MatteBorder(0, 0, 1, 0, Theme.BORDER), new EmptyBorder(0, 12, 0, 12)));
        GridBagConstraints c = new GridBagConstraints();
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        wrap.add(optionsBar, c);
        wrap.setPreferredSize(new Dimension(10, 48));
        return wrap;
    }

    private void setupThumbList() {
        thumbList.setCellRenderer(new ThumbRenderer());
        thumbList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        thumbList.setFocusable(false);
        thumbList.addListSelectionListener(e -> {
            if (syncingThumbs || e.getValueIsAdjusting()) return;
            int i = thumbList.getSelectedIndex();
            if (i >= 0 && i < views.size()) {
                currentPage = views.get(i).page;
                scrollToPage(i);
            }
        });
        thumbList.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeMenu(e);
            }

            private void maybeMenu(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int i = thumbList.locationToIndex(e.getPoint());
                if (i >= 0) showPageMenu(thumbModel.get(i), thumbList, e.getPoint(), null);
            }
        });
    }

    private JComponent buildSidebar() {
        JPanel side = new JPanel(new BorderLayout());
        side.setBackground(Theme.SURFACE);
        side.setBorder(new MatteBorder(0, 0, 0, 1, Theme.BORDER));
        side.setPreferredSize(new Dimension(204, 10));

        JLabel head = Ui.label(t("Pages"), Font.BOLD, 13f, Theme.MUTED);
        head.setBorder(new EmptyBorder(12, 16, 4, 10));
        side.add(head, BorderLayout.NORTH);

        thumbList.setBackground(Theme.SURFACE);
        JScrollPane sp = Ui.scroll(thumbList, Theme.SURFACE);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        side.add(sp, BorderLayout.CENTER);

        JPanel actions = new JPanel(new GridLayout(1, 3, 0, 0));
        actions.setBackground(Theme.SURFACE);
        actions.setBorder(new CompoundBorder(new MatteBorder(1, 0, 0, 0, Theme.BORDER), new EmptyBorder(6, 6, 6, 6)));
        Ui.FlatButton rotate = new Ui.FlatButton(t("Rotate"), Icons.get("rotate", 18), Ui.FlatButton.Style.TOOL).vertical()
                .tip(t("Turn the current page a quarter turn to the right"));
        rotate.addActionListener(e -> rotatePage(currentPage()));
        Ui.FlatButton add = new Ui.FlatButton(t("Add page"), Icons.get("addpage", 18), Ui.FlatButton.Style.TOOL).vertical()
                .tip(t("Add a blank page after the current page"));
        add.addActionListener(e -> addPageAfter(currentPage()));
        deletePageButton = new Ui.FlatButton(t("Delete"), Icons.get("trash", 18), Ui.FlatButton.Style.TOOL).vertical()
                .tip(t("Delete the current page"));
        deletePageButton.addActionListener(e -> deletePage(currentPage()));
        actions.add(rotate);
        actions.add(add);
        actions.add(deletePageButton);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.add(actions, BorderLayout.NORTH);
        bottom.add(Nav.footer(app, 8), BorderLayout.SOUTH);
        side.add(bottom, BorderLayout.SOUTH);
        return side;
    }

    private JComponent buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Theme.SURFACE);
        bar.setBorder(new CompoundBorder(new MatteBorder(1, 0, 0, 0, Theme.BORDER), new EmptyBorder(3, 14, 3, 10)));
        pageLabel = Ui.label(" ", Font.PLAIN, 12.5f, Theme.MUTED);
        bar.add(pageLabel, BorderLayout.WEST);

        JPanel z = new JPanel();
        z.setOpaque(false);
        z.setLayout(new BoxLayout(z, BoxLayout.X_AXIS));
        Ui.FlatButton out = new Ui.FlatButton(null, Icons.get("minus", 16), Ui.FlatButton.Style.GHOST).size(30, 0).tip(t("Zoom out") + " (Ctrl+−)");
        out.addActionListener(e -> zoomStep(-1));
        zoomButton = new Ui.FlatButton("100%", null, Ui.FlatButton.Style.GHOST).size(30, 8).tip(t("Choose a zoom level"));
        zoomButton.setFont(Theme.font(Font.PLAIN, 12.5f));
        zoomButton.addActionListener(e -> showZoomMenu());
        Ui.FlatButton in = new Ui.FlatButton(null, Icons.get("plus", 16), Ui.FlatButton.Style.GHOST).size(30, 0).tip(t("Zoom in") + " (Ctrl++)");
        in.addActionListener(e -> zoomStep(1));
        Ui.FlatButton fit = new Ui.FlatButton(t("Fit width"), Icons.get("fit", 15), Ui.FlatButton.Style.GHOST).size(30, 8)
                .tip(t("Make the page fill the window") + " (Ctrl+0)");
        fit.setFont(Theme.font(Font.PLAIN, 12.5f));
        fit.addActionListener(e -> setZoom(fitWidthZoom(), null));
        z.add(out);
        z.add(zoomButton);
        z.add(in);
        z.add(Box.createHorizontalStrut(6));
        z.add(fit);
        bar.add(z, BorderLayout.EAST);
        return bar;
    }

    // =================================================================== pages

    private void rebuildPages() {
        pagesPanel.removeAll();
        views.clear();
        viewOf.clear();
        Cursor c = cursorForTool();
        for (PageModel pm : session.pages) {
            PageView pv = new PageView(pm, this);
            pv.setCursor(c);
            views.add(pv);
            viewOf.put(pm, pv);
            pagesPanel.add(pv);
        }
        pagesPanel.revalidate();
        pagesPanel.repaint();
        if (currentPage == null || !session.pages.contains(currentPage)) currentPage = session.pages.get(0);
        syncThumbs();
        updatePageStatus();
        updateSaveState();
        deletePageButton.setEnabled(session.pages.size() > 1);
        SwingUtilities.invokeLater(this::onViewportChanged);
    }

    private void syncThumbs() {
        syncingThumbs = true;
        thumbModel.clear();
        for (PageModel pm : session.pages) thumbModel.addElement(pm);
        int i = session.pages.indexOf(currentPage());
        if (i >= 0) thumbList.setSelectedIndex(i);
        syncingThumbs = false;
    }

    private PageModel currentPage() {
        if (currentPage == null || !session.pages.contains(currentPage)) currentPage = session.pages.get(0);
        return currentPage;
    }

    private void onViewportChanged() {
        if (views.isEmpty()) return;
        Rectangle vr = scroll.getViewport().getViewRect();
        Rectangle near = new Rectangle(vr.x, vr.y - vr.height, Math.max(1, vr.width), vr.height * 3);
        int probe = vr.y + vr.height / 3;
        PageModel cur = null;
        for (PageView pv : views) {
            Rectangle b = pv.getBounds();
            pv.page.visible = b.intersects(near);
            if (cur == null && b.y + b.height + PagesPanel.GAP / 2 >= probe) cur = pv.page;
        }
        if (cur == null) cur = views.get(views.size() - 1).page;
        if (cur != currentPage) {
            currentPage = cur;
            updatePageStatus();
            syncingThumbs = true;
            int i = session.pages.indexOf(cur);
            thumbList.setSelectedIndex(i);
            thumbList.ensureIndexIsVisible(i);
            syncingThumbs = false;
        }
        if (tool == Tool.TEXT || tool == Tool.HIGHLIGHT) {
            for (PageView pv : views) {
                if (pv.page.visible) session.requestGlyphs(pv.page, pv::repaint);
            }
        }
    }

    private void updatePageStatus() {
        if (pageLabel == null) return;
        int i = session.pages.indexOf(currentPage()) + 1;
        pageLabel.setText(f("Page {0} of {1}", i, session.pages.size()));
    }

    private void scrollToPage(int i) {
        if (i < 0 || i >= views.size()) return;
        scroll.validate();
        PageView pv = views.get(i);
        JViewport vp = scroll.getViewport();
        int maxY = Math.max(0, pagesPanel.getHeight() - vp.getExtentSize().height);
        int y = Math.max(0, Math.min(pv.getY() - 16, maxY));
        vp.setViewPosition(new Point(vp.getViewPosition().x, y));
    }

    private void repaintViews() {
        for (PageView pv : views) pv.repaint();
    }

    private void repaintPage(PageModel pm) {
        if (pm == null) return;
        PageView pv = viewOf.get(pm);
        if (pv != null) pv.repaint();
    }

    void requestRender(PageView pv, double scale) {
        session.requestRender(pv.page, scale, pv::repaint);
    }

    private PageView viewAt(Point p) {
        for (PageView pv : views) if (pv.getBounds().contains(p)) return pv;
        return null;
    }

    private Point2D visibleCenter(PageModel pm) {
        PageView pv = viewOf.get(pm);
        if (pv == null) return new Point2D.Double(pm.width() / 2, pm.height() / 2);
        Rectangle vr = scroll.getViewport().getViewRect();
        Rectangle b = pv.getBounds();
        Rectangle inter = vr.intersection(b);
        if (inter.isEmpty()) return new Point2D.Double(pm.width() / 2, pm.height() / 2);
        return new Point2D.Double((inter.getCenterX() - b.x) / zoom, (inter.getCenterY() - b.y) / zoom);
    }

    // =================================================================== zoom

    private double fitWidthZoom() {
        double maxW = 1;
        for (PageModel pm : session.pages) maxW = Math.max(maxW, pm.width());
        int avail = scroll.getViewport().getWidth() - 2 * PagesPanel.PAD - 4;
        return Math.max(0.25, Math.min(4.0, avail / maxW));
    }

    private void zoomStep(int dir) {
        if (dir > 0) {
            for (double s : ZOOMS) {
                if (s > zoom + 0.001) {
                    setZoom(s, null);
                    return;
                }
            }
        } else {
            for (int i = ZOOMS.length - 1; i >= 0; i--) {
                if (ZOOMS[i] < zoom - 0.001) {
                    setZoom(ZOOMS[i], null);
                    return;
                }
            }
        }
    }

    private void setZoom(double z, Point anchor) {
        z = Math.max(0.25, Math.min(4.0, z));
        if (Math.abs(z - zoom) < 1e-4) return;
        commitEdit();
        JViewport vp = scroll.getViewport();
        if (anchor == null) anchor = new Point(vp.getWidth() / 2, vp.getHeight() / 2);
        Point pos = vp.getViewPosition();
        int vx = pos.x + anchor.x, vy = pos.y + anchor.y;
        PageView ref = null;
        for (PageView pv : views) {
            ref = pv;
            if (pv.getY() + pv.getHeight() >= vy) break;
        }
        double px = 0, py = 0;
        if (ref != null) {
            px = (vx - ref.getX()) / zoom;
            py = (vy - ref.getY()) / zoom;
        }
        zoom = z;
        refreshZoom();
        scroll.validate();
        if (ref != null) {
            int nx = (int) Math.round(ref.getX() + px * zoom) - anchor.x;
            int ny = (int) Math.round(ref.getY() + py * zoom) - anchor.y;
            Dimension view = pagesPanel.getSize(), ext = vp.getExtentSize();
            nx = Math.max(0, Math.min(nx, view.width - ext.width));
            ny = Math.max(0, Math.min(ny, view.height - ext.height));
            vp.setViewPosition(new Point(nx, ny));
        }
    }

    private void refreshZoom() {
        pagesPanel.revalidate();
        pagesPanel.repaint();
        if (zoomButton == null) return;
        zoomButton.setText(Math.round(zoom * 100) + "%");
        zoomButton.revalidate();
        zoomButton.repaint();
    }

    private void showZoomMenu() {
        Ui.Menu m = new Ui.Menu();
        for (double s : new double[]{0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0}) {
            Ui.MenuRow r = m.item(null, Math.round(s * 100) + "%", () -> setZoom(s, null));
            r.checked = Math.abs(s - zoom) < 0.005;
        }
        m.separator();
        m.item(Icons.get("fit", 16), t("Fit width"), () -> setZoom(fitWidthZoom(), null)).hint("Ctrl+0");
        m.showAbove(zoomButton);
    }

    private void installWheelZoom() {
        MouseWheelListener[] original = scroll.getMouseWheelListeners();
        for (MouseWheelListener l : original) scroll.removeMouseWheelListener(l);
        scroll.addMouseWheelListener(e -> {
            if (e.isControlDown()) {
                Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), scroll.getViewport());
                setZoom(zoom * Math.pow(1.12, -e.getPreciseWheelRotation()), p);
            } else {
                for (MouseWheelListener l : original) l.mouseWheelMoved(e);
            }
        });
    }

    // =================================================================== keyboard, drop, paste

    private void installKeys() {
        bind("ctrl Z", this::undo);
        bind("ctrl Y", this::redo);
        bind("ctrl shift Z", this::redo);
        bind("ctrl S", () -> save(false, null));
        bind("ctrl shift S", () -> save(true, null));
        bind("DELETE", this::deleteSelected);
        bind("BACK_SPACE", this::deleteSelected);
        bind("ESCAPE", this::escape);
        bind("ctrl V", this::paste);
        bind("ctrl D", this::duplicateSelected);
        for (String k : new String[]{"ctrl EQUALS", "ctrl PLUS", "ctrl ADD", "ctrl shift EQUALS"}) bind(k, () -> zoomStep(1));
        for (String k : new String[]{"ctrl MINUS", "ctrl SUBTRACT"}) bind(k, () -> zoomStep(-1));
        for (String k : new String[]{"ctrl 0", "ctrl NUMPAD0"}) bind(k, () -> setZoom(fitWidthZoom(), null));
        bindPages("LEFT", () -> nudge(-1, 0));
        bindPages("RIGHT", () -> nudge(1, 0));
        bindPages("UP", () -> nudge(0, -1));
        bindPages("DOWN", () -> nudge(0, 1));
        bindPages("shift LEFT", () -> nudge(-10, 0));
        bindPages("shift RIGHT", () -> nudge(10, 0));
        bindPages("shift UP", () -> nudge(0, -10));
        bindPages("shift DOWN", () -> nudge(0, 10));
    }

    private void bind(String key, Runnable r) {
        KeyStroke ks = KeyStroke.getKeyStroke(key);
        if (ks == null) return;
        String name = "nebula:" + key;
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(ks, name);
        getActionMap().put(name, Ui.action(r));
    }

    private void bindPages(String key, Runnable r) {
        KeyStroke ks = KeyStroke.getKeyStroke(key);
        if (ks == null) return;
        String name = "nebula:" + key;
        pagesPanel.getInputMap(WHEN_FOCUSED).put(ks, name);
        pagesPanel.getActionMap().put(name, Ui.action(r));
    }

    private void installDrop() {
        new DropTarget(pagesPanel, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent e) {
                if (!e.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    e.rejectDrop();
                    return;
                }
                e.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    List<?> files = (List<?>) e.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    e.dropComplete(true);
                    Point p = e.getLocation();
                    SwingUtilities.invokeLater(() -> dropFiles(files, p));
                } catch (Exception ex) {
                    e.dropComplete(false);
                }
            }
        }, true);
    }

    private void dropFiles(List<?> files, Point p) {
        for (Object o : files) {
            if (!(o instanceof File file)) continue;
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                app.openFile(file);
                return;
            }
            if (ImageUtil.isImageFile(file)) {
                PageView pv = viewAt(p);
                PageModel pm = pv != null ? pv.page : currentPage();
                Point2D at = pv != null ? new Point2D.Double((p.x - pv.getX()) / zoom, (p.y - pv.getY()) / zoom) : null;
                insertPictureFile(file, pm, at);
                return;
            }
        }
    }

    private void paste() {
        if (editor != null) return;
        Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
        try {
            if (cb.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
                List<?> files = (List<?>) cb.getData(DataFlavor.javaFileListFlavor);
                for (Object o : files) {
                    if (o instanceof File file && ImageUtil.isImageFile(file)) {
                        insertPictureFile(file, currentPage(), null);
                        return;
                    }
                }
            }
            if (cb.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                Image im = (Image) cb.getData(DataFlavor.imageFlavor);
                insertPicture(new Element.Picture(ImageUtil.toBuffered(im), null, false), currentPage(), null, 0.6);
                return;
            }
            if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                String s = ((String) cb.getData(DataFlavor.stringFlavor)).replace("\r\n", "\n").replace('\r', '\n');
                if (s.isBlank()) return;
                PageModel pm = currentPage();
                Point2D c = visibleCenter(pm);
                Element.Text txt = new Element.Text(textFamily, textBold, textSize, textColor);
                txt.text = s;
                txt.x = Math.max(8, c.getX() - txt.textWidth() / 2);
                txt.y = Math.max(8, c.getY() - txt.bounds().getHeight() / 2);
                checkpoint();
                pm.elements.add(txt);
                if (tool != Tool.SELECT) setTool(Tool.SELECT);
                select(pm, txt);
                thumbList.repaint();
            }
        } catch (Exception ignored) {
            // nothing usable on the clipboard
        }
    }

    // =================================================================== tools & options

    private void toolClicked(Tool tl) {
        switch (tl) {
            case IMAGE -> chooseImage();
            case SIGN -> addSignature();
            default -> setTool(tl);
        }
    }

    private void setTool(Tool tl) {
        commitEdit();
        tool = tl;
        selPage = null;
        selected = null;
        hoverRun = null;
        hoverPage = null;
        for (Map.Entry<Tool, Ui.FlatButton> en : toolButtons.entrySet()) en.getValue().setActive(en.getKey() == tl);
        Cursor c = cursorForTool();
        for (PageView pv : views) pv.setCursor(c);
        if (tl == Tool.TEXT || tl == Tool.HIGHLIGHT) {
            for (PageView pv : views) {
                if (pv.page.visible) session.requestGlyphs(pv.page, pv::repaint);
            }
        }
        refreshOptions();
        repaintViews();
    }

    private Cursor cursorForTool() {
        return switch (tool) {
            case TEXT -> Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR);
            case SELECT, IMAGE, SIGN -> Cursor.getDefaultCursor();
            default -> Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR);
        };
    }

    private void select(PageModel pm, Element e) {
        selPage = e == null ? null : pm;
        selected = e;
        refreshOptions();
        repaintViews();
    }

    private static boolean isHighlight(Element e) {
        return e instanceof Element.Fill fl && fl.kind == Element.Fill.Kind.HIGHLIGHT;
    }

    private void refreshOptions() {
        optionsBar.removeAll();
        Element target = editText != null ? editText : selected;
        String hint;
        if (editText != null || selected instanceof Element.Text || (selected == null && tool == Tool.TEXT)) {
            addTextControls(target instanceof Element.Text tx ? tx : null);
            hint = editText != null ? t("Type your text. Click outside the box when you're done.")
                    : selected != null ? t("Double-click the text to change the words.")
                    : t("Click anywhere to type. To change existing text, just click on it.");
        } else if (selected instanceof Element.Ink || (selected == null && tool == Tool.DRAW)) {
            addColors(INK, target != null ? target.color() : drawColor, true);
            addWidths(new float[]{1.5f, 3f, 6f}, target != null ? target.lineWidth() : drawWidth);
            hint = selected != null ? t(MOVE_HINT) : t("Hold down the mouse button and drag to draw.");
        } else if (isHighlight(selected) || (selected == null && tool == Tool.HIGHLIGHT)) {
            addColors(HIGHLIGHTS, target != null ? target.color() : highlightColor, false);
            hint = selected != null ? t(MOVE_HINT) : t("Drag across text to highlight it, or just click a line of text.");
        } else if (selected instanceof Element.Figure || (selected == null && tool == Tool.SHAPES)) {
            if (selected == null) addShapeKinds();
            addColors(INK, target != null ? target.color() : shapeColor, true);
            addWidths(new float[]{1.5f, 2.5f, 5f}, target != null ? target.lineWidth() : shapeWidth);
            hint = selected != null ? t(MOVE_HINT) : t("Drag on the page to draw the shape.");
        } else if (selected == null && tool == Tool.WHITEOUT) {
            hint = t("Drag over anything you want to hide. It will be covered in white.");
        } else if (selected != null) {
            hint = t(MOVE_HINT);
        } else {
            hint = t("Pick a tool above to start editing. Use Select to move or delete anything you've added.");
        }

        if (selected != null && editText == null) {
            if (optionsBar.getComponentCount() > 0) optionsBar.add(Ui.divider());
            if (selected instanceof Element.Text) {
                Ui.FlatButton edit = new Ui.FlatButton(t("Edit text"), Icons.get("text", 16), Ui.FlatButton.Style.GHOST).size(32, 10);
                edit.addActionListener(e -> {
                    if (selected instanceof Element.Text tx) startEdit(selPage, tx, false, null, null, null);
                });
                optionsBar.add(edit);
            }
            Ui.FlatButton dup = new Ui.FlatButton(t("Duplicate"), Icons.get("copy", 16), Ui.FlatButton.Style.GHOST).size(32, 10)
                    .tip(t("Make a copy") + " (Ctrl+D)");
            dup.addActionListener(e -> duplicateSelected());
            Ui.FlatButton del = new Ui.FlatButton(t("Delete"), Icons.get("trash", 16), Ui.FlatButton.Style.DANGER).size(32, 10)
                    .tip(t("Remove it (Delete key)"));
            del.addActionListener(e -> deleteSelected());
            optionsBar.add(dup);
            optionsBar.add(del);
        }
        if (optionsBar.getComponentCount() > 0) optionsBar.add(Box.createHorizontalStrut(8));
        optionsBar.add(Ui.label(hint, Font.PLAIN, 13f, Theme.MUTED));
        optionsBar.revalidate();
        optionsBar.repaint();
    }

    private Element.Text currentTextTarget() {
        return editText != null ? editText : selected instanceof Element.Text tx ? tx : null;
    }

    private void addTextControls(Element.Text txt) {
        FontRegistry.Family fam = txt != null ? txt.family : textFamily;
        float size = txt != null ? txt.size : textSize;
        boolean bold = txt != null ? txt.bold : textBold;
        Color color = txt != null ? txt.color : textColor;

        optionsBar.add(Ui.label(t("Font"), Font.PLAIN, 13f, Theme.MUTED));
        Ui.Choice<FontRegistry.Family> famBox = new Ui.Choice<>(Arrays.asList(FontRegistry.Family.values()), fam,
                FontRegistry::displayName, x -> FontRegistry.awt(x, false, 14f), 160, x -> applyTextStyle(x, null, null));
        famBox.setToolTipText(t("Font"));
        optionsBar.add(famBox);

        List<Float> sizes = new ArrayList<>();
        for (float s : SIZES) sizes.add(s);
        float shown = Math.round(size * 10) / 10f;
        if (!sizes.contains(shown)) {
            sizes.add(shown);
            sizes.sort(Float::compare);
        }
        Ui.FlatButton smaller = new Ui.FlatButton(null, Icons.get("minus", 14), Ui.FlatButton.Style.GHOST).size(30, 0).tip(t("Smaller text"));
        smaller.addActionListener(e -> stepSize(-1));
        Ui.Choice<Float> sizeBox = new Ui.Choice<>(sizes, shown, EditorScreen::formatSize, null, 64, s -> applyTextStyle(null, s, null));
        sizeBox.setToolTipText(t("Text size"));
        Ui.FlatButton bigger = new Ui.FlatButton(null, Icons.get("plus", 14), Ui.FlatButton.Style.GHOST).size(30, 0).tip(t("Bigger text"));
        bigger.addActionListener(e -> stepSize(1));
        JPanel sizeRow = Ui.row(FlowLayout.LEFT, 2);
        sizeRow.add(smaller);
        sizeRow.add(sizeBox);
        sizeRow.add(bigger);
        optionsBar.add(sizeRow);

        Ui.FlatButton boldButton = new Ui.FlatButton("B", null, Ui.FlatButton.Style.TOOL).size(32, 11).tip(t("Bold"));
        boldButton.setFont(Theme.font(Font.BOLD, 15f));
        boldButton.setActive(bold);
        boldButton.addActionListener(e -> {
            Element.Text cur = currentTextTarget();
            applyTextStyle(null, null, !(cur != null ? cur.bold : textBold));
        });
        optionsBar.add(boldButton);
        optionsBar.add(Ui.divider());
        addColors(INK, color, true);
    }

    private void stepSize(int dir) {
        Element.Text cur = currentTextTarget();
        float size = cur != null ? cur.size : textSize;
        float next = size;
        if (dir > 0) {
            for (float s : SIZES) {
                if (s > size + 0.01f) {
                    next = s;
                    break;
                }
            }
        } else {
            for (int i = SIZES.length - 1; i >= 0; i--) {
                if (SIZES[i] < size - 0.01f) {
                    next = SIZES[i];
                    break;
                }
            }
        }
        if (next != size) applyTextStyle(null, next, null);
    }

    private static String formatSize(float s) {
        return Math.abs(s - Math.round(s)) < 0.01 ? String.valueOf(Math.round(s)) : String.valueOf(Math.round(s * 10) / 10.0);
    }

    private void addColors(Color[] palette, Color current, boolean allowCustom) {
        optionsBar.add(Ui.label(t("Color"), Font.PLAIN, 13f, Theme.MUTED));
        JPanel row = Ui.row(FlowLayout.LEFT, 0);
        boolean matched = false;
        for (Color c : palette) {
            boolean sel = current != null && current.getRGB() == c.getRGB();
            matched |= sel;
            row.add(new Ui.Swatch(c, sel, () -> applyColor(c)));
        }
        if (allowCustom) row.add(new Ui.Swatch(null, !matched && current != null, this::pickColor));
        optionsBar.add(row);
    }

    private void addWidths(float[] widths, float current) {
        optionsBar.add(Ui.divider());
        optionsBar.add(Ui.label(t("Line"), Font.PLAIN, 13f, Theme.MUTED));
        String[] names = {t("Thin"), t("Medium"), t("Thick")};
        JPanel row = Ui.row(FlowLayout.LEFT, 2);
        for (int i = 0; i < widths.length; i++) {
            float w = widths[i];
            row.add(new Ui.WidthChip(w, names[i], Math.abs(w - current) < 0.01, () -> applyWidth(w)));
        }
        optionsBar.add(row);
    }

    private void addShapeKinds() {
        JPanel row = Ui.row(FlowLayout.LEFT, 2);
        for (Element.Figure.Kind k : Element.Figure.Kind.values()) {
            String icon = switch (k) {
                case RECT -> "rect";
                case ELLIPSE -> "ellipse";
                case LINE -> "line";
                case ARROW -> "arrow";
            };
            String tip = switch (k) {
                case RECT -> t("Box");
                case ELLIPSE -> t("Circle");
                case LINE -> t("Line");
                case ARROW -> t("Arrow");
            };
            Ui.FlatButton b = new Ui.FlatButton(null, Icons.get(icon, 20), Ui.FlatButton.Style.TOOL).size(34, 0).tip(tip);
            b.setActive(k == shapeKind);
            b.addActionListener(e -> {
                shapeKind = k;
                refreshOptions();
            });
            row.add(b);
        }
        optionsBar.add(row);
        optionsBar.add(Ui.divider());
    }

    private void applyTextStyle(FontRegistry.Family fam, Float size, Boolean bold) {
        if (fam != null) textFamily = fam;
        if (size != null) textSize = size;
        if (bold != null) textBold = bold;
        Element.Text txt = currentTextTarget();
        if (txt != null) {
            boolean differs = (fam != null && fam != txt.family) || (size != null && Math.abs(size - txt.size) > 0.01) || (bold != null && bold != txt.bold);
            if (differs) {
                if (editText == null) checkpoint();
                else editStyleChanged = true;
                if (fam != null) txt.family = fam;
                if (size != null) txt.size = size;
                if (bold != null) txt.bold = bold;
                if (editText != null) applyEditorFont();
                repaintPage(editText != null ? editPage : selPage);
                thumbList.repaint();
            }
            if (editor != null) editor.requestFocusInWindow();
        }
        SwingUtilities.invokeLater(this::refreshOptions);
    }

    private void applyColor(Color c) {
        if (editText != null) {
            textColor = c;
            editText.color = c;
            editStyleChanged = true;
            editor.setForeground(c);
            editor.setSelectedTextColor(c);
            editor.requestFocusInWindow();
            repaintPage(editPage);
        } else if (selected != null) {
            if (selected.color() != null && selected.color().getRGB() != c.getRGB()) {
                checkpoint();
                selected.setColor(c);
            }
            rememberColor(selected, c);
            repaintPage(selPage);
            thumbList.repaint();
        } else {
            switch (tool) {
                case TEXT -> textColor = c;
                case DRAW -> drawColor = c;
                case HIGHLIGHT -> highlightColor = c;
                case SHAPES -> shapeColor = c;
                default -> { }
            }
        }
        refreshOptions();
    }

    private void rememberColor(Element e, Color c) {
        if (e instanceof Element.Text) textColor = c;
        else if (e instanceof Element.Ink) drawColor = c;
        else if (isHighlight(e)) highlightColor = c;
        else if (e instanceof Element.Figure) shapeColor = c;
    }

    private void applyWidth(float w) {
        if (selected != null) {
            if (Math.abs(selected.lineWidth() - w) > 0.01) {
                checkpoint();
                selected.setLineWidth(w);
            }
            if (selected instanceof Element.Ink) drawWidth = w;
            else shapeWidth = w;
            repaintPage(selPage);
            thumbList.repaint();
        } else if (tool == Tool.DRAW) {
            drawWidth = w;
        } else {
            shapeWidth = w;
        }
        refreshOptions();
    }

    private void pickColor() {
        Color cur;
        if (editText != null) cur = editText.color;
        else if (selected != null && selected.color() != null) cur = selected.color();
        else cur = switch (tool) {
            case TEXT -> textColor;
            case DRAW -> drawColor;
            case HIGHLIGHT -> highlightColor;
            default -> shapeColor;
        };
        Color c = Ui.chooseColor(this, cur);
        if (c != null) applyColor(new Color(c.getRed(), c.getGreen(), c.getBlue()));
        else if (editor != null) editor.requestFocusInWindow();
    }

    // =================================================================== mouse on pages

    void pagePressed(PageView pv, Point2D.Double p, MouseEvent e) {
        pagesPanel.requestFocusInWindow();
        if (editor != null) {
            commitEdit();
            return;
        }
        PageModel pm = pv.page;
        if (currentPage != pm) {
            currentPage = pm;
            updatePageStatus();
            syncingThumbs = true;
            thumbList.setSelectedIndex(session.pages.indexOf(pm));
            syncingThumbs = false;
        }
        if (e.isPopupTrigger() || SwingUtilities.isRightMouseButton(e)) {
            Element hit = hitTest(pm, p);
            if (hit != null) select(pm, hit);
            showPageMenu(pm, pv, e.getPoint(), hit);
            return;
        }
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        dragChanged = false;
        switch (tool) {
            case SELECT -> pressSelect(pm, p, e);
            case TEXT -> pressText(pm, p);
            case DRAW -> {
                checkpoint();
                Element.Ink ink = new Element.Ink(drawColor, drawWidth);
                ink.add(p.x, p.y);
                pm.elements.add(ink);
                creating = ink;
                creatingPreview = false;
                createPage = pm;
                drag = Drag.CREATE;
                dragLast = p;
            }
            case HIGHLIGHT, SHAPES, WHITEOUT -> {
                drag = Drag.CREATE;
                createPage = pm;
                dragStart = p;
                creating = makePreview(p, p);
                creatingPreview = true;
            }
            default -> { }
        }
        pv.repaint();
    }

    private void pressSelect(PageModel pm, Point2D.Double p, MouseEvent e) {
        if (selected != null && selPage == pm) {
            int h = handleAt(p);
            if (h >= 0) {
                drag = Drag.RESIZE;
                dragHandle = h;
                dragStartBounds = selected.bounds();
                return;
            }
        }
        Element hit = hitTest(pm, p);
        if (hit == null) {
            select(null, null);
            return;
        }
        select(pm, hit);
        if (e.getClickCount() >= 2 && hit instanceof Element.Text tx) {
            startEdit(pm, tx, false, null, null, p);
            return;
        }
        drag = Drag.MOVE;
        dragLast = p;
    }

    private void pressText(PageModel pm, Point2D.Double p) {
        Element hit = hitTest(pm, p);
        if (hit instanceof Element.Text tx) {
            startEdit(pm, tx, false, null, null, p);
            return;
        }
        PageModel.TextRun run = runAt(pm, p);
        if (run != null) {
            startReplace(pm, run, p);
            return;
        }
        DocState before = snapshot();
        Element.Text txt = new Element.Text(textFamily, textBold, textSize, textColor);
        txt.x = p.x;
        txt.y = p.y - txt.lineHeight() / 2;
        pm.elements.add(txt);
        startEdit(pm, txt, true, before, "", null);
    }

    private Element makePreview(Point2D.Double a, Point2D.Double b) {
        return switch (tool) {
            case HIGHLIGHT -> new Element.Fill(Element.Fill.Kind.HIGHLIGHT, Element.rect(a.x, a.y, b.x, b.y), highlightColor);
            case WHITEOUT -> new Element.Fill(Element.Fill.Kind.WHITEOUT, Element.rect(a.x, a.y, b.x, b.y), Color.WHITE);
            default -> new Element.Figure(shapeKind, a.x, a.y, b.x, b.y, shapeColor, shapeWidth);
        };
    }

    void pageDragged(PageView pv, Point2D.Double p, MouseEvent e) {
        switch (drag) {
            case MOVE -> {
                if (selected == null) return;
                double dx = p.x - dragLast.x, dy = p.y - dragLast.y;
                if (dx == 0 && dy == 0) return;
                if (!dragChanged) {
                    checkpoint();
                    dragChanged = true;
                }
                selected.moveBy(dx, dy);
                dragLast = p;
            }
            case RESIZE -> {
                if (selected == null) return;
                Rectangle2D nb = resizedBounds(p, e.isShiftDown());
                if (!dragChanged) {
                    checkpoint();
                    dragChanged = true;
                }
                selected.resize(selected.bounds(), nb);
            }
            case CREATE -> {
                if (creating instanceof Element.Ink ink) {
                    if (p.distance(dragLast) * zoom >= 1.5) {
                        ink.add(p.x, p.y);
                        dragLast = p;
                    }
                } else {
                    creating = makePreview(dragStart, p);
                }
            }
            default -> {
                return;
            }
        }
        pv.repaint();
    }

    private Rectangle2D resizedBounds(Point2D.Double p, boolean free) {
        Rectangle2D b0 = dragStartBounds;
        boolean left = dragHandle == 0 || dragHandle == 3, top = dragHandle == 0 || dragHandle == 1;
        double fx = left ? b0.getMaxX() : b0.getMinX(), fy = top ? b0.getMaxY() : b0.getMinY();
        double w = Math.max(6, left ? fx - p.x : p.x - fx), h = Math.max(6, top ? fy - p.y : p.y - fy);
        if ((selected.keepsAspect() && !free || selected instanceof Element.Text) && b0.getWidth() > 0 && b0.getHeight() > 0) {
            double ar = b0.getWidth() / b0.getHeight();
            if (w / h > ar) h = w / ar;
            else w = h * ar;
        }
        return new Rectangle2D.Double(left ? fx - w : fx, top ? fy - h : fy, w, h);
    }

    void pageReleased(PageView pv, Point2D.Double p, MouseEvent e) {
        Drag d = drag;
        drag = Drag.NONE;
        if (d == Drag.CREATE && createPage != null) {
            PageModel pm = createPage;
            if (creating instanceof Element.Ink ink) {
                if (ink.n == 1) ink.add(ink.xs[0], ink.ys[0]);
            } else if (creating != null) {
                Rectangle2D b = creating.bounds();
                boolean big = creating instanceof Element.Figure fg ? fg.bigEnough() : b.getWidth() >= 3 && b.getHeight() >= 3;
                if (big) {
                    checkpoint();
                    pm.elements.add(creating);
                } else if (tool == Tool.HIGHLIGHT) {
                    PageModel.TextRun run = runAt(pm, p);
                    if (run != null) {
                        checkpoint();
                        pm.elements.add(new Element.Fill(Element.Fill.Kind.HIGHLIGHT, Element.grow(run.box(), 1), highlightColor));
                    }
                }
            }
            creating = null;
            createPage = null;
            thumbList.repaint();
        } else if ((d == Drag.MOVE || d == Drag.RESIZE) && dragChanged) {
            thumbList.repaint();
        }
        pv.repaint();
    }

    void pageMoved(PageView pv, Point2D.Double p) {
        PageModel pm = pv.page;
        Cursor c;
        if (tool == Tool.SELECT) {
            int h = selected != null && selPage == pm ? handleAt(p) : -1;
            if (h >= 0) c = Cursor.getPredefinedCursor(h == 0 || h == 2 ? Cursor.NW_RESIZE_CURSOR : Cursor.NE_RESIZE_CURSOR);
            else if (hitTest(pm, p) != null) c = Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR);
            else c = Cursor.getDefaultCursor();
        } else {
            c = cursorForTool();
            if ((tool == Tool.TEXT || tool == Tool.HIGHLIGHT) && editor == null) {
                PageModel.TextRun run = tool == Tool.TEXT && hitTest(pm, p) instanceof Element.Text ? null : runAt(pm, p);
                if (run != hoverRun || hoverPage != pm) {
                    PageModel old = hoverPage;
                    hoverRun = run;
                    hoverPage = pm;
                    if (old != null && old != pm) repaintPage(old);
                    pv.repaint();
                }
            }
        }
        if (pv.getCursor() != c) pv.setCursor(c);
    }

    void pageExited(PageView pv) {
        if (hoverPage == pv.page) {
            hoverRun = null;
            hoverPage = null;
            pv.repaint();
        }
    }

    private Element hitTest(PageModel pm, Point2D p) {
        double tol = 4 / zoom;
        if (selected != null && selPage == pm && selected.hit(p, tol)) return selected;
        for (int i = pm.elements.size() - 1; i >= 0; i--) {
            Element e = pm.elements.get(i);
            if (e.hit(p, tol)) return e;
        }
        return null;
    }

    private Rectangle2D selectionRect(Rectangle2D b) {
        return new Rectangle2D.Double(b.getX() * zoom - 4, b.getY() * zoom - 4, b.getWidth() * zoom + 8, b.getHeight() * zoom + 8);
    }

    private static double[][] corners(Rectangle2D r) {
        return new double[][]{{r.getMinX(), r.getMinY()}, {r.getMaxX(), r.getMinY()}, {r.getMaxX(), r.getMaxY()}, {r.getMinX(), r.getMaxY()}};
    }

    private int handleAt(Point2D p) {
        double[][] c = corners(selectionRect(selected.bounds()));
        double px = p.getX() * zoom, py = p.getY() * zoom;
        for (int i = 0; i < 4; i++) {
            if (Math.abs(px - c[i][0]) <= 8 && Math.abs(py - c[i][1]) <= 8) return i;
        }
        return -1;
    }

    private PageModel.TextRun runAt(PageModel pm, Point2D p) {
        List<PageModel.TextRun> runs = pm.runs();
        if (runs == null) {
            session.requestGlyphs(pm, () -> repaintPage(pm));
            return null;
        }
        for (PageModel.TextRun r : runs) {
            if (Element.grow(r.box(), 1.5).contains(p) && !covered(pm, r)) return r;
        }
        return null;
    }

    private static boolean covered(PageModel pm, PageModel.TextRun r) {
        double cx = r.x() + r.w() / 2, cy = r.top() + r.h() / 2;
        for (Element e : pm.elements) {
            if (e instanceof Element.Text tx && tx.cover != null && tx.cover.contains(cx, cy)) return true;
            if (e instanceof Element.Fill fl && fl.kind == Element.Fill.Kind.WHITEOUT && fl.r.contains(cx, cy)) return true;
        }
        return false;
    }

    // =================================================================== painting (called by PageView)

    void paintPageContent(PageView pv, Graphics2D g) {
        PageModel pm = pv.page;
        for (Element e : pm.elements) {
            if (e == editText) {
                editText.paintCover(g);
                continue;
            }
            e.paint(g);
        }
        if (creating != null && creatingPreview && createPage == pm) {
            creating.paint(g);
            if (creating instanceof Element.Fill fl && fl.kind == Element.Fill.Kind.WHITEOUT) {
                g.setColor(new Color(0xA0A6B4));
                g.setStroke(new BasicStroke((float) (1 / zoom), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                        new float[]{(float) (4 / zoom), (float) (3 / zoom)}, 0f));
                g.draw(fl.r);
            }
        }
        if ((tool == Tool.TEXT || tool == Tool.HIGHLIGHT) && editor == null && drag == Drag.NONE && hoverPage == pm && hoverRun != null) {
            Rectangle2D r = Element.grow(hoverRun.box(), 1.5);
            Color base = tool == Tool.TEXT ? Theme.ACCENT : new Color(0xD4A017);
            g.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), 30));
            g.fill(r);
            g.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), 170));
            g.setStroke(new BasicStroke((float) (1.2 / zoom)));
            g.draw(r);
        }
    }

    void paintPageOverlay(PageView pv, Graphics2D g) {
        PageModel pm = pv.page;
        Theme.smooth(g);
        if (selected != null && selPage == pm && editor == null) {
            Rectangle2D r = selectionRect(selected.bounds());
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(1.5f));
            g.draw(r);
            for (double[] c : corners(r)) {
                Rectangle2D h = new Rectangle2D.Double(c[0] - 5, c[1] - 5, 10, 10);
                g.setColor(Color.WHITE);
                g.fill(h);
                g.setColor(Theme.ACCENT);
                g.draw(h);
            }
        }
        if (editor != null && editPage == pm) {
            Rectangle b = editor.getBounds();
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{5f, 3f}, 0f));
            g.draw(new RoundRectangle2D.Double(b.x - 5, b.y - 4, b.width + 10, b.height + 8, 6, 6));
        }
    }

    // =================================================================== typing text

    private void startReplace(PageModel pm, PageModel.TextRun run, Point2D.Double click) {
        DocState before = snapshot();
        Color bg = sampleBackground(pm, run.box());
        Color fg = sampleInk(pm, run.box(), bg);
        float size = (float) Math.max(4, Math.round(run.size() * 2) / 2.0);
        Element.Text txt = new Element.Text(run.family(), run.bold(), size, fg);
        txt.text = run.text();
        txt.x = run.x();
        txt.y = run.baseline() - txt.metrics().ascent() * size;
        txt.cover = Element.grow(run.box(), 1.0);
        txt.coverColor = bg;
        pm.elements.add(txt);
        startEdit(pm, txt, true, before, run.text(), click);
    }

    private void startEdit(PageModel pm, Element.Text txt, boolean added, DocState before, String original, Point2D caretAt) {
        commitEdit();
        PageView pv = viewOf.get(pm);
        if (pv == null) return;
        selPage = null;
        selected = null;
        editPage = pm;
        editText = txt;
        editAdded = added;
        editBefore = before != null ? before : snapshot();
        editOriginal = original != null ? original : txt.text;
        editStyleChanged = false;
        if (txt.cover == null) {
            // Editing your own text makes its style the one for the next new text.
            // Text that was already in the PDF doesn't, so new text keeps the style the user chose.
            textFamily = txt.family;
            textBold = txt.bold;
            textSize = txt.size;
            textColor = txt.color;
        }

        JTextArea area = new JTextArea(txt.text);
        editor = area;
        area.setOpaque(false);
        area.setBorder(BorderFactory.createEmptyBorder());
        area.setMargin(new Insets(0, 0, 0, 0));
        area.setForeground(txt.color);
        area.setSelectedTextColor(txt.color);
        area.setSelectionColor(Theme.alpha(Theme.ACCENT, 70));
        area.setCaretColor(Theme.ACCENT);
        area.setFont(txt.font().deriveFont((float) (txt.size * zoom)));
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                typed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                typed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }

            private void typed() {
                if (editor == area) {
                    editText.text = area.getText();
                    layoutEditor();
                }
            }
        });
        area.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "nebula:commit");
        area.getInputMap().put(KeyStroke.getKeyStroke("ctrl ENTER"), "nebula:commit");
        area.getActionMap().put("nebula:commit", Ui.action(this::commitEdit));
        pv.add(area);
        layoutEditor();
        area.requestFocusInWindow();
        area.setCaretPosition(area.getDocument().getLength());
        if (caretAt != null) {
            SwingUtilities.invokeLater(() -> {
                if (editor != area) return;
                int pos = area.viewToModel2D(new Point2D.Double((caretAt.getX() - txt.x) * zoom, (caretAt.getY() - txt.y) * zoom));
                if (pos >= 0) area.setCaretPosition(pos);
            });
        }
        refreshOptions();
        repaintViews();
    }

    private void applyEditorFont() {
        if (editor == null) return;
        editor.setFont(editText.font().deriveFont((float) (editText.size * zoom)));
        editor.setForeground(editText.color);
        editor.setSelectedTextColor(editText.color);
        layoutEditor();
    }

    private void layoutEditor() {
        if (editor == null) return;
        Dimension d = editor.getPreferredSize();
        int minW = (int) Math.ceil(editText.size * zoom * 2.5);
        editor.setBounds((int) Math.round(editText.x * zoom), (int) Math.round(editText.y * zoom), Math.max(d.width + 4, minW), Math.max(d.height, 8));
        repaintPage(editPage);
    }

    private void commitEdit() {
        if (editor == null) return;
        JTextArea area = editor;
        PageModel pm = editPage;
        Element.Text txt = editText;
        editor = null;
        editText = null;
        editPage = null;
        txt.text = area.getText();
        PageView pv = viewOf.get(pm);
        if (pv != null) {
            pv.remove(area);
            pv.repaint();
        }
        boolean changed;
        int idx = pm.elements.indexOf(txt);
        if (txt.text.isBlank()) {
            if (txt.cover != null && idx >= 0) {
                // The user deleted the words of existing text: keep the original covered up.
                pm.elements.set(idx, new Element.Fill(Element.Fill.Kind.WHITEOUT, txt.cover, txt.coverColor));
                changed = true;
            } else {
                if (idx >= 0) pm.elements.remove(idx);
                changed = !editAdded;
            }
        } else {
            changed = !txt.text.equals(editOriginal) || editStyleChanged;
            if (!changed && editAdded && idx >= 0) pm.elements.remove(idx);
        }
        if (changed) pushUndo(editBefore);
        editBefore = null;
        if (tool == Tool.SELECT && pm.elements.contains(txt)) {
            selPage = pm;
            selected = txt;
        }
        refreshOptions();
        repaintViews();
        thumbList.repaint();
        pagesPanel.requestFocusInWindow();
    }

    /** Finds the most common color just around the text, to cover the old words with. */
    private static Color sampleBackground(PageModel pm, Rectangle2D box) {
        if (!pm.imageFresh()) return Color.WHITE;
        BufferedImage img = pm.image;
        double s = pm.imageScale;
        int x0 = clamp((int) Math.floor((box.getX() - 2) * s), img.getWidth()), x1 = clamp((int) Math.ceil((box.getMaxX() + 2) * s), img.getWidth());
        int y0 = clamp((int) Math.floor((box.getY() - 2) * s), img.getHeight()), y1 = clamp((int) Math.ceil((box.getMaxY() + 2) * s), img.getHeight());
        Map<Integer, long[]> buckets = new HashMap<>();
        int stepX = Math.max(1, (x1 - x0) / 80), stepY = Math.max(1, (y1 - y0) / 20);
        for (int x = x0; x <= x1; x += stepX) {
            addSample(buckets, img.getRGB(x, y0));
            addSample(buckets, img.getRGB(x, y1));
        }
        for (int y = y0; y <= y1; y += stepY) {
            addSample(buckets, img.getRGB(x0, y));
            addSample(buckets, img.getRGB(x1, y));
        }
        long[] best = null;
        for (long[] b : buckets.values()) if (best == null || b[0] > best[0]) best = b;
        if (best == null || best[0] == 0) return Color.WHITE;
        return new Color((int) (best[1] / best[0]), (int) (best[2] / best[0]), (int) (best[3] / best[0]));
    }

    private static void addSample(Map<Integer, long[]> buckets, int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        int key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
        long[] v = buckets.computeIfAbsent(key, k -> new long[4]);
        v[0]++;
        v[1] += r;
        v[2] += g;
        v[3] += b;
    }

    /** Finds the text color: the pixel inside the text that differs most from the background. */
    private static Color sampleInk(PageModel pm, Rectangle2D box, Color bg) {
        if (!pm.imageFresh()) return Color.BLACK;
        BufferedImage img = pm.image;
        double s = pm.imageScale;
        int x0 = clamp((int) Math.floor(box.getX() * s), img.getWidth()), x1 = clamp((int) Math.ceil(box.getMaxX() * s), img.getWidth());
        int y0 = clamp((int) Math.floor(box.getY() * s), img.getHeight()), y1 = clamp((int) Math.ceil(box.getMaxY() * s), img.getHeight());
        long area = (long) (x1 - x0 + 1) * (y1 - y0 + 1);
        int step = (int) Math.max(1, Math.sqrt(area / 40000.0));
        int bestRgb = 0, bestDist = -1;
        for (int y = y0; y <= y1; y += step) {
            for (int x = x0; x <= x1; x += step) {
                int rgb = img.getRGB(x, y);
                int d = Math.abs(((rgb >> 16) & 0xFF) - bg.getRed()) + Math.abs(((rgb >> 8) & 0xFF) - bg.getGreen()) + Math.abs((rgb & 0xFF) - bg.getBlue());
                if (d > bestDist) {
                    bestDist = d;
                    bestRgb = rgb;
                }
            }
        }
        if (bestDist < 90) return Color.BLACK;
        Color c = new Color(bestRgb);
        int max = Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue())), min = Math.min(c.getRed(), Math.min(c.getGreen(), c.getBlue()));
        if (max < 80 && max - min < 25) return Color.BLACK; // dark gray from smoothing is really black
        return c;
    }

    private static int clamp(int v, int size) {
        return Math.max(0, Math.min(size - 1, v));
    }

    // =================================================================== pictures & signatures

    private void chooseImage() {
        commitEdit();
        File file = app.chooseFile(t("Choose a picture"), t("Pictures"), "png", "jpg", "jpeg", "gif", "bmp");
        if (file != null) insertPictureFile(file, currentPage(), null);
    }

    private void insertPictureFile(File file, PageModel pm, Point2D at) {
        try {
            ImageUtil.Loaded l = ImageUtil.load(file);
            insertPicture(new Element.Picture(l.image(), l.jpegBytes(), l.photo()), pm, at, 0.5);
        } catch (IOException | RuntimeException | OutOfMemoryError ex) {
            app.showError(t("Couldn't add the picture"), f("“{0}” couldn't be opened.\nTry a PNG or JPG picture.", file.getName()));
        }
    }

    private void insertPicture(Element.Picture pic, PageModel pm, Point2D at, double maxFraction) {
        double iw = pic.image.getWidth() * 0.75, ih = pic.image.getHeight() * 0.75;
        double s = Math.min(1, Math.min(pm.width() * maxFraction / iw, pm.height() * maxFraction / ih));
        placePicture(pic, pm, at, iw * s, ih * s, t("Drag the picture to move it. Drag a corner to resize it."));
    }

    private void placePicture(Element.Picture pic, PageModel pm, Point2D at, double w, double h, String message) {
        commitEdit();
        Point2D c = at != null ? at : visibleCenter(pm);
        pic.w = w;
        pic.h = h;
        pic.x = Math.max(0, Math.min(c.getX() - w / 2, pm.width() - w));
        pic.y = Math.max(0, Math.min(c.getY() - h / 2, pm.height() - h));
        checkpoint();
        pm.elements.add(pic);
        if (tool != Tool.SELECT) setTool(Tool.SELECT);
        select(pm, pic);
        thumbList.repaint();
        Ui.Toast.show(this, message, null, null);
    }

    private void addSignature() {
        commitEdit();
        BufferedImage sig = SignatureDialog.ask(SwingUtilities.getWindowAncestor(this));
        if (sig == null) return;
        Element.Picture pic = new Element.Picture(sig, null, false);
        double w = 170, h = w * sig.getHeight() / sig.getWidth();
        if (h > 70) {
            h = 70;
            w = h * sig.getWidth() / sig.getHeight();
        }
        placePicture(pic, currentPage(), null, w, h, t("Drag your signature to where it belongs."));
    }

    // =================================================================== editing commands

    private void deleteSelected() {
        if (selected == null || selPage == null || editor != null) return;
        PageModel pm = selPage;
        checkpoint();
        pm.elements.remove(selected);
        select(null, null);
        thumbList.repaint();
    }

    private void duplicateSelected() {
        if (selected == null || selPage == null || editor != null) return;
        checkpoint();
        Element c = selected.copy();
        c.moveBy(14, 14);
        selPage.elements.add(c);
        select(selPage, c);
        thumbList.repaint();
    }

    private void nudge(int dx, int dy) {
        if (selected == null || selPage == null) {
            JViewport vp = scroll.getViewport();
            Point pos = vp.getViewPosition();
            Dimension view = pagesPanel.getSize(), ext = vp.getExtentSize();
            int nx = Math.max(0, Math.min(pos.x + Integer.signum(dx) * 48, Math.max(0, view.width - ext.width)));
            int ny = Math.max(0, Math.min(pos.y + Integer.signum(dy) * 48, Math.max(0, view.height - ext.height)));
            vp.setViewPosition(new Point(nx, ny));
            return;
        }
        checkpoint();
        selected.moveBy(dx, dy);
        repaintPage(selPage);
        thumbList.repaint();
    }

    private void escape() {
        if (editor != null) {
            commitEdit();
            return;
        }
        if (drag != Drag.NONE) return;
        if (selected != null) {
            select(null, null);
            return;
        }
        if (tool != Tool.SELECT) setTool(Tool.SELECT);
    }

    private void showPageMenu(PageModel pm, Component c, Point p, Element element) {
        Ui.Menu m = new Ui.Menu();
        if (element != null) {
            m.item(Icons.get("copy", 16), t("Duplicate"), this::duplicateSelected).hint("Ctrl+D");
            m.item(Icons.get("trash", 16), t("Delete"), this::deleteSelected).danger().hint(t("Del"));
            m.separator();
        }
        m.item(Icons.get("rotate", 16), t("Rotate page"), () -> rotatePage(pm));
        m.item(Icons.get("addpage", 16), t("Add a blank page after this one"), () -> addPageAfter(pm));
        m.separator();
        Ui.MenuRow del = m.item(Icons.get("trash", 16), t("Delete this page"), () -> deletePage(pm)).danger();
        del.setEnabled(session.pages.size() > 1);
        m.show(c, p.x, p.y);
    }

    private void rotatePage(PageModel pm) {
        commitEdit();
        checkpoint();
        double oldHeight = pm.height();
        for (Element e : pm.elements) e.rotatePage(oldHeight);
        pm.rotation = (pm.rotation + 90) % 360;
        selPage = null;
        selected = null;
        refreshOptions();
        pagesPanel.revalidate();
        repaintPage(pm);
        syncThumbs();
    }

    private void addPageAfter(PageModel pm) {
        commitEdit();
        checkpoint();
        PageModel np = new PageModel(-1, (float) pm.width(), (float) pm.height(), 0);
        int i = session.pages.indexOf(pm) + 1;
        session.pages.add(i, np);
        currentPage = np;
        rebuildPages();
        SwingUtilities.invokeLater(() -> scrollToPage(i));
        Ui.Toast.show(this, t("Blank page added"), t("Undo"), this::undo);
    }

    private void deletePage(PageModel pm) {
        if (session.pages.size() <= 1) return;
        commitEdit();
        checkpoint();
        int i = session.pages.indexOf(pm);
        session.pages.remove(pm);
        currentPage = session.pages.get(Math.min(i, session.pages.size() - 1));
        selPage = null;
        selected = null;
        refreshOptions();
        rebuildPages();
        Ui.Toast.show(this, f("Page {0} deleted", i + 1), t("Undo"), this::undo);
    }

    // =================================================================== undo / redo

    private DocState snapshot() {
        List<PageState> list = new ArrayList<>();
        for (PageModel pm : session.pages) list.add(new PageState(pm, pm.rotation, copyAll(pm.elements)));
        return new DocState(list);
    }

    private static List<Element> copyAll(List<Element> src) {
        List<Element> out = new ArrayList<>(src.size());
        for (Element e : src) out.add(e.copy());
        return out;
    }

    private void checkpoint() {
        pushUndo(snapshot());
    }

    private void pushUndo(DocState s) {
        undoStack.push(s);
        while (undoStack.size() > 150) undoStack.removeLast();
        redoStack.clear();
        changed();
    }

    private void changed() {
        changes++;
        updateHistoryButtons();
        updateSaveState();
    }

    private void undo() {
        commitEdit();
        if (undoStack.isEmpty()) return;
        redoStack.push(snapshot());
        restore(undoStack.pop());
        changed();
    }

    private void redo() {
        commitEdit();
        if (redoStack.isEmpty()) return;
        undoStack.push(snapshot());
        restore(redoStack.pop());
        changed();
    }

    private void restore(DocState s) {
        boolean structural = s.pages().size() != session.pages.size();
        for (int i = 0; !structural && i < s.pages().size(); i++) {
            PageState ps = s.pages().get(i);
            if (ps.page() != session.pages.get(i) || ps.rotation() != ps.page().rotation) structural = true;
        }
        session.pages.clear();
        for (PageState ps : s.pages()) {
            ps.page().rotation = ps.rotation();
            ps.page().elements = copyAll(ps.elements());
            session.pages.add(ps.page());
        }
        selPage = null;
        selected = null;
        hoverRun = null;
        hoverPage = null;
        creating = null;
        drag = Drag.NONE;
        if (structural) rebuildPages();
        else repaintViews();
        thumbList.repaint();
        refreshOptions();
    }

    private void updateHistoryButtons() {
        if (undoButton == null) return;
        undoButton.setEnabled(!undoStack.isEmpty());
        redoButton.setEnabled(!redoStack.isEmpty());
    }

    // =================================================================== saving

    boolean dirty() {
        return changes != savedChanges;
    }

    void updateSaveState() {
        if (fileLabel == null) return;
        boolean dirty = dirty();
        FontMetrics fm = fileLabel.getFontMetrics(fileLabel.getFont());
        fileLabel.setText(Ui.ellipsize(session.displayName, fm, 190));
        File where = session.saveTarget != null ? session.saveTarget : session.sourceFile;
        fileLabel.setToolTipText(where != null ? where.getAbsolutePath() : null);
        if (saving) {
            saveStateLabel.setText(t("Saving…"));
            saveStateLabel.setForeground(Theme.MUTED);
        } else if (dirty) {
            saveStateLabel.setText(t("Unsaved changes"));
            saveStateLabel.setForeground(Theme.WARNING);
        } else if (everSaved) {
            saveStateLabel.setText(t("All changes saved"));
            saveStateLabel.setForeground(Theme.SUCCESS);
        } else {
            int n = session.pages.size();
            saveStateLabel.setText(n == 1 ? t("1 page") : f("{0} pages", n));
            saveStateLabel.setForeground(Theme.MUTED);
        }
        app.setTitle((dirty ? "• " : "") + session.displayName + " — NebulaPDF");
    }

    private String suggestedName() {
        if (session.saveTarget != null) return session.saveTarget.getName();
        String n = session.displayName;
        String base = n.toLowerCase(Locale.ROOT).endsWith(".pdf") ? n.substring(0, n.length() - 4) : n;
        return base.endsWith("-edited") ? base + ".pdf" : base + "-edited.pdf";
    }

    private File suggestedDir() {
        if (session.saveTarget != null) return session.saveTarget.getAbsoluteFile().getParentFile();
        if (session.sourceFile != null) return session.sourceFile.getAbsoluteFile().getParentFile();
        return null;
    }

    void save(boolean saveAs, Runnable after) {
        commitEdit();
        if (saving) return;
        File target = session.saveTarget;
        if (saveAs || target == null) {
            target = app.chooseSaveFile(suggestedName(), suggestedDir());
            if (target == null) return;
        }
        File out = target;
        List<PdfSession.PagePlan> plan = session.plan();
        int version = changes;
        saving = true;
        saveButton.setEnabled(false);
        updateSaveState();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                session.write(plan, out);
                return null;
            }

            @Override
            protected void done() {
                saving = false;
                saveButton.setEnabled(true);
                try {
                    get();
                    session.saveTarget = out;
                    session.displayName = out.getName();
                    savedChanges = version;
                    everSaved = true;
                    AppFrame.Recent.add(out);
                    updateSaveState();
                    Ui.Toast.show(EditorScreen.this, f("Saved to “{0}”", out.getName()), t("Show in folder"), () -> AppFrame.showInFolder(out));
                    if (after != null) after.run();
                } catch (InterruptedException | ExecutionException ex) {
                    updateSaveState();
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    String msg = String.valueOf(cause.getMessage());
                    String why = cause instanceof AccessDeniedException || msg.contains("being used") || msg.contains("denied")
                            ? t("The file may be open in another program, or the folder may be read-only.")
                            : t("Something went wrong while writing the file.");
                    app.showError(t("Couldn't save"), f("Your PDF couldn't be saved. {0}\nTry saving with a different name or in a different folder.\n\nDetails: {1}", why, msg));
                }
            }
        }.execute();
    }

    private void showSaveMenu(Component c) {
        Ui.Menu m = new Ui.Menu();
        m.item(Icons.get("save", 16), t("Save as a new file…"), () -> save(true, null)).hint("Ctrl+Shift+S");
        Ui.MenuRow folder = m.item(Icons.get("folder", 16), t("Show in folder"), () -> AppFrame.showInFolder(session.saveTarget));
        folder.setEnabled(session.saveTarget != null);
        m.show(c, c.getWidth() - m.getPreferredSize().width, c.getHeight() + 4);
    }

    /** Asks about unsaved changes, then runs {@code proceed} unless the user cancels. */
    void confirmDiscard(Runnable proceed) {
        commitEdit();
        if (!dirty()) {
            proceed.run();
            return;
        }
        int r = Ui.ask(app, t("Unsaved changes"), f("Do you want to save the changes you made to “{0}”?", session.displayName),
                Ui.Kind.WARNING, t("Save"), t("Don't save"), t("Cancel"));
        if (r == 0) save(false, proceed);
        else if (r == 1) proceed.run();
    }

    // =================================================================== helper components

    /** Holds the pages in a centered column. */
    static final class PagesPanel extends JPanel implements Scrollable {
        static final int GAP = 20, PAD = 28;

        PagesPanel() {
            super(null);
            setLayout(new StackLayout());
            setBackground(Theme.CANVAS);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle clip = g.getClipBounds();
            for (Component c : getComponents()) {
                Rectangle r = c.getBounds();
                if (clip != null && !clip.intersects(r.x - 10, r.y - 10, r.width + 20, r.height + 20)) continue;
                if (Theme.dark()) {
                    g.setColor(new Color(255, 255, 255, 22));
                    g.drawRect(r.x - 1, r.y - 1, r.width + 1, r.height + 1);
                } else {
                    for (int i = 6; i >= 1; i--) {
                        g.setColor(new Color(16, 24, 40, 7));
                        g.fill(new RoundRectangle2D.Double(r.x - i, r.y - i + 2, r.width + 2 * i, r.height + 2 * i, i * 2, i * 2));
                    }
                }
            }
            g.dispose();
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(24, (orientation == SwingConstants.VERTICAL ? visible.height : visible.width) - 48);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return getParent() instanceof JViewport vp && vp.getWidth() > getPreferredSize().width;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport vp && vp.getHeight() > getPreferredSize().height;
        }
    }

    /** Stacks the pages top to bottom, each centered horizontally. */
    private static final class StackLayout implements LayoutManager {
        @Override
        public void addLayoutComponent(String name, Component comp) {
        }

        @Override
        public void removeLayoutComponent(Component comp) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            int w = 0, h = PagesPanel.PAD * 2;
            Component[] cs = parent.getComponents();
            for (Component c : cs) {
                Dimension d = c.getPreferredSize();
                w = Math.max(w, d.width);
                h += d.height;
            }
            h += Math.max(0, cs.length - 1) * PagesPanel.GAP;
            return new Dimension(w + PagesPanel.PAD * 2, h);
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override
        public void layoutContainer(Container parent) {
            int y = PagesPanel.PAD;
            for (Component c : parent.getComponents()) {
                Dimension d = c.getPreferredSize();
                int x = Math.max(PagesPanel.PAD, (parent.getWidth() - d.width) / 2);
                c.setBounds(x, y, d.width, d.height);
                y += d.height + PagesPanel.GAP;
            }
        }
    }

    /** Draws one page thumbnail in the sidebar. */
    private final class ThumbRenderer extends JComponent implements ListCellRenderer<PageModel> {
        private static final int TW = 112, MAX_H = 190;
        private PageModel pm;
        private int index;
        private boolean sel;

        @Override
        public Component getListCellRendererComponent(JList<? extends PageModel> list, PageModel value, int index, boolean isSelected,
                                                      boolean cellHasFocus) {
            this.pm = value;
            this.index = index;
            this.sel = isSelected;
            return this;
        }

        private Dimension thumbSize() {
            double ar = pm.height() / pm.width();
            int tw = TW, th = (int) Math.round(TW * ar);
            if (th > MAX_H) {
                th = MAX_H;
                tw = (int) Math.round(MAX_H / ar);
            }
            return new Dimension(tw, th);
        }

        @Override
        public Dimension getPreferredSize() {
            if (pm == null) return new Dimension(TW + 40, 180);
            return new Dimension(TW + 40, thumbSize().height + 40);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            Dimension ts = thumbSize();
            int tw = ts.width, th = ts.height;
            int x = (getWidth() - tw) / 2, y = 10;
            if (sel) {
                g.setColor(Theme.ACCENT_TEXT);
                g.setStroke(new BasicStroke(2.5f));
                g.draw(new RoundRectangle2D.Double(x - 4.5, y - 4.5, tw + 9, th + 9, 8, 8));
            }
            g.setColor(Color.WHITE);
            g.fillRect(x, y, tw, th);
            BufferedImage im = pm.thumb;
            if (im != null && pm.thumbRotation == pm.rotation) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(im, x, y, tw, th, null);
            } else {
                double device = Math.max(1, g.getTransform().getScaleX());
                session.requestThumb(pm, session.clampScale(pm, tw * device / pm.width()), thumbList::repaint);
            }
            if (!pm.elements.isEmpty()) {
                Graphics2D eg = (Graphics2D) g.create();
                eg.clipRect(x, y, tw, th);
                eg.translate(x, y);
                eg.scale(tw / pm.width(), th / pm.height());
                Theme.content(eg);
                for (Element e : pm.elements) e.paint(eg);
                eg.dispose();
            }
            g.setColor(Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
            g.setStroke(new BasicStroke(1f));
            g.drawRect(x, y, tw, th);
            g.setFont(Theme.font(sel ? Font.BOLD : Font.PLAIN, 12f));
            g.setColor(sel ? Theme.ACCENT_TEXT : Theme.MUTED);
            String s = String.valueOf(index + 1);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(s, (getWidth() - fm.stringWidth(s)) / 2, y + th + 8 + fm.getAscent());
            g.dispose();
        }
    }
}
