package nebulapdf;

import java.awt.Color;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Optional Windows features: the modern File Explorer open/save windows and title bars that
 * match the app's colors. They live in {@code WinNative}, which needs Java 22 or newer; on older
 * Java versions or other systems the app quietly uses the classic dialogs instead.
 */
final class NativeBridge {
    private NativeBridge() {}

    interface Impl {
        /** Returns the chosen file, or null if the user cancelled. Throws if the window couldn't be shown. */
        File openFile(Window owner, String title, String filterName, String[] extensions, File dir) throws Exception;

        File saveFile(Window owner, String title, String filterName, String[] extensions, String fileName, File dir) throws Exception;

        void styleWindow(Window w, boolean dark, Color caption, Color text, Color border);
    }

    private static Impl impl;
    private static boolean loaded;

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    static synchronized Impl impl() {
        if (!loaded) {
            loaded = true;
            if (isWindows() && Runtime.version().feature() >= 22) {
                try {
                    impl = (Impl) Class.forName("nebulapdf.WinNative").getDeclaredConstructor().newInstance();
                } catch (Throwable t) {
                    impl = null;
                }
            }
        }
        return impl;
    }

    /** Colors the window's title bar to match the app (Windows 11; ignored elsewhere). */
    static void styleWindow(Window w) {
        Impl n = impl();
        if (n == null || w == null || !w.isDisplayable()) return;
        try {
            n.styleWindow(w, Theme.dark(), Theme.SURFACE, Theme.TEXT, Theme.dark() ? Theme.BORDER_STRONG : Theme.BORDER);
        } catch (Throwable ignored) {
            // purely cosmetic
        }
    }

    /** Reads whether Windows is set to light mode for apps. */
    static boolean windowsPrefersLight() {
        if (!isWindows()) return false;
        try {
            Process p = new ProcessBuilder("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(3, TimeUnit.SECONDS);
            int i = out.indexOf("0x");
            if (i >= 0 && i + 2 < out.length()) return out.charAt(i + 2) != '0';
        } catch (Exception ignored) {
            // fall through
        }
        return false;
    }
}
