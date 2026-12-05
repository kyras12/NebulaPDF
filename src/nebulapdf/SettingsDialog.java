package nebulapdf;

import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

import static nebulapdf.I18n.f;
import static nebulapdf.I18n.t;

/** Settings: appearance, accent color, language, start screen and profile. Changes apply right away. */
final class SettingsDialog extends Ui.BaseDialog {
    private final AppFrame app;

    static void open(AppFrame app) {
        new SettingsDialog(app).showCentered();
    }

    private SettingsDialog(AppFrame app) {
        super(app, t("Settings"));
        this.app = app;
        build();
    }

    private void build() {
        setTitle(t("Settings"));
        root.removeAll();
        root.setBackground(Theme.SURFACE);

        JPanel col = Ui.column();
        col.add(Ui.left(Ui.label(t("Settings"), Font.BOLD, 21f, Theme.TEXT)));
        col.add(Box.createVerticalStrut(4));
        col.add(Ui.left(Ui.label(t("Changes are saved automatically."), Font.PLAIN, 13.5f, Theme.MUTED)));

        section(col, "palette", t("Appearance"));
        JPanel cards = new JPanel(new GridLayout(1, 3, 10, 0));
        cards.setOpaque(false);
        cards.add(new Ui.OptionCard(t("Dark"), preview(1), Settings.appearance == Settings.Appearance.DARK,
                () -> change(() -> Settings.appearance = Settings.Appearance.DARK)));
        cards.add(new Ui.OptionCard(t("Light"), preview(0), Settings.appearance == Settings.Appearance.LIGHT,
                () -> change(() -> Settings.appearance = Settings.Appearance.LIGHT)));
        cards.add(new Ui.OptionCard(t("Match Windows"), preview(2), Settings.appearance == Settings.Appearance.SYSTEM,
                () -> change(() -> Settings.appearance = Settings.Appearance.SYSTEM)));
        col.add(Ui.left(cards));

        col.add(Box.createVerticalStrut(16));
        JPanel accentRow = Ui.row(FlowLayout.LEFT, 2);
        for (int i = 0; i < Theme.ACCENTS.length; i++) {
            int v = Theme.ACCENTS[i];
            Ui.Swatch s = new Ui.Swatch(new Color(v), Settings.accent == v, () -> change(() -> Settings.accent = v));
            s.setToolTipText(t(Theme.ACCENT_NAMES[i]));
            accentRow.add(s);
        }
        col.add(settingRow(t("Accent color"), t("Used for buttons and highlights in the app."), accentRow));

        section(col, "globe", t("Language"));
        Ui.Choice<I18n.Language> lang = new Ui.Choice<>(I18n.LANGUAGES, I18n.current(), I18n.Language::name, null, 200,
                l -> change(() -> Settings.language = l.code()));
        col.add(settingRow(t("App language"), t("The language of menus, buttons and messages."), lang));

        section(col, "home", t("Start screen"));
        Ui.Toggle recent = new Ui.Toggle(Settings.showRecent, on -> change(() -> Settings.showRecent = on));
        col.add(settingRow(t("Show recent files"), t("List the PDFs you opened lately on the start screen."), recent));
        col.add(Box.createVerticalStrut(10));
        Ui.FlatButton clear = new Ui.FlatButton(t("Clear list"), Icons.get("trash", 16), Ui.FlatButton.Style.SECONDARY).size(34, 12);
        clear.addActionListener(e -> {
            AppFrame.Recent.clear();
            app.applySettings();
            Ui.Toast.show(root, t("Recent files cleared"), null, null);
        });
        col.add(settingRow(t("Forget recent files"), t("Removes the list. Your files are not deleted."), clear));

        section(col, "user", t("Profile"));
        JPanel profile = new JPanel(new BorderLayout(12, 0));
        profile.setOpaque(false);
        profile.add(new JLabel(Ui.avatar(Settings.userName, new Color(Settings.avatarColor), 40)), BorderLayout.WEST);
        JPanel names = Ui.column();
        names.add(Box.createVerticalGlue());
        String name = Settings.userName == null || Settings.userName.isBlank() ? t("Guest") : Settings.userName.trim();
        names.add(Ui.left(Ui.label(name, Font.BOLD, 14f, Theme.TEXT)));
        names.add(Ui.left(Ui.label(t("Used for your initials and typed signatures."), Font.PLAIN, 12.5f, Theme.MUTED)));
        names.add(Box.createVerticalGlue());
        profile.add(names, BorderLayout.CENTER);
        Ui.FlatButton edit = new Ui.FlatButton(t("Edit profile…"), null, Ui.FlatButton.Style.SECONDARY).size(34, 14);
        edit.addActionListener(e -> {
            editProfile(app);
            rebuild();
        });
        JPanel editWrap = new JPanel(new java.awt.GridBagLayout());
        editWrap.setOpaque(false);
        editWrap.add(edit);
        profile.add(editWrap, BorderLayout.EAST);
        profile.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        col.add(Ui.left(profile));

        col.setPreferredSize(new Dimension(520, col.getPreferredSize().height));
        root.add(col, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        Ui.FlatButton about = new Ui.FlatButton(t("About NebulaPDF"), Icons.get("info", 16), Ui.FlatButton.Style.GHOST).size(36, 10);
        about.addActionListener(e -> showAbout(app));
        footer.add(about, BorderLayout.WEST);
        Ui.FlatButton done = new Ui.FlatButton(t("Done"), null, Ui.FlatButton.Style.PRIMARY).size(38, 22);
        done.addActionListener(e -> dispose());
        footer.add(done, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        onEnter(done::doClick);
    }

    private static void section(JPanel col, String icon, String title) {
        col.add(Box.createVerticalStrut(22));
        JPanel head = Ui.row(FlowLayout.LEFT, 0);
        JLabel l = Ui.label(title, Font.BOLD, 14.5f, Theme.TEXT);
        l.setIcon(Icons.get(icon, 18, Theme.ACCENT_TEXT));
        l.setIconTextGap(9);
        head.add(l);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
        col.add(Ui.left(head));
        col.add(Box.createVerticalStrut(10));
    }

    /** A label + description on the left, a control on the right. */
    private static JComponent settingRow(String title, String description, JComponent control) {
        JPanel row = new JPanel(new BorderLayout(16, 0));
        row.setOpaque(false);
        JPanel texts = Ui.column();
        texts.add(Ui.left(Ui.label(title, Font.PLAIN, 14f, Theme.TEXT)));
        texts.add(Box.createVerticalStrut(2));
        texts.add(Ui.left(Ui.label(description, Font.PLAIN, 12.5f, Theme.MUTED)));
        row.add(texts, BorderLayout.CENTER);
        JPanel wrap = new JPanel(new java.awt.GridBagLayout());
        wrap.setOpaque(false);
        wrap.add(control);
        row.add(wrap, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Math.max(44, control.getPreferredSize().height + 6)));
        return Ui.left(row);
    }

    private void change(Runnable r) {
        r.run();
        Settings.save();
        app.applySettings();
        rebuild();
    }

    private void rebuild() {
        Point at = getLocation();
        build();
        NativeBridge.styleWindow(this);
        pack();
        setLocation(at);
        root.revalidate();
        repaint();
    }

    /** A small picture of the app in dark (1), light (0) or "match Windows" (2) colors. */
    private static Icon preview(int mode) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = Theme.smooth(g0.create());
                int w = getIconWidth(), h = getIconHeight();
                RoundRectangle2D frame = new RoundRectangle2D.Double(x, y, w, h, 10, 10);
                g.clip(frame);
                if (mode == 2) {
                    paintMini(g, x, y, w, h, false);
                    Path2D.Double half = new Path2D.Double();
                    half.moveTo(x + w, y);
                    half.lineTo(x + w, y + h);
                    half.lineTo(x, y + h);
                    half.closePath();
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.clip(half);
                    paintMini(g2, x, y, w, h, true);
                    g2.dispose();
                } else {
                    paintMini(g, x, y, w, h, mode == 1);
                }
                g.setClip(null);
                g.setColor(Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
                g.draw(frame);
                g.dispose();
            }

            private void paintMini(Graphics2D g, int x, int y, int w, int h, boolean dark) {
                Color bg = dark ? new Color(0x09090B) : new Color(0xF5F6FA);
                Color side = dark ? new Color(0x111114) : Color.WHITE;
                Color line = dark ? new Color(0x34343D) : new Color(0xD5D9E0);
                g.setColor(bg);
                g.fillRect(x, y, w, h);
                g.setColor(side);
                g.fillRect(x, y, 38, h);
                g.setColor(Theme.ACCENT);
                g.fill(new RoundRectangle2D.Double(x + 6, y + 8, 26, 7, 4, 4));
                g.setColor(line);
                for (int i = 0; i < 5; i++) g.fill(new RoundRectangle2D.Double(x + 6, y + 22 + i * 9, 22 - (i % 2) * 6, 4, 3, 3));
                g.setColor(dark ? new Color(0x34343D) : new Color(0xC3C7D4));
                g.draw(new RoundRectangle2D.Double(x + 50, y + 14, w - 62, h - 28, 8, 8));
                g.setColor(line);
                g.fill(new RoundRectangle2D.Double(x + 50, y + 4, 40, 5, 3, 3));
            }

            @Override
            public int getIconWidth() {
                return 136;
            }

            @Override
            public int getIconHeight() {
                return 80;
            }
        };
    }

    // =================================================================== profile

    static void editProfile(AppFrame app) {
        Ui.BaseDialog d = new Ui.BaseDialog(app, t("Edit profile"));
        int[] color = {Settings.avatarColor};
        Ui.Field name = new Ui.Field(Settings.userName == null ? "" : Settings.userName);
        name.setColumns(22);
        JLabel big = new JLabel();
        Runnable refresh = () -> big.setIcon(Ui.avatar(name.getText(), new Color(color[0]), 64));
        refresh.run();
        name.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                refresh.run();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                refresh.run();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                refresh.run();
            }
        });

        JPanel col = Ui.column();
        col.add(Ui.left(Ui.label(t("Edit profile"), Font.BOLD, 19f, Theme.TEXT)));
        col.add(Box.createVerticalStrut(4));
        col.add(Ui.left(Ui.label(t("Your profile stays on this computer."), Font.PLAIN, 13.5f, Theme.MUTED)));
        col.add(Box.createVerticalStrut(18));
        JPanel top = new JPanel(new BorderLayout(18, 0));
        top.setOpaque(false);
        top.add(big, BorderLayout.WEST);
        JPanel fields = Ui.column();
        fields.add(Ui.left(Ui.label(t("Your name"), Font.PLAIN, 13f, Theme.MUTED)));
        fields.add(Box.createVerticalStrut(6));
        name.setMaximumSize(new Dimension(320, 40));
        fields.add(Ui.left(name));
        top.add(fields, BorderLayout.CENTER);
        col.add(Ui.left(top));
        col.add(Box.createVerticalStrut(16));
        col.add(Ui.left(Ui.label(t("Picture color"), Font.PLAIN, 13f, Theme.MUTED)));
        col.add(Box.createVerticalStrut(4));
        JPanel swatches = Ui.row(FlowLayout.LEFT, 2);
        Runnable[] buildSwatches = new Runnable[1];
        buildSwatches[0] = () -> {
            swatches.removeAll();
            for (int v : Settings.AVATAR_COLORS) {
                swatches.add(new Ui.Swatch(new Color(v), color[0] == v, () -> {
                    color[0] = v;
                    refresh.run();
                    buildSwatches[0].run();
                }));
            }
            swatches.revalidate();
            swatches.repaint();
        };
        buildSwatches[0].run();
        col.add(Ui.left(swatches));
        d.root.add(col, BorderLayout.CENTER);

        JPanel buttons = Ui.row(FlowLayout.RIGHT, 8);
        Ui.FlatButton cancel = new Ui.FlatButton(t("Cancel"), null, Ui.FlatButton.Style.SECONDARY).size(38, 16);
        cancel.addActionListener(e -> d.dispose());
        Ui.FlatButton save = new Ui.FlatButton(t("Save"), null, Ui.FlatButton.Style.PRIMARY).size(38, 20);
        save.addActionListener(e -> {
            Settings.userName = name.getText().trim();
            Settings.avatarColor = color[0];
            Settings.save();
            d.dispose();
            app.applySettings();
        });
        buttons.add(cancel);
        buttons.add(save);
        d.root.add(buttons, BorderLayout.SOUTH);
        d.onEnter(save::doClick);
        d.addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowGainedFocus(java.awt.event.WindowEvent e) {
                name.requestFocusInWindow();
            }
        });
        d.showCentered();
    }

    // =================================================================== shortcuts & about

    static void showShortcuts(AppFrame app) {
        Ui.BaseDialog d = new Ui.BaseDialog(app, t("Keyboard shortcuts"));
        JPanel col = Ui.column();
        col.add(Ui.left(Ui.label(t("Keyboard shortcuts"), Font.BOLD, 19f, Theme.TEXT)));
        col.add(Box.createVerticalStrut(14));
        String[][] rows = {
                {t("Open a PDF"), "Ctrl + O"},
                {t("Save"), "Ctrl + S"},
                {t("Save as a new file"), "Ctrl + Shift + S"},
                {t("Undo"), "Ctrl + Z"},
                {t("Redo"), "Ctrl + Y"},
                {t("Paste a picture or text"), "Ctrl + V"},
                {t("Duplicate"), "Ctrl + D"},
                {t("Delete what's selected"), t("Delete")},
                {t("Move what's selected"), t("Arrow keys (add Shift for bigger steps)")},
                {t("Finish typing"), t("Esc or Ctrl + Enter")},
                {t("Zoom in / out"), t("Ctrl + plus / minus, or Ctrl + mouse wheel")},
                {t("Fit the page to the window"), "Ctrl + 0"}};
        for (String[] r : rows) {
            JPanel row = new JPanel(new BorderLayout(24, 0));
            row.setOpaque(false);
            row.setBorder(new EmptyBorder(7, 0, 7, 0));
            row.add(Ui.label(r[0], Font.PLAIN, 14f, Theme.TEXT), BorderLayout.WEST);
            JLabel keys = Ui.label(r[1], Font.BOLD, 13f, Theme.MUTED);
            row.add(keys, BorderLayout.EAST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            col.add(Ui.left(row));
        }
        col.setPreferredSize(new Dimension(560, col.getPreferredSize().height));
        d.root.add(col, BorderLayout.CENTER);
        JPanel buttons = Ui.row(FlowLayout.RIGHT, 0);
        Ui.FlatButton ok = new Ui.FlatButton(t("Close"), null, Ui.FlatButton.Style.PRIMARY).size(38, 22);
        ok.addActionListener(e -> d.dispose());
        buttons.add(ok);
        d.root.add(buttons, BorderLayout.SOUTH);
        d.onEnter(ok::doClick);
        d.showCentered();
    }

    static void showAbout(java.awt.Window owner) {
        Ui.BaseDialog d = new Ui.BaseDialog(owner, t("About NebulaPDF"));
        JPanel col = Ui.column();
        JLabel logo = new JLabel(Icons.logo(56));
        logo.setAlignmentX(Component.CENTER_ALIGNMENT);
        col.add(logo);
        col.add(Box.createVerticalStrut(12));
        JLabel name = Ui.label("NebulaPDF", Font.BOLD, 22f, Theme.TEXT);
        name.setAlignmentX(Component.CENTER_ALIGNMENT);
        col.add(name);
        JLabel version = Ui.label(f("Version {0}", "1.1"), Font.PLAIN, 13f, Theme.MUTED);
        version.setAlignmentX(Component.CENTER_ALIGNMENT);
        col.add(version);
        col.add(Box.createVerticalStrut(14));
        for (String s : new String[]{t("A simple editor for PDF files."), t("Your files stay on this computer."),
                t("Uses Apache PDFBox to read and write PDFs.")}) {
            JLabel l = Ui.label(s, Font.PLAIN, 13.5f, Theme.TEXT);
            l.setAlignmentX(Component.CENTER_ALIGNMENT);
            col.add(l);
            col.add(Box.createVerticalStrut(3));
        }
        col.setPreferredSize(new Dimension(380, col.getPreferredSize().height));
        d.root.add(col, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new java.awt.GridBagLayout());
        buttons.setOpaque(false);
        Ui.FlatButton ok = new Ui.FlatButton(t("Close"), null, Ui.FlatButton.Style.PRIMARY).size(38, 26);
        ok.addActionListener(e -> d.dispose());
        buttons.add(ok);
        d.root.add(buttons, BorderLayout.SOUTH);
        d.onEnter(ok::doClick);
        d.showCentered();
    }
}
