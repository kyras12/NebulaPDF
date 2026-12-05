package nebulapdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds the fonts used for text the user types. The same font file is used on screen and in the
 * saved PDF, so text looks the same in both places.
 */
final class FontRegistry {
    private FontRegistry() {}

    enum Family { SANS, SERIF, MONO }

    /** Font measurements for a 1 point font size. */
    record Metrics(float ascent, float descent, float lineHeight) {}

    static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    private static final Map<String, Optional<File>> FILES = new ConcurrentHashMap<>();
    private static final Map<String, Font> AWT = new ConcurrentHashMap<>();
    private static final Map<String, Metrics> METRICS = new ConcurrentHashMap<>();

    // Order: sans, sans bold, serif, serif bold, mono, mono bold (Windows, macOS, Linux names).
    private static final String[][] CANDIDATES = {
            {"arial.ttf", "Arial.ttf", "LiberationSans-Regular.ttf", "DejaVuSans.ttf"},
            {"arialbd.ttf", "Arial Bold.ttf", "LiberationSans-Bold.ttf", "DejaVuSans-Bold.ttf"},
            {"times.ttf", "Times New Roman.ttf", "LiberationSerif-Regular.ttf", "DejaVuSerif.ttf"},
            {"timesbd.ttf", "Times New Roman Bold.ttf", "LiberationSerif-Bold.ttf", "DejaVuSerif-Bold.ttf"},
            {"cour.ttf", "Courier New.ttf", "LiberationMono-Regular.ttf", "DejaVuSansMono.ttf"},
            {"courbd.ttf", "Courier New Bold.ttf", "LiberationMono-Bold.ttf", "DejaVuSansMono-Bold.ttf"},
    };

    private static List<File> fontDirs() {
        List<File> dirs = new ArrayList<>();
        String win = System.getenv("WINDIR");
        if (win != null) dirs.add(new File(win, "Fonts"));
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) dirs.add(new File(local, "Microsoft\\Windows\\Fonts"));
        for (String d : new String[]{"/Library/Fonts", "/System/Library/Fonts/Supplemental", "/System/Library/Fonts",
                "/usr/share/fonts/truetype/msttcorefonts", "/usr/share/fonts/truetype/liberation",
                "/usr/share/fonts/truetype/liberation2", "/usr/share/fonts/liberation",
                "/usr/share/fonts/truetype/dejavu", "/usr/share/fonts/dejavu", "/usr/share/fonts/TTF"}) {
            dirs.add(new File(d));
        }
        return dirs;
    }

    private static String key(Family f, boolean bold) {
        return f.name() + (bold ? "-bold" : "");
    }

    static File file(Family f, boolean bold) {
        return FILES.computeIfAbsent(key(f, bold), k -> {
            String[] names = CANDIDATES[f.ordinal() * 2 + (bold ? 1 : 0)];
            List<File> dirs = fontDirs();
            for (String n : names) {
                for (File d : dirs) {
                    File c = new File(d, n);
                    if (c.isFile()) return Optional.of(c);
                }
            }
            return Optional.empty();
        }).orElse(null);
    }

    static Font awt(Family f, boolean bold) {
        return AWT.computeIfAbsent(key(f, bold), k -> {
            File file = file(f, bold);
            if (file != null) {
                try {
                    return Font.createFont(Font.TRUETYPE_FONT, file).deriveFont(12f);
                } catch (Exception ignored) {
                    // fall through to a built-in font
                }
            }
            String logical = switch (f) {
                case SANS -> Font.SANS_SERIF;
                case SERIF -> Font.SERIF;
                case MONO -> Font.MONOSPACED;
            };
            return new Font(logical, bold ? Font.BOLD : Font.PLAIN, 12);
        });
    }

    static Font awt(Family f, boolean bold, float size) {
        return awt(f, bold).deriveFont(size);
    }

    static Metrics metrics(Family f, boolean bold) {
        return METRICS.computeIfAbsent(key(f, bold), k -> {
            Font big = awt(f, bold, 100f);
            LineMetrics lm = big.getLineMetrics("Hgjy", FRC);
            float asc = lm.getAscent() / 100f, desc = lm.getDescent() / 100f, lead = lm.getLeading() / 100f;
            return new Metrics(asc, desc, asc + desc + lead);
        });
    }

    static String displayName(Family f) {
        String fam = awt(f, false).getFamily();
        if (fam.equalsIgnoreCase(Font.SANS_SERIF) || fam.equalsIgnoreCase(Font.DIALOG)) return "Sans";
        if (fam.equalsIgnoreCase(Font.SERIF)) return "Serif";
        if (fam.equalsIgnoreCase(Font.MONOSPACED)) return "Mono";
        return fam;
    }

    static PDFont pdfFont(PDDocument doc, Family f, boolean bold) throws IOException {
        File file = file(f, bold);
        if (file != null) {
            try {
                return PDType0Font.load(doc, file);
            } catch (IOException | RuntimeException ignored) {
                // fall back to a standard PDF font
            }
        }
        Standard14Fonts.FontName name = switch (f) {
            case SANS -> bold ? Standard14Fonts.FontName.HELVETICA_BOLD : Standard14Fonts.FontName.HELVETICA;
            case SERIF -> bold ? Standard14Fonts.FontName.TIMES_BOLD : Standard14Fonts.FontName.TIMES_ROMAN;
            case MONO -> bold ? Standard14Fonts.FontName.COURIER_BOLD : Standard14Fonts.FontName.COURIER;
        };
        return new PDType1Font(name);
    }

    /** Replaces characters the PDF font cannot show, so saving never fails because of an odd character. */
    static String sanitize(PDFont font, String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(cp -> {
            if (cp == '\t') {
                sb.append("    ");
                return;
            }
            if (Character.isISOControl(cp)) return;
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                sb.append(ch);
            } catch (Exception e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    /** Picks the closest of our three font families for a font name found inside a PDF. */
    static Family guess(String pdfFontName) {
        String n = pdfFontName == null ? "" : pdfFontName.toLowerCase(Locale.ROOT);
        if (n.contains("courier") || n.contains("mono") || n.contains("consol") || n.contains("code")) return Family.MONO;
        if (n.contains("sans")) return Family.SANS;
        for (String s : new String[]{"times", "serif", "georgia", "garamond", "cambria", "minion", "palatino", "book", "roman", "baskerville", "caslon"}) {
            if (n.contains(s)) return Family.SERIF;
        }
        return Family.SANS;
    }

    static boolean looksBold(String pdfFontName) {
        String n = pdfFontName == null ? "" : pdfFontName.toLowerCase(Locale.ROOT);
        return n.contains("bold") || n.contains("black") || n.contains("heavy") || n.contains("semibold") || n.contains("demi");
    }
}
