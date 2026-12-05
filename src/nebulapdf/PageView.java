package nebulapdf;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;

/** Shows one page: the PDF drawing underneath and the user's additions on top. */
final class PageView extends JComponent {
    final PageModel page;
    private final EditorScreen editor;

    PageView(PageModel page, EditorScreen editor) {
        this.page = page;
        this.editor = editor;
        setLayout(null);
        setOpaque(true);
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                editor.pagePressed(PageView.this, toPage(e), e);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                editor.pageDragged(PageView.this, toPage(e), e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                editor.pageReleased(PageView.this, toPage(e), e);
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                editor.pageMoved(PageView.this, toPage(e));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                editor.pageExited(PageView.this);
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
    }

    Point2D.Double toPage(MouseEvent e) {
        double z = editor.zoom();
        return new Point2D.Double(e.getX() / z, e.getY() / z);
    }

    @Override
    public Dimension getPreferredSize() {
        double z = editor.zoom();
        return new Dimension((int) Math.round(page.width() * z), (int) Math.round(page.height() * z));
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        int w = getWidth(), h = getHeight();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);

        double device = Math.max(1, g.getTransform().getScaleX());
        double want = editor.session().clampScale(page, editor.zoom() * device);
        BufferedImage img = page.image;
        boolean fresh = page.imageFresh();
        if (fresh) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, 0, 0, w, h, null);
            editor.session().touchImage(page);
        } else {
            Theme.smooth(g);
            g.setColor(Theme.FAINT);
            g.setFont(Theme.font(Font.PLAIN, 14f));
            FontMetrics fm = g.getFontMetrics();
            String s = I18n.t("Loading page…");
            g.drawString(s, (w - fm.stringWidth(s)) / 2, Math.min(h / 2, 120));
        }
        if (!fresh || Math.abs(page.imageScale - want) > 0.01) editor.requestRender(this, want);

        Graphics2D eg = (Graphics2D) g.create();
        eg.scale(editor.zoom(), editor.zoom());
        Theme.content(eg);
        editor.paintPageContent(this, eg);
        eg.dispose();

        editor.paintPageOverlay(this, g);
        g.dispose();
    }
}
