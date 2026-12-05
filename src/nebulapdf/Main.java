package nebulapdf;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.io.File;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * NebulaPDF - a simple PDF editor.
 *
 * Start screen: pick or drop a PDF. Editor: add or change text, draw, highlight,
 * add shapes, pictures and signatures, white-out content, and rotate/add/delete pages.
 */
public class Main {

    // Keep a strong reference so the logging level is not lost when the logger is garbage-collected.
    private static final Logger PDFBOX_LOG = Logger.getLogger("org.apache");

    public static void main(String[] args) {
        // PDFBox prints lots of harmless warnings about fonts in odd PDFs; only show real errors.
        PDFBOX_LOG.setLevel(Level.SEVERE);
        // Much faster rendering of PDFs that contain CMYK images.
        System.setProperty("org.apache.pdfbox.rendering.UsePureJavaCMYKConversion", "true");

        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // The default look and feel is fine too.
        }
        Settings.load();
        I18n.setLanguage(Settings.language);
        Theme.applySettings();
        PdfSession.warmUpFonts();

        File initial = args.length > 0 ? new File(args[0]) : null;
        SwingUtilities.invokeLater(() -> {
            AppFrame frame = new AppFrame();
            frame.setVisible(true);
            if (initial != null && initial.isFile()) {
                frame.openFile(initial);
            }
        });
    }
}
