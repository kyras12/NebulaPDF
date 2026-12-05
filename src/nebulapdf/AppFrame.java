package nebulapdf;

import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.prefs.Preferences;

import static nebulapdf.I18n.f;
import static nebulapdf.I18n.t;

/** The main window. Shows the start screen or the editor, and handles opening files. */
final class AppFrame extends JFrame {
    private WelcomeScreen welcome;
    private EditorScreen editor;
    private File lastDir;
    private boolean opening;
    private boolean recentView;

    AppFrame() {
        super("NebulaPDF");
        setIconImages(Icons.appImages());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                requestExit();
            }
        });
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int minW = Math.min(1080, screen.width), minH = Math.min(640, screen.height);
        setMinimumSize(new Dimension(minW, minH));
        int w = Math.min(1440, (int) (screen.width * 0.9)), h = Math.min(940, (int) (screen.height * 0.9));
        setSize(Math.max(w, minW), Math.max(h, minH));
        setLocationRelativeTo(null);
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl O"), "nebula:open");
        getRootPane().getActionMap().put("nebula:open", Ui.action(() -> chooseAndOpen(null, t("Choose a PDF to edit"), null)));
        showWelcome();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        NativeBridge.styleWindow(this);
    }

    // =================================================================== screens

    void showWelcome() {
        editor = null;
        welcome = new WelcomeScreen(this, Recent.list(), recentView);
        setContentPane(welcome);
        setTitle("NebulaPDF");
        revalidate();
        repaint();
    }

    /** Switches the start screen between Home and the full Recent files list. */
    void showHome(boolean recent) {
        recentView = recent;
        if (editor == null) showWelcome();
    }

    private void showEditor(PdfSession s, EditorScreen.Tool tool, String hint) {
        welcome = null;
        editor = new EditorScreen(this, s, tool, hint);
        setContentPane(editor);
        revalidate();
        repaint();
        editor.updateSaveState();
    }

    /** Re-applies language, colors and dark/light mode everywhere after a settings change. */
    void applySettings() {
        I18n.setLanguage(Settings.language);
        Theme.applySettings();
        NativeBridge.styleWindow(this);
        if (editor != null) editor.restyle();
        else showWelcome();
    }

    // =================================================================== opening

    /** Lets the user pick a PDF, then opens it with the given tool ready (or null for none). */
    void chooseAndOpen(EditorScreen.Tool tool, String title, String hint) {
        if (opening) return;
        File f = chooseFile(title, t("PDF documents"), "pdf");
        if (f != null) openFile(f, tool, hint);
    }

    void openBlank() {
        if (opening) return;
        if (editor != null) {
            EditorScreen ed = editor;
            ed.confirmDiscard(() -> {
                ed.close();
                showEditor(PdfSession.blank(), null, null);
            });
            return;
        }
        showEditor(PdfSession.blank(), null, null);
    }

    void goHome() {
        if (editor == null) return;
        EditorScreen ed = editor;
        ed.confirmDiscard(() -> {
            ed.close();
            recentView = false;
            showWelcome();
        });
    }

    void requestExit() {
        if (editor != null) {
            EditorScreen ed = editor;
            ed.confirmDiscard(() -> {
                ed.close();
                dispose();
                System.exit(0);
            });
        } else {
            dispose();
            System.exit(0);
        }
    }

    void openFile(File f) {
        openFile(f, null, null);
    }

    void openFile(File f, EditorScreen.Tool tool, String hint) {
        if (opening) return;
        if (!f.isFile()) {
            Recent.remove(f);
            showError(t("File not found"), f("“{0}” couldn't be found. It may have been moved or deleted.", f.getName()));
            if (welcome != null) showWelcome();
            return;
        }
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            showError(t("That's not a PDF"), f("NebulaPDF opens PDF files (their names end in .pdf).\n“{0}” isn't a PDF file.", f.getName()));
            return;
        }
        if (editor != null) {
            EditorScreen ed = editor;
            ed.confirmDiscard(() -> {
                ed.close();
                showWelcome();
                openFile(f, tool, hint);
            });
            return;
        }
        opening = true;
        welcome.setBusy(f("Opening “{0}”…", f.getName()));
        Thread th = new Thread(() -> load(f, tool, hint), "open-pdf");
        th.setDaemon(true);
        th.start();
    }

    /** Runs on a background thread. */
    private void load(File f, EditorScreen.Tool tool, String hint) {
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            String password = "";
            boolean retry = false;
            while (true) {
                try {
                    PdfSession s = PdfSession.open(f, bytes, password);
                    SwingUtilities.invokeLater(() -> {
                        opening = false;
                        lastDir = f.getAbsoluteFile().getParentFile();
                        Recent.add(f);
                        showEditor(s, tool, hint);
                    });
                    return;
                } catch (InvalidPasswordException e) {
                    password = askPassword(f, retry);
                    retry = true;
                    if (password == null) {
                        SwingUtilities.invokeLater(() -> {
                            opening = false;
                            if (welcome != null) welcome.setBusy(null);
                        });
                        return;
                    }
                }
            }
        } catch (PdfSession.LockedException e) {
            fail(t("This PDF is locked"), f("The person who made “{0}” has blocked changes to it,\nso it can't be edited.", f.getName()));
        } catch (OutOfMemoryError e) {
            fail(t("File too large"), f("“{0}” is too large to open on this computer.", f.getName()));
        } catch (Throwable e) {
            fail(t("Couldn't open the file"), f("“{0}” couldn't be opened.\nIt may be damaged, or it may not really be a PDF.", f.getName()));
        }
    }

    private void fail(String title, String message) {
        SwingUtilities.invokeLater(() -> {
            opening = false;
            if (welcome != null) welcome.setBusy(null);
            showError(title, message);
        });
    }

    /** Called from a background thread; asks on the Swing thread and waits for the answer. */
    private String askPassword(File f, boolean retry) {
        String[] result = new String[1];
        try {
            SwingUtilities.invokeAndWait(() -> result[0] = Ui.password(this, t("Password needed"),
                    retry ? t("That password didn't work. Please try again.")
                            : f("“{0}” is password protected. Enter its password to open it.", f.getName())));
        } catch (Exception e) {
            return null;
        }
        return result[0];
    }

    // =================================================================== file windows

    /** Shows the File Explorer "Open" window. Returns null if the user cancels. */
    File chooseFile(String title, String filterName, String... extensions) {
        NativeBridge.Impl n = NativeBridge.impl();
        if (n != null) {
            try {
                File f = n.openFile(this, title, filterName, extensions, lastDir);
                if (f != null) lastDir = f.getAbsoluteFile().getParentFile();
                return f;
            } catch (Throwable e) {
                // fall back to the classic window below
            }
        }
        FileDialog fd = new FileDialog(this, title, FileDialog.LOAD);
        fd.setFile("*." + String.join(";*.", extensions));
        fd.setFilenameFilter((dir, name) -> {
            String nm = name.toLowerCase(Locale.ROOT);
            for (String e : extensions) if (nm.endsWith("." + e)) return true;
            return false;
        });
        if (lastDir != null) fd.setDirectory(lastDir.getAbsolutePath());
        fd.setVisible(true);
        String file = fd.getFile(), dir = fd.getDirectory();
        if (file == null || dir == null) return null;
        lastDir = new File(dir);
        return new File(dir, file);
    }

    /** Shows the File Explorer "Save as" window. Returns null if the user cancels. */
    File chooseSaveFile(String suggestedName, File dir) {
        File start = dir != null ? dir : lastDir;
        NativeBridge.Impl n = NativeBridge.impl();
        if (n != null) {
            try {
                File f = n.saveFile(this, t("Save your PDF"), t("PDF documents"), new String[]{"pdf"}, suggestedName, start);
                if (f != null) {
                    lastDir = f.getAbsoluteFile().getParentFile();
                    if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) f = new File(f.getPath() + ".pdf");
                }
                return f;
            } catch (Throwable e) {
                // fall back to the classic window below
            }
        }
        FileDialog fd = new FileDialog(this, t("Save your PDF"), FileDialog.SAVE);
        fd.setFile(suggestedName);
        if (start != null) fd.setDirectory(start.getAbsolutePath());
        fd.setVisible(true);
        String file = fd.getFile(), d = fd.getDirectory();
        if (file == null || d == null) return null;
        File f = new File(d, file);
        if (!file.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            f = new File(d, file + ".pdf");
            if (f.exists() && Ui.ask(this, t("Replace file?"), f("“{0}” already exists. Do you want to replace it?", f.getName()),
                    Ui.Kind.WARNING, t("Replace"), t("Cancel")) != 0) {
                return null;
            }
        }
        lastDir = new File(d);
        return f;
    }

    void showError(String title, String message) {
        Ui.message(this, title, message, Ui.Kind.ERROR);
    }

    static void showInFolder(File f) {
        if (f == null) return;
        try {
            if (NativeBridge.isWindows()) {
                new ProcessBuilder("explorer.exe", "/select,", f.getAbsolutePath()).start();
            } else if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(f.getAbsoluteFile().getParentFile());
            }
        } catch (Exception ignored) {
            // nothing else to try
        }
    }

    // =================================================================== settings & user menu

    void showSettings() {
        SettingsDialog.open(this);
    }

    void showProfile() {
        SettingsDialog.editProfile(this);
    }

    void showShortcuts() {
        SettingsDialog.showShortcuts(this);
    }

    void showAbout() {
        SettingsDialog.showAbout(this);
    }

    void showUserMenu(Component anchor) {
        userMenu().showAbove(anchor);
    }

    Ui.Menu userMenu() {
        Ui.Menu m = new Ui.Menu();
        JPanel head = new JPanel(new BorderLayout(12, 0));
        head.setOpaque(false);
        head.setBorder(new EmptyBorder(8, 10, 10, 16));
        head.add(new JLabel(Ui.avatar(Settings.userName, new Color(Settings.avatarColor), 38)), BorderLayout.WEST);
        JPanel names = Ui.column();
        String name = Settings.userName == null || Settings.userName.isBlank() ? t("Guest") : Settings.userName.trim();
        names.add(Box.createVerticalGlue());
        names.add(Ui.left(Ui.label(name, Font.BOLD, 14f, Theme.TEXT)));
        names.add(Ui.left(Ui.label(t("Profile on this computer"), Font.PLAIN, 12f, Theme.MUTED)));
        names.add(Box.createVerticalGlue());
        head.add(names, BorderLayout.CENTER);
        m.add(head);
        m.separator();
        m.item(Icons.get("user", 16), t("Edit profile…"), this::showProfile);
        m.item(Icons.get("gear", 16), t("Settings"), this::showSettings);
        m.item(Icons.get("keyboard", 16), t("Keyboard shortcuts"), this::showShortcuts);
        m.item(Icons.get("info", 16), t("About NebulaPDF"), this::showAbout);
        m.separator();
        m.item(Icons.get("power", 16), t("Quit NebulaPDF"), this::requestExit);
        return m;
    }

    void removeRecent(File f) {
        Recent.remove(f);
        showWelcome();
    }

    void clearRecent() {
        Recent.clear();
        showWelcome();
    }

    /** Remembers the last few files that were opened or saved. */
    static final class Recent {
        private Recent() {}

        private static Preferences prefs() {
            return Preferences.userRoot().node("nebulapdf");
        }

        static List<File> list() {
            List<File> out = new ArrayList<>();
            try {
                for (String line : prefs().get("recent", "").split("\n")) {
                    if (line.isBlank()) continue;
                    File f = new File(line);
                    if (f.isFile()) out.add(f);
                }
            } catch (Exception ignored) {
                // preferences unavailable
            }
            return out;
        }

        static void add(File f) {
            List<File> l = list();
            String path = f.getAbsolutePath();
            l.removeIf(x -> x.getAbsolutePath().equalsIgnoreCase(path));
            l.add(0, f.getAbsoluteFile());
            while (l.size() > 8) l.remove(l.size() - 1);
            store(l);
        }

        static void remove(File f) {
            List<File> l = list();
            String path = f.getAbsolutePath();
            l.removeIf(x -> x.getAbsolutePath().equalsIgnoreCase(path));
            store(l);
        }

        static void clear() {
            store(List.of());
        }

        private static void store(List<File> l) {
            try {
                prefs().put("recent", String.join("\n", l.stream().map(File::getAbsolutePath).toList()));
            } catch (Exception ignored) {
                // preferences unavailable
            }
        }
    }
}
