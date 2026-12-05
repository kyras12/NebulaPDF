package nebulapdf;

import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

import static nebulapdf.I18n.t;

/** Side bar pieces: menu rows, section titles, and the settings gear + user button in the corner. */
final class Nav {
    private Nav() {}

    /** One row in a side bar: an icon and a label. */
    static final class Item extends Ui.Clickable {
        private final String iconName;
        private final String text;
        private boolean selected;

        Item(String iconName, String text, Runnable action) {
            super(action);
            this.iconName = iconName;
            this.text = text;
            setFont(Theme.font(Font.PLAIN, 13.5f));
            setAlignmentX(LEFT_ALIGNMENT);
        }

        Item tip(String tip) {
            setToolTipText(tip);
            return this;
        }

        Item selected(boolean s) {
            selected = s;
            setFont(Theme.font(s ? Font.BOLD : Font.PLAIN, 13.5f));
            repaint();
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 36);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, 36);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            if (selected || hover) {
                g.setColor(selected ? Theme.ACCENT_SOFT : Theme.HOVER);
                g.fill(new RoundRectangle2D.Double(0, 1, w, h - 2, 10, 10));
            }
            Color iconColor = selected ? Theme.ACCENT_TEXT : hover ? Theme.TEXT : Theme.MUTED;
            g.setColor(iconColor);
            Icons.get(iconName, 18).paintIcon(this, g, 11, (h - 18) / 2);
            g.setColor(selected ? Theme.TEXT : hover ? Theme.TEXT : Theme.mix(Theme.TEXT, Theme.MUTED, 0.35));
            g.setFont(getFont());
            FontMetrics fm = g.getFontMetrics();
            g.drawString(Ui.ellipsize(text, fm, w - 50), 40, (h - fm.getHeight()) / 2 + fm.getAscent());
            g.dispose();
        }
    }

    /** A small heading inside a side bar, e.g. "TOOLS". */
    static JComponent section(String text) {
        JLabel l = Ui.label(text.toUpperCase(java.util.Locale.ROOT), Font.BOLD, 11f, Theme.FAINT);
        l.setBorder(new EmptyBorder(14, 12, 6, 0));
        l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return l;
    }

    /** The user's picture and name; opens the user menu. */
    static final class UserButton extends Ui.Clickable {
        private final AppFrame app;

        UserButton(AppFrame app) {
            super(null);
            this.app = app;
            setToolTipText(t("Your profile and options"));
            setAlignmentX(LEFT_ALIGNMENT);
        }

        @Override
        protected void clicked(MouseEvent e) {
            app.showUserMenu(this);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 46);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, 46);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.smooth(g0.create());
            int w = getWidth(), h = getHeight();
            if (hover) {
                g.setColor(Theme.HOVER);
                g.fill(new RoundRectangle2D.Double(0, 1, w, h - 2, 10, 10));
            }
            String name = Settings.userName == null || Settings.userName.isBlank() ? t("Guest") : Settings.userName.trim();
            Icon av = Ui.avatar(Settings.userName, new Color(Settings.avatarColor), 28);
            av.paintIcon(this, g, 6, (h - 28) / 2);
            g.setFont(Theme.font(Font.BOLD, 13f));
            g.setColor(Theme.TEXT);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(Ui.ellipsize(name, fm, w - 72), 42, h / 2 - 2);
            g.setFont(Theme.font(Font.PLAIN, 11.5f));
            g.setColor(Theme.FAINT);
            FontMetrics sm = g.getFontMetrics();
            g.drawString(Ui.ellipsize(t("Profile & options"), sm, w - 72), 42, h / 2 + sm.getAscent() + 1);
            g.setColor(hover ? Theme.TEXT : Theme.MUTED);
            Icons.get("chevron-up", 16).paintIcon(this, g, w - 24, (h - 16) / 2);
            g.dispose();
        }
    }

    /** The settings gear with the user button below it, for the bottom left corner. */
    static JPanel footer(AppFrame app, int sidePadding) {
        JPanel p = Ui.column();
        p.setOpaque(true);
        p.setBackground(Theme.SURFACE);
        p.setBorder(new javax.swing.border.CompoundBorder(new MatteBorder(1, 0, 0, 0, Theme.BORDER),
                new EmptyBorder(8, sidePadding, 10, sidePadding)));
        p.add(new Item("gear", t("Settings"), app::showSettings).tip(t("Language, dark or light mode, and more")));
        p.add(Box.createVerticalStrut(2));
        p.add(new UserButton(app));
        return p;
    }
}
