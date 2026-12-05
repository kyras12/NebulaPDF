package nebulapdf;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.AbstractBorder;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.text.JTextComponent;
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
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

import static nebulapdf.I18n.t;

/** Small custom-painted widgets used across the app. They all follow the current theme. */
final class Ui {
    private Ui() {}

    static JLabel label(String text, int style, float size, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(style, size));
        l.setForeground(color);
        return l;
    }

    static String ellipsize(String s, FontMetrics fm, int max) {
        if (fm.stringWidth(s) <= max) return s;
        String dots = "…";
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (fm.stringWidth(s.substring(0, mid) + dots) <= max) lo = mid;
            else hi = mid - 1;
        }
        return s.substring(0, lo) + dots;
    }

    /** A thin vertical divider for toolbars. */
    static JComponent divider() {
        JComponent c = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Theme.BORDER);
                int x = getWidth() / 2;
                g.fillRect(x, 4, 1, getHeight() - 8);
            }
        };
        c.setPreferredSize(new Dimension(13, 28));
        return c;
    }

    static JPanel row(int align, int hgap) {
        JPanel p = new JPanel(new FlowLayout(align, hgap, 0));
        p.setOpaque(false);
        return p;
    }

    static JPanel column() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    static <T extends JComponent> T left(T c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    static AbstractAction action(Runnable r) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        };
    }

    // =================================================================== buttons

    /** Flat button with optional icon. Styles: filled primary, outlined, see-through and toolbar. */
    static final class FlatButton extends JButton {
        enum Style { PRIMARY, SECONDARY, GHOST, TOOL, DANGER, LINK }

        private final Style style;
        private Icon icon;
        private boolean active, vertical;
        private int height = 36, padX = 14;
        private Color linkColor;

        FlatButton(String text, Icon icon, Style style) {
            super(text == null ? "" : text);
            this.icon = icon;
            this.style = style;
            setUI(new BasicButtonUI());
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setFocusable(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            setFont(Theme.font(style == Style.PRIMARY ? Font.BOLD : Font.PLAIN, 13.5f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        FlatButton vertical() {
            vertical = true;
            setFont(Theme.font(Font.PLAIN, 12f));
            return this;
        }

        FlatButton size(int height, int padX) {
            this.height = height;
            this.padX = padX;
            return this;
        }

        FlatButton linkColor(Color c) {
            linkColor = c;
            return this;
        }

        FlatButton tip(String t) {
            setToolTipText(t);
            return this;
        }

        void setButtonIcon(Icon i) {
            icon = i;
            revalidate();
            repaint();
        }

        void setActive(boolean a) {
            if (active != a) {
                active = a;
                repaint();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            String t = getText();
            int tw = t == null || t.isEmpty() ? 0 : fm.stringWidth(t);
            int iw = icon == null ? 0 : icon.getIconWidth();
            int ih = icon == null ? 0 : icon.getIconHeight();
            if (vertical) {
                return new Dimension(Math.max(62, Math.max(iw, tw) + 18), ih + 6 + fm.getHeight() + 12);
            }
            if (tw == 0) return new Dimension(Math.max(height, iw + 16), height);
            int gap = iw > 0 ? 7 : 0;
            return new Dimension(iw + gap + tw + padX * 2, height);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            boolean en = isEnabled();
            boolean hover = en && getModel().isRollover();
            boolean press = en && getModel().isArmed() && getModel().isPressed();
            Color bg = null, border = null, fg;
            switch (style) {
                case PRIMARY -> {
                    bg = !en ? Theme.mix(Theme.ACCENT, Theme.SURFACE, 0.6) : press ? Theme.ACCENT_PRESSED : hover ? Theme.ACCENT_HOVER : Theme.ACCENT;
                    fg = en ? Theme.ON_ACCENT : Theme.alpha(Theme.ON_ACCENT, 170);
                }
                case SECONDARY -> {
                    bg = press ? Theme.PRESSED : hover ? Theme.HOVER : Theme.dark() ? Theme.ELEVATED : Theme.SURFACE;
                    border = Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER;
                    fg = en ? Theme.TEXT : Theme.FAINT;
                }
                case DANGER -> {
                    bg = press || hover ? Theme.DANGER_SOFT : null;
                    fg = en ? Theme.DANGER : Theme.FAINT;
                }
                case LINK -> {
                    Color c = linkColor != null ? linkColor : Theme.ACCENT_TEXT;
                    fg = !en ? Theme.FAINT : hover ? (Theme.dark() ? c.brighter() : c.darker()) : c;
                }
                default -> {
                    bg = active ? Theme.ACCENT_SOFT : press ? Theme.PRESSED : hover ? Theme.HOVER : null;
                    fg = !en ? Theme.FAINT : active ? Theme.ACCENT_TEXT : Theme.TEXT;
                }
            }
            int w = getWidth(), h = getHeight();
            if (bg != null) {
                g.setColor(bg);
                g.fill(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 12, 12));
            }
            if (border != null) {
                g.setColor(border);
                g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 12, 12));
            }
            g.setColor(fg);
            g.setFont(getFont());
            FontMetrics fm = g.getFontMetrics();
            String t = getText();
            int tw = t == null || t.isEmpty() ? 0 : fm.stringWidth(t);
            int iw = icon == null ? 0 : icon.getIconWidth();
            int ih = icon == null ? 0 : icon.getIconHeight();
            if (vertical) {
                int top = (h - (ih + 4 + fm.getAscent() + fm.getDescent())) / 2;
                if (icon != null) icon.paintIcon(this, g, (w - iw) / 2, top);
                if (tw > 0) g.drawString(t, (w - tw) / 2, top + ih + 4 + fm.getAscent());
            } else {
                int gap = iw > 0 && tw > 0 ? 7 : 0;
                int x = (w - (iw + gap + tw)) / 2;
                if (icon != null) {
                    icon.paintIcon(this, g, x, (h - ih) / 2);
                    x += iw + gap;
                }
                if (tw > 0) g.drawString(t, x, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g.dispose();
        }
    }

    /** Base for small clickable painted components: tracks hover and calls an action on click. */
    abstract static class Clickable extends JComponent {
        protected boolean hover;
        private final Runnable action;

        Clickable(Runnable action) {
            this.action = action;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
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

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (contains(e.getPoint()) && SwingUtilities.isLeftMouseButton(e) && isEnabled()) clicked(e);
                }
            });
        }

        protected void clicked(MouseEvent e) {
            if (action != null) action.run();
        }
    }

    /** A round color choice. A null color shows a rainbow "pick any color" swatch. */
    static final class Swatch extends Clickable {
        private final Color color;
        private final boolean selected;

        Swatch(Color color, boolean selected, Runnable action) {
            super(action);
            this.color = color;
            this.selected = selected;
            setPreferredSize(new Dimension(26, 28));
            setToolTipText(color == null ? t("More colors…") : null);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            double cx = getWidth() / 2.0, cy = getHeight() / 2.0;
            if (selected || hover) {
                g.setColor(selected ? Theme.ACCENT_TEXT : Theme.BORDER_STRONG);
                g.setStroke(new BasicStroke(2f));
                g.draw(new Ellipse2D.Double(cx - 11, cy - 11, 22, 22));
            }
            Ellipse2D dot = new Ellipse2D.Double(cx - 7.5, cy - 7.5, 15, 15);
            if (color == null) {
                for (int i = 0; i < 6; i++) {
                    g.setColor(Color.getHSBColor(i / 6f, 0.7f, 0.95f));
                    g.fill(new Arc2D.Double(dot.getBounds2D(), i * 60, 60, Arc2D.PIE));
                }
            } else {
                g.setColor(color);
                g.fill(dot);
                int sum = color.getRed() + color.getGreen() + color.getBlue();
                if ((!Theme.dark() && sum > 690) || (Theme.dark() && sum < 90)) {
                    g.setColor(Theme.dark() ? Theme.FAINT : new Color(0xC9CDD6));
                    g.setStroke(new BasicStroke(1f));
                    g.draw(dot);
                }
            }
            g.dispose();
        }
    }

    /** Shows a line thickness choice. */
    static final class WidthChip extends Clickable {
        private final float lineWidth;
        private final boolean selected;

        WidthChip(float lineWidth, String tip, boolean selected, Runnable action) {
            super(action);
            this.lineWidth = lineWidth;
            this.selected = selected;
            setPreferredSize(new Dimension(36, 30));
            setToolTipText(tip);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            if (selected || hover) {
                g.setColor(selected ? Theme.ACCENT_SOFT : Theme.HOVER);
                g.fill(new RoundRectangle2D.Double(0, 0, w, h, 10, 10));
            }
            g.setColor(selected ? Theme.ACCENT_TEXT : Theme.TEXT);
            g.setStroke(new BasicStroke(Math.min(lineWidth * 1.2f, 8f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(10, h / 2.0, w - 10, h / 2.0));
            g.dispose();
        }
    }

    /** An on/off switch. */
    static final class Toggle extends Clickable {
        private boolean on;
        private final Consumer<Boolean> onChange;

        Toggle(boolean on, Consumer<Boolean> onChange) {
            super(null);
            this.on = on;
            this.onChange = onChange;
            setPreferredSize(new Dimension(42, 24));
            setMaximumSize(getPreferredSize());
        }

        @Override
        protected void clicked(MouseEvent e) {
            on = !on;
            repaint();
            onChange.accept(on);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = 40, h = 22, y = (getHeight() - h) / 2;
            g.setColor(on ? (hover ? Theme.ACCENT_HOVER : Theme.ACCENT) : (hover ? Theme.FAINT : Theme.BORDER_STRONG));
            g.fill(new RoundRectangle2D.Double(1, y, w, h, h, h));
            g.setColor(Color.WHITE);
            double kx = on ? 1 + w - h + 3 : 4;
            g.fill(new Ellipse2D.Double(kx, y + 3, h - 6, h - 6));
            g.dispose();
        }
    }

    /** A dropdown: shows the current value and opens a menu of choices. */
    static final class Choice<T> extends Clickable {
        private final List<T> items;
        private final T value;
        private final Function<T, String> label;
        private final Function<T, Font> itemFont;
        private final Consumer<T> onPick;
        private final int width;

        Choice(List<T> items, T value, Function<T, String> label, Function<T, Font> itemFont, int width, Consumer<T> onPick) {
            super(null);
            this.items = items;
            this.value = value;
            this.label = label;
            this.itemFont = itemFont;
            this.width = width;
            this.onPick = onPick;
            setFont(Theme.font(Font.PLAIN, 13.5f));
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(width, 32);
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void clicked(MouseEvent e) {
            Menu m = new Menu();
            for (T item : items) {
                MenuRow r = m.item(null, label.apply(item), () -> onPick.accept(item));
                r.checked = Objects.equals(item, value);
                if (itemFont != null) r.setFont(itemFont.apply(item));
            }
            m.showBelow(this);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            g.setColor(Theme.INPUT);
            g.fill(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 10, 10));
            g.setColor(hover ? Theme.FAINT : Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 10, 10));
            g.setFont(getFont());
            g.setColor(Theme.TEXT);
            FontMetrics fm = g.getFontMetrics();
            String s = ellipsize(value == null ? "" : label.apply(value), fm, w - 38);
            g.drawString(s, 11, (h - fm.getHeight()) / 2 + fm.getAscent());
            g.setColor(Theme.MUTED);
            Icons.get("chevron", 16).paintIcon(this, g, w - 24, (h - 16) / 2);
            g.dispose();
        }
    }

    /** A selectable picture card, used for the appearance choice in Settings. */
    static final class OptionCard extends Clickable {
        private final String title;
        private final Icon preview;
        private final boolean selected;

        OptionCard(String title, Icon preview, boolean selected, Runnable action) {
            super(action);
            this.title = title;
            this.preview = preview;
            this.selected = selected;
            setPreferredSize(new Dimension(156, 124));
            setMaximumSize(getPreferredSize());
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            g.setColor(selected ? Theme.ACCENT_SOFT : hover ? Theme.HOVER : Theme.dark() ? Theme.ELEVATED : Theme.SUBTLE);
            g.fill(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 14, 14));
            g.setColor(selected ? Theme.ACCENT_TEXT : hover ? Theme.FAINT : Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
            g.setStroke(new BasicStroke(selected ? 2f : 1f));
            g.draw(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 14, 14));
            preview.paintIcon(this, g, (w - preview.getIconWidth()) / 2, 10);
            g.setFont(Theme.font(selected ? Font.BOLD : Font.PLAIN, 13f));
            g.setColor(selected ? Theme.TEXT : Theme.MUTED);
            FontMetrics fm = g.getFontMetrics();
            String s = ellipsize(title, fm, w - 16);
            g.drawString(s, (w - fm.stringWidth(s)) / 2, h - 13);
            g.dispose();
        }
    }

    // =================================================================== avatar

    static String initials(String name) {
        if (name == null) return "";
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) sb.appendCodePoint(p.codePointAt(0));
            if (sb.length() >= 2 || sb.codePointCount(0, sb.length()) >= 2) break;
        }
        return sb.toString().toUpperCase(Locale.ROOT);
    }

    /** A colored circle with the user's initials (or a person outline if there is no name). */
    static Icon avatar(String name, Color color, int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = Theme.smooth(g0.create());
                g.setColor(color);
                g.fill(new Ellipse2D.Double(x, y, size, size));
                String in = initials(name);
                g.setColor(Color.WHITE);
                if (in.isEmpty()) {
                    int s = (int) Math.round(size * 0.62);
                    Icons.get("user", s, Color.WHITE).paintIcon(c, g, x + (size - s) / 2, y + (size - s) / 2);
                } else {
                    g.setFont(Theme.font(Font.BOLD, size * 0.38f));
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString(in, x + (size - fm.stringWidth(in)) / 2f, y + (size - fm.getHeight()) / 2f + fm.getAscent());
                }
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

    // =================================================================== menus

    /** A popup menu painted in the app's colors. */
    static final class Menu extends JPopupMenu {
        Menu() {
            setBorder(new CompoundBorder(new LineBorder(Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER), new EmptyBorder(5, 5, 5, 5)));
            setBackground(Theme.ELEVATED);
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Theme.ELEVATED);
            g.fillRect(0, 0, getWidth(), getHeight());
        }

        MenuRow item(Icon icon, String text, Runnable action) {
            MenuRow r = new MenuRow(text, icon);
            r.addActionListener(e -> SwingUtilities.invokeLater(action));
            add(r);
            return r;
        }

        void separator() {
            JComponent sep = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    g.setColor(Theme.BORDER);
                    g.fillRect(6, getHeight() / 2, getWidth() - 12, 1);
                }
            };
            sep.setPreferredSize(new Dimension(10, 11));
            add(sep);
        }

        void showBelow(Component c) {
            show(c, 0, c.getHeight() + 4);
        }

        void showAbove(Component c) {
            show(c, 0, -getPreferredSize().height - 4);
        }
    }

    /** One line in a {@link Menu}. */
    static final class MenuRow extends JMenuItem {
        private final Icon rowIcon;
        String hint;
        boolean checked;
        Color textColor;

        MenuRow(String text, Icon icon) {
            super(text);
            this.rowIcon = icon;
            setUI(new BasicMenuItemUI());
            setOpaque(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            setFont(Theme.font(Font.PLAIN, 13.5f));
        }

        MenuRow danger() {
            textColor = Theme.DANGER;
            return this;
        }

        MenuRow hint(String h) {
            hint = h;
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            int w = 14 + (rowIcon != null ? 28 : 0) + fm.stringWidth(getText()) + 18;
            if (hint != null) w += getFontMetrics(Theme.font(Font.PLAIN, 12.5f)).stringWidth(hint) + 24;
            if (checked) w += 26;
            return new Dimension(Math.max(190, w), Math.max(34, fm.getHeight() + 14));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            boolean en = isEnabled();
            if (en && getModel().isArmed()) {
                g.setColor(Theme.HOVER);
                g.fill(new RoundRectangle2D.Double(0, 0, w, h, 9, 9));
            }
            Color fg = !en ? Theme.FAINT : textColor != null ? textColor : Theme.TEXT;
            int x = 12;
            if (rowIcon != null) {
                g.setColor(!en ? Theme.FAINT : textColor != null ? textColor : Theme.MUTED);
                rowIcon.paintIcon(this, g, x, (h - rowIcon.getIconHeight()) / 2);
                x += 28;
            }
            g.setColor(fg);
            g.setFont(getFont());
            FontMetrics fm = g.getFontMetrics();
            g.drawString(getText(), x, (h - fm.getHeight()) / 2 + fm.getAscent());
            int right = w - 12;
            if (checked) {
                g.setColor(Theme.ACCENT_TEXT);
                Icons.get("check", 16).paintIcon(this, g, right - 16, (h - 16) / 2);
                right -= 26;
            }
            if (hint != null) {
                g.setFont(Theme.font(Font.PLAIN, 12.5f));
                g.setColor(Theme.FAINT);
                FontMetrics hm = g.getFontMetrics();
                g.drawString(hint, right - hm.stringWidth(hint), (h - hm.getHeight()) / 2 + hm.getAscent());
            }
            g.dispose();
        }
    }

    // =================================================================== scrolling

    /** Applies thin, rounded scrollbars and the given background to a scroll pane. */
    static JScrollPane styleScroll(JScrollPane sp, Color bg) {
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setViewportBorder(null);
        sp.setBackground(bg);
        sp.setOpaque(true);
        sp.getViewport().setBackground(bg);
        for (JScrollBar sb : new JScrollBar[]{sp.getVerticalScrollBar(), sp.getHorizontalScrollBar()}) {
            sb.setUI(new ThinScrollBarUI());
            sb.setOpaque(false);
            sb.setUnitIncrement(24);
            sb.setPreferredSize(new Dimension(11, 11));
        }
        JPanel corner = new JPanel();
        corner.setBackground(bg);
        sp.setCorner(ScrollPaneConstants.LOWER_RIGHT_CORNER, corner);
        return sp;
    }

    static JScrollPane scroll(Component view, Color bg) {
        return styleScroll(new JScrollPane(view), bg);
    }

    static final class ThinScrollBarUI extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            // colors come from the theme when painting
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return noButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return noButton();
        }

        private static JButton noButton() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            b.setMinimumSize(new Dimension(0, 0));
            b.setMaximumSize(new Dimension(0, 0));
            return b;
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            // see-through track
        }

        @Override
        protected void paintThumb(Graphics g0, JComponent c, Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g = Theme.smooth(g0.create());
            g.setColor(isThumbRollover() || isDragging ? Theme.SCROLL_THUMB_HOVER : Theme.SCROLL_THUMB);
            boolean vertical = scrollbar.getOrientation() == JScrollBar.VERTICAL;
            double x = r.x + (vertical ? 3 : 1), y = r.y + (vertical ? 1 : 3);
            double w = r.width - (vertical ? 6 : 2), h = r.height - (vertical ? 2 : 6);
            double arc = Math.min(w, h);
            g.fill(new RoundRectangle2D.Double(x, y, w, h, arc, arc));
            g.dispose();
        }
    }

    // =================================================================== text fields

    /** Gives a text field the app's look: rounded, themed, with an accent outline when focused. */
    static <T extends JTextComponent> T styleField(T c) {
        c.setOpaque(false);
        c.setFont(Theme.font(Font.PLAIN, 14f));
        c.setForeground(Theme.TEXT);
        c.setCaretColor(Theme.TEXT);
        c.setSelectionColor(Theme.SELECTION);
        c.setSelectedTextColor(Theme.TEXT);
        c.setBorder(new FieldBorder());
        c.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                c.repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                c.repaint();
            }
        });
        return c;
    }

    private static void paintFieldBackground(JComponent c, Graphics g0) {
        Graphics2D g = Theme.smooth(g0.create());
        g.setColor(Theme.INPUT);
        g.fill(new RoundRectangle2D.Double(0.5, 0.5, c.getWidth() - 1, c.getHeight() - 1, 10, 10));
        g.dispose();
    }

    static final class Field extends JTextField {
        Field(String text) {
            super(text);
            styleField(this);
        }

        @Override
        protected void paintComponent(Graphics g) {
            paintFieldBackground(this, g);
            super.paintComponent(g);
        }
    }

    static final class SecretField extends JPasswordField {
        SecretField() {
            styleField(this);
        }

        @Override
        protected void paintComponent(Graphics g) {
            paintFieldBackground(this, g);
            super.paintComponent(g);
        }
    }

    private static final class FieldBorder extends AbstractBorder {
        @Override
        public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = Theme.smooth(g0.create());
            boolean focus = c.isFocusOwner();
            g.setColor(focus ? Theme.ACCENT_TEXT : Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
            g.setStroke(new BasicStroke(focus ? 1.6f : 1f));
            g.draw(new RoundRectangle2D.Double(x + 0.8, y + 0.8, w - 1.6, h - 1.6, 10, 10));
            g.dispose();
        }

        @Override
        public Insets getBorderInsets(Component c) {
            return new Insets(8, 11, 8, 11);
        }
    }

    // =================================================================== dialogs

    /** A dialog window in the app's colors, with a title bar to match. */
    static class BaseDialog extends JDialog {
        protected final JPanel root = new JPanel(new BorderLayout(0, 18));

        BaseDialog(Window owner, String title) {
            super(owner, title, ModalityType.APPLICATION_MODAL);
            root.setBackground(Theme.SURFACE);
            root.setBorder(new EmptyBorder(22, 24, 20, 24));
            setContentPane(root);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);
            root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "nebula:close");
            root.getActionMap().put("nebula:close", Ui.action(this::cancel));
        }

        protected void cancel() {
            dispose();
        }

        @Override
        public void addNotify() {
            super.addNotify();
            NativeBridge.styleWindow(this);
        }

        void onEnter(Runnable r) {
            root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ENTER"), "nebula:enter");
            root.getActionMap().put("nebula:enter", Ui.action(r));
        }

        void showCentered() {
            pack();
            setResizable(false);
            setLocationRelativeTo(getOwner());
            setVisible(true);
        }
    }

    static Window windowOf(Component c) {
        if (c == null) return null;
        return c instanceof Window w ? w : SwingUtilities.getWindowAncestor(c);
    }

    enum Kind { INFO, WARNING, ERROR, QUESTION }

    /** A round badge with a symbol, shown next to a dialog's message. */
    static Icon kindIcon(Kind kind, int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = Theme.smooth(g0.create());
                Color base = switch (kind) {
                    case ERROR -> Theme.DANGER;
                    case WARNING -> Theme.WARNING;
                    default -> Theme.ACCENT_TEXT;
                };
                g.setColor(Theme.alpha(base, Theme.dark() ? 46 : 30));
                g.fill(new Ellipse2D.Double(x, y, size, size));
                g.setColor(base);
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                double cx = x + size / 2.0, cy = y + size / 2.0, u = size / 40.0;
                switch (kind) {
                    case ERROR -> {
                        g.draw(new Line2D.Double(cx - 6 * u, cy - 6 * u, cx + 6 * u, cy + 6 * u));
                        g.draw(new Line2D.Double(cx + 6 * u, cy - 6 * u, cx - 6 * u, cy + 6 * u));
                    }
                    case WARNING -> {
                        g.draw(new Line2D.Double(cx, cy - 8 * u, cx, cy + 2 * u));
                        g.draw(new Line2D.Double(cx, cy + 8 * u, cx, cy + 8.05 * u));
                    }
                    case INFO -> {
                        g.draw(new Line2D.Double(cx, cy - 1 * u, cx, cy + 8 * u));
                        g.draw(new Line2D.Double(cx, cy - 8 * u, cx, cy - 7.95 * u));
                    }
                    case QUESTION -> {
                        Icons.get("help", (int) (size * 0.6)).paintIcon(c, g, (int) (cx - size * 0.3), (int) (cy - size * 0.3));
                    }
                }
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

    /** Wrapped, read-only message text. */
    static JTextArea messageText(String message, int width) {
        JTextArea a = new JTextArea(message);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setFont(Theme.font(Font.PLAIN, 14f));
        a.setForeground(Theme.MUTED);
        a.setBorder(null);
        a.setSize(new Dimension(width, Short.MAX_VALUE));
        a.setPreferredSize(new Dimension(width, a.getPreferredSize().height));
        return a;
    }

    /**
     * Asks a question with buttons. The first button is the main one; returns 0 for it, 1, 2, ... for
     * the others in order, or -1 if the window was closed.
     */
    static int ask(Component parent, String title, String message, Kind kind, String primary, String... others) {
        int[] result = {-1};
        BaseDialog d = new BaseDialog(windowOf(parent), title);
        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setOpaque(false);
        JPanel iconWrap = new JPanel(new BorderLayout());
        iconWrap.setOpaque(false);
        iconWrap.add(new JLabel(kindIcon(kind, 40)), BorderLayout.NORTH);
        body.add(iconWrap, BorderLayout.WEST);
        JPanel texts = column();
        texts.add(left(label(title, Font.BOLD, 16.5f, Theme.TEXT)));
        texts.add(Box.createVerticalStrut(6));
        texts.add(left(messageText(message, 380)));
        body.add(texts, BorderLayout.CENTER);
        d.root.add(body, BorderLayout.CENTER);

        JPanel buttons = row(FlowLayout.RIGHT, 8);
        for (int i = others.length - 1; i >= 0; i--) {
            int idx = i + 1;
            FlatButton b = new FlatButton(others[i], null, FlatButton.Style.SECONDARY).size(38, 16);
            b.addActionListener(e -> {
                result[0] = idx;
                d.dispose();
            });
            buttons.add(b);
        }
        FlatButton main = new FlatButton(primary, null, FlatButton.Style.PRIMARY).size(38, 18);
        main.addActionListener(e -> {
            result[0] = 0;
            d.dispose();
        });
        buttons.add(main);
        d.root.add(buttons, BorderLayout.SOUTH);
        d.onEnter(main::doClick);
        d.showCentered();
        return result[0];
    }

    static void message(Component parent, String title, String message, Kind kind) {
        ask(parent, title, message, kind, t("OK"));
    }

    /** Asks for a password. Returns null if cancelled. */
    static String password(Component parent, String title, String message) {
        String[] result = {null};
        BaseDialog d = new BaseDialog(windowOf(parent), title);
        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setOpaque(false);
        JPanel iconWrap = new JPanel(new BorderLayout());
        iconWrap.setOpaque(false);
        iconWrap.add(new JLabel(kindIcon(Kind.INFO, 40)), BorderLayout.NORTH);
        body.add(iconWrap, BorderLayout.WEST);
        JPanel texts = column();
        texts.add(left(label(title, Font.BOLD, 16.5f, Theme.TEXT)));
        texts.add(Box.createVerticalStrut(6));
        texts.add(left(messageText(message, 360)));
        texts.add(Box.createVerticalStrut(12));
        SecretField field = new SecretField();
        field.setMaximumSize(new Dimension(360, 40));
        texts.add(left(field));
        body.add(texts, BorderLayout.CENTER);
        d.root.add(body, BorderLayout.CENTER);
        JPanel buttons = row(FlowLayout.RIGHT, 8);
        FlatButton cancel = new FlatButton(t("Cancel"), null, FlatButton.Style.SECONDARY).size(38, 16);
        cancel.addActionListener(e -> d.dispose());
        FlatButton ok = new FlatButton(t("Open"), null, FlatButton.Style.PRIMARY).size(38, 18);
        ok.addActionListener(e -> {
            result[0] = new String(field.getPassword());
            d.dispose();
        });
        buttons.add(cancel);
        buttons.add(ok);
        d.root.add(buttons, BorderLayout.SOUTH);
        d.onEnter(ok::doClick);
        d.addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowGainedFocus(java.awt.event.WindowEvent e) {
                field.requestFocusInWindow();
            }
        });
        d.showCentered();
        return result[0];
    }

    private static final int[][] PALETTE = {
            {0x000000, 0x1F2937, 0x4B5563, 0x6B7280, 0x9CA3AF, 0xD1D5DB, 0xE5E7EB, 0xFFFFFF},
            {0xFCA5A5, 0xFDBA74, 0xFDE047, 0x86EFAC, 0x5EEAD4, 0x93C5FD, 0xC4B5FD, 0xF9A8D4},
            {0xEF4444, 0xF97316, 0xEAB308, 0x22C55E, 0x14B8A6, 0x3B82F6, 0x8B5CF6, 0xEC4899},
            {0xDC2626, 0xEA580C, 0xCA8A04, 0x16A34A, 0x0D9488, 0x2563EB, 0x7C3AED, 0xDB2777},
            {0x991B1B, 0x9A3412, 0x854D0E, 0x166534, 0x115E59, 0x1E40AF, 0x5B21B6, 0x9D174D},
            {0x450A0A, 0x431407, 0x422006, 0x052E16, 0x042F2E, 0x172554, 0x2E1065, 0x500724}};

    /** A color picker: a grid of colors plus a box for a hex code. Returns null if cancelled. */
    static Color chooseColor(Component parent, Color current) {
        Color[] chosen = {current};
        boolean[] ok = {false};
        BaseDialog d = new BaseDialog(windowOf(parent), t("Choose a color"));
        JPanel top = column();
        top.add(left(label(t("Choose a color"), Font.BOLD, 16.5f, Theme.TEXT)));
        top.add(Box.createVerticalStrut(14));
        JPanel grid = new JPanel(new GridLayout(PALETTE.length, PALETTE[0].length, 6, 6));
        grid.setOpaque(false);
        JComponent preview = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.smooth(g0.create());
                g.setColor(chosen[0]);
                g.fill(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 10, 10));
                g.setColor(Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
                g.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 10, 10));
                g.dispose();
            }
        };
        preview.setPreferredSize(new Dimension(38, 38));
        Field hex = new Field(hex(current));
        hex.setColumns(8);
        boolean[] syncing = {false};
        for (int[] rowColors : PALETTE) {
            for (int v : rowColors) {
                Color c = new Color(v);
                JComponent cell = new Clickable(null) {
                    @Override
                    protected void clicked(MouseEvent e) {
                        chosen[0] = c;
                        syncing[0] = true;
                        hex.setText(hex(c));
                        syncing[0] = false;
                        grid.repaint();
                        preview.repaint();
                        if (e.getClickCount() >= 2) {
                            ok[0] = true;
                            d.dispose();
                        }
                    }

                    @Override
                    protected void paintComponent(Graphics g0) {
                        Graphics2D g = Theme.smooth(g0.create());
                        int w = getWidth(), h = getHeight();
                        g.setColor(c);
                        g.fill(new RoundRectangle2D.Double(2, 2, w - 4, h - 4, 7, 7));
                        boolean sel = chosen[0] != null && chosen[0].getRGB() == c.getRGB();
                        if (sel || hover) {
                            g.setColor(sel ? Theme.ACCENT_TEXT : Theme.FAINT);
                            g.setStroke(new BasicStroke(2f));
                            g.draw(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 9, 9));
                        } else if (v == 0xFFFFFF || (Theme.dark() && v == 0)) {
                            g.setColor(Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
                            g.draw(new RoundRectangle2D.Double(2, 2, w - 4, h - 4, 7, 7));
                        }
                        g.dispose();
                    }
                };
                cell.setPreferredSize(new Dimension(30, 30));
                cell.setToolTipText(hex(c));
                grid.add(cell);
            }
        }
        top.add(left(grid));
        top.add(Box.createVerticalStrut(16));
        JPanel hexRow = row(FlowLayout.LEFT, 10);
        hexRow.add(preview);
        hexRow.add(label(t("Hex code"), Font.PLAIN, 13.5f, Theme.MUTED));
        hexRow.add(hex);
        top.add(left(hexRow));
        hex.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() {
                if (syncing[0]) return;
                Color c = parseHex(hex.getText());
                if (c != null) {
                    chosen[0] = c;
                    grid.repaint();
                    preview.repaint();
                }
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changed();
            }
        });
        d.root.add(top, BorderLayout.CENTER);
        JPanel buttons = row(FlowLayout.RIGHT, 8);
        FlatButton cancel = new FlatButton(t("Cancel"), null, FlatButton.Style.SECONDARY).size(38, 16);
        cancel.addActionListener(e -> d.dispose());
        FlatButton use = new FlatButton(t("Use this color"), null, FlatButton.Style.PRIMARY).size(38, 18);
        use.addActionListener(e -> {
            ok[0] = true;
            d.dispose();
        });
        buttons.add(cancel);
        buttons.add(use);
        d.root.add(buttons, BorderLayout.SOUTH);
        d.onEnter(use::doClick);
        d.showCentered();
        return ok[0] ? chosen[0] : null;
    }

    static String hex(Color c) {
        return c == null ? "" : String.format("#%06X", c.getRGB() & 0xFFFFFF);
    }

    static Color parseHex(String s) {
        String h = s.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 3) h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
        if (h.length() != 6) return null;
        try {
            return new Color(Integer.parseInt(h, 16));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // =================================================================== toast

    /** A short message that pops up at the bottom of the window and fades away by itself. */
    static final class Toast extends JPanel {
        private static Toast current;
        private final Timer timer;

        private Toast(String message, String actionText, Runnable action) {
            super(new FlowLayout(FlowLayout.LEFT, 10, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(9, 18, 9, actionText == null ? 18 : 8));
            add(label(message, Font.PLAIN, 13.5f, Theme.TOAST_TEXT));
            if (actionText != null) {
                FlatButton b = new FlatButton(actionText, null, FlatButton.Style.LINK).linkColor(Theme.TOAST_LINK).size(24, 6);
                b.setFont(Theme.font(Font.BOLD, 13.5f));
                b.addActionListener(e -> {
                    hideNow();
                    action.run();
                });
                add(b);
            }
            timer = new Timer(4500, e -> hideNow());
            timer.setRepeats(false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            RoundRectangle2D shape = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
            g.setColor(Theme.TOAST);
            g.fill(shape);
            if (Theme.dark()) {
                g.setColor(Theme.BORDER_STRONG);
                g.draw(shape);
            }
            g.dispose();
        }

        static void show(JComponent anywhere, String message, String actionText, Runnable action) {
            JRootPane root = SwingUtilities.getRootPane(anywhere);
            if (root == null) return;
            if (current != null) current.hideNow();
            Toast t = new Toast(message, actionText, action);
            JLayeredPane lp = root.getLayeredPane();
            Dimension d = t.getPreferredSize();
            t.setBounds((lp.getWidth() - d.width) / 2, lp.getHeight() - d.height - 60, d.width, d.height);
            lp.add(t, JLayeredPane.POPUP_LAYER);
            t.validate();
            lp.repaint(t.getBounds());
            current = t;
            t.timer.start();
        }

        void hideNow() {
            timer.stop();
            Container p = getParent();
            if (p != null) {
                Rectangle b = getBounds();
                p.remove(this);
                p.repaint(b.x, b.y, b.width, b.height);
            }
            if (current == this) current = null;
        }
    }
}
