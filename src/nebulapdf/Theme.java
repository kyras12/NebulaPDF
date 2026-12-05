package nebulapdf;

import javax.swing.BorderFactory;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.util.Map;
import java.util.Set;

/**
 * Colors, fonts and rendering settings shared by the whole app. The colors change when the
 * user switches between dark and light mode, so they are read when things are built or painted.
 */
final class Theme {
    private Theme() {}

    static final int[] ACCENTS = {0x6366F1, 0x3B82F6, 0x8B5CF6, 0xEC4899, 0x14B8A6, 0xF97316, 0x22C55E};
    static final String[] ACCENT_NAMES = {"Indigo", "Blue", "Violet", "Pink", "Teal", "Orange", "Green"};

    static Color BG, SURFACE, SUBTLE, ELEVATED, INPUT, BORDER, BORDER_STRONG, TEXT, MUTED, FAINT;
    static Color ACCENT, ACCENT_HOVER, ACCENT_PRESSED, ACCENT_SOFT, ACCENT_TEXT, ON_ACCENT;
    static Color HOVER, PRESSED, CANVAS, DANGER, DANGER_SOFT, SUCCESS, WARNING;
    static Color TOAST, TOAST_TEXT, TOAST_LINK, SCROLL_THUMB, SCROLL_THUMB_HOVER, SELECTION;

    private static boolean dark = true;
    private static String family;

    static {
        apply(true, new Color(ACCENTS[0]));
    }

    static boolean dark() {
        return dark;
    }

    /** Uses the appearance and accent color from the saved settings. */
    static void applySettings() {
        boolean d = switch (Settings.appearance) {
            case DARK -> true;
            case LIGHT -> false;
            case SYSTEM -> !NativeBridge.windowsPrefersLight();
        };
        apply(d, new Color(Settings.accent));
    }

    static void apply(boolean darkMode, Color accent) {
        dark = darkMode;
        if (dark) {
            BG = rgb(0x09090B);
            SURFACE = rgb(0x111114);
            SUBTLE = rgb(0x151519);
            ELEVATED = rgb(0x1B1B20);
            INPUT = rgb(0x0C0C0F);
            BORDER = rgb(0x24242A);
            BORDER_STRONG = rgb(0x34343D);
            TEXT = rgb(0xEDEDF1);
            MUTED = rgb(0x9C9CA8);
            FAINT = rgb(0x62626E);
            HOVER = rgb(0x1E1E24);
            PRESSED = rgb(0x28282F);
            CANVAS = rgb(0x0C0C0F);
            DANGER = rgb(0xF87171);
            DANGER_SOFT = rgb(0x2B1517);
            SUCCESS = rgb(0x4ADE80);
            WARNING = rgb(0xFBBF24);
            TOAST = rgb(0x26262D);
            TOAST_TEXT = rgb(0xF4F4F6);
            SCROLL_THUMB = new Color(255, 255, 255, 38);
            SCROLL_THUMB_HOVER = new Color(255, 255, 255, 72);
            ACCENT = accent;
            ACCENT_HOVER = mix(accent, Color.WHITE, 0.12);
            ACCENT_PRESSED = mix(accent, Color.BLACK, 0.18);
            ACCENT_TEXT = mix(accent, Color.WHITE, 0.38);
            ACCENT_SOFT = mix(accent, SURFACE, 0.80);
        } else {
            BG = rgb(0xF5F6FA);
            SURFACE = Color.WHITE;
            SUBTLE = rgb(0xFAFAFC);
            ELEVATED = Color.WHITE;
            INPUT = Color.WHITE;
            BORDER = rgb(0xE2E5EC);
            BORDER_STRONG = rgb(0xCFD4DC);
            TEXT = rgb(0x1D2130);
            MUTED = rgb(0x667085);
            FAINT = rgb(0xA0A6B4);
            HOVER = rgb(0xF0F2F6);
            PRESSED = rgb(0xE4E7EE);
            CANVAS = rgb(0xE4E6EB);
            DANGER = rgb(0xD92D20);
            DANGER_SOFT = rgb(0xFEF0EF);
            SUCCESS = rgb(0x12805C);
            WARNING = rgb(0xB45309);
            TOAST = rgb(0x1F2333);
            TOAST_TEXT = Color.WHITE;
            SCROLL_THUMB = new Color(0, 0, 0, 48);
            SCROLL_THUMB_HOVER = new Color(0, 0, 0, 85);
            ACCENT = mix(accent, Color.BLACK, 0.10);
            ACCENT_HOVER = mix(accent, Color.BLACK, 0.20);
            ACCENT_PRESSED = mix(accent, Color.BLACK, 0.30);
            ACCENT_TEXT = ACCENT;
            ACCENT_SOFT = mix(accent, Color.WHITE, 0.88);
        }
        ON_ACCENT = Color.WHITE;
        TOAST_LINK = mix(accent, Color.WHITE, 0.45);
        SELECTION = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), dark ? 110 : 70);
        install();
    }

    static Color rgb(int v) {
        return new Color(v);
    }

    /** Blends {@code a} toward {@code b}; t = 0 gives a, t = 1 gives b. */
    static Color mix(Color a, Color b, double t) {
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    static synchronized String family() {
        if (family == null) {
            Set<String> names = Set.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            for (String n : new String[]{"Segoe UI Variable Text", "Segoe UI", "SF Pro Text", "Helvetica Neue", "Inter", "Ubuntu", "Cantarell", "DejaVu Sans"}) {
                if (names.contains(n)) {
                    family = n;
                    break;
                }
            }
            if (family == null) family = Font.SANS_SERIF;
        }
        return family;
    }

    static Font font(int style, float size) {
        return new Font(family(), style, 12).deriveFont(size);
    }

    static void install() {
        UIManager.put("ToolTip.font", font(Font.PLAIN, 12.5f));
        UIManager.put("ToolTip.background", new ColorUIResource(TOAST));
        UIManager.put("ToolTip.foreground", new ColorUIResource(TOAST_TEXT));
        UIManager.put("ToolTip.border", new BorderUIResource(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(dark ? BORDER_STRONG : TOAST), BorderFactory.createEmptyBorder(5, 9, 5, 9))));
        UIManager.put("Panel.background", new ColorUIResource(BG));
        UIManager.put("Viewport.background", new ColorUIResource(BG));
        UIManager.put("ScrollPane.background", new ColorUIResource(BG));
        UIManager.put("MenuItem.font", font(Font.PLAIN, 13.5f));
        ToolTipManager.sharedInstance().setInitialDelay(450);
    }

    /** Smooth shapes; UI text uses the desktop's own text settings so it matches the rest of the OS. */
    static Graphics2D smooth(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Object hints = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
        if (hints instanceof Map<?, ?> m) {
            g.addRenderingHints(m);
        } else {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        }
        return g;
    }

    /** Settings for drawing page content, chosen to match the saved PDF as closely as possible. */
    static void content(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }
}
