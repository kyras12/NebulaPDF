package nebulapdf;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Loading pictures (including turning phone photos the right way up) and resizing them. */
final class ImageUtil {
    private ImageUtil() {}

    /** A loaded picture. jpegBytes is the original file when it can be embedded as-is (keeps PDFs small). */
    record Loaded(BufferedImage image, byte[] jpegBytes, boolean photo) {}

    static boolean isImageFile(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif") || n.endsWith(".bmp");
    }

    static Loaded load(File f) throws IOException {
        byte[] bytes = Files.readAllBytes(f.toPath());
        BufferedImage img;
        try {
            img = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            throw new IOException("Unsupported picture", e);
        }
        if (img == null) throw new IOException("Unsupported picture");
        boolean jpeg = bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8;
        if (jpeg) {
            int orientation = exifOrientation(bytes);
            if (orientation > 1 && orientation <= 8) {
                return new Loaded(applyOrientation(img, orientation), null, true);
            }
            boolean gray = img.getColorModel().getNumComponents() == 1;
            boolean rgb = img.getColorModel().getNumComponents() == 3;
            return new Loaded(img, (gray || rgb) ? bytes : null, true);
        }
        return new Loaded(img, null, false);
    }

    /** Converts any java.awt.Image (for example from the clipboard) into a BufferedImage. */
    static BufferedImage toBuffered(Image im) {
        if (im instanceof BufferedImage b) return b;
        ImageIcon icon = new ImageIcon(im); // waits until the image is fully loaded
        int w = Math.max(1, icon.getIconWidth()), h = Math.max(1, icon.getIconHeight());
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(icon.getImage(), 0, 0, null);
        g.dispose();
        return out;
    }

    /** A smaller copy for drawing on screen quickly. */
    static BufferedImage preview(BufferedImage img, int maxSide) {
        int w = img.getWidth(), h = img.getHeight();
        if (Math.max(w, h) <= maxSide) return img;
        boolean alpha = img.getColorModel().hasAlpha();
        int type = alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage cur = img;
        double target = (double) maxSide / Math.max(w, h);
        int tw = Math.max(1, (int) Math.round(w * target)), th = Math.max(1, (int) Math.round(h * target));
        // Halve repeatedly for good quality, then do the final step.
        while (cur.getWidth() / 2 >= tw && cur.getHeight() / 2 >= th) {
            cur = scale(cur, cur.getWidth() / 2, cur.getHeight() / 2, type);
        }
        if (cur.getWidth() != tw || cur.getHeight() != th) cur = scale(cur, tw, th, type);
        return cur;
    }

    private static BufferedImage scale(BufferedImage src, int w, int h, int type) {
        BufferedImage out = new BufferedImage(w, h, type);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    // --- EXIF orientation (phone photos are often stored sideways with a "rotate me" tag) ---

    static int exifOrientation(byte[] b) {
        int i = 2;
        while (i + 4 < b.length) {
            if ((b[i] & 0xFF) != 0xFF) return 1;
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
                continue;
            }
            if (marker == 0xDA || marker == 0xD9) return 1;
            int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            if (marker == 0xE1 && i + 10 < b.length && b[i + 4] == 'E' && b[i + 5] == 'x' && b[i + 6] == 'i' && b[i + 7] == 'f') {
                return tiffOrientation(b, i + 10, Math.min(b.length, i + 2 + len));
            }
            i += 2 + len;
        }
        return 1;
    }

    private static int tiffOrientation(byte[] b, int t, int end) {
        if (t + 8 > end) return 1;
        boolean le = b[t] == 'I' && b[t + 1] == 'I';
        long ifdOffset = u32(b, t + 4, le);
        if (ifdOffset < 0 || ifdOffset > end) return 1;
        int ifd = t + (int) ifdOffset;
        if (ifd + 2 > end) return 1;
        int n = u16(b, ifd, le);
        for (int k = 0; k < n; k++) {
            int e = ifd + 2 + k * 12;
            if (e + 12 > end) break;
            if (u16(b, e, le) == 0x0112) return u16(b, e + 8, le);
        }
        return 1;
    }

    private static int u16(byte[] b, int i, boolean le) {
        int a = b[i] & 0xFF, c = b[i + 1] & 0xFF;
        return le ? (c << 8) | a : (a << 8) | c;
    }

    private static long u32(byte[] b, int i, boolean le) {
        long v = 0;
        for (int k = 0; k < 4; k++) {
            int byteVal = b[i + (le ? 3 - k : k)] & 0xFF;
            v = (v << 8) | byteVal;
        }
        return v;
    }

    private static BufferedImage applyOrientation(BufferedImage img, int o) {
        int w = img.getWidth(), h = img.getHeight();
        boolean swap = o >= 5;
        AffineTransform at = switch (o) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(img, at, null);
        g.dispose();
        return out;
    }
}
