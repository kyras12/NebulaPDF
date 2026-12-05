import javax.imageio.ImageIO;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Writes the NebulaPDF logo as a Windows .ico file (used for NebulaPDF.exe).
 * Run with the app's classes on the class path: java -cp build\classes tools\MakeIcon.java out.ico
 */
public class MakeIcon {
    public static void main(String[] args) throws Exception {
        Method m = Class.forName("nebulapdf.Icons").getDeclaredMethod("appImages");
        m.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Image> images = (List<Image>) m.invoke(null);

        Set<Integer> wanted = Set.of(16, 20, 24, 32, 40, 48, 64, 128, 256);
        List<BufferedImage> icons = new ArrayList<>();
        for (Image im : images) {
            if (im instanceof BufferedImage b && b.getWidth() == b.getHeight() && wanted.contains(b.getWidth())) icons.add(b);
        }
        // The 256 px picture is stored as PNG (smaller); the others as classic bitmaps, which every
        // Windows program can read.
        List<byte[]> pngs = new ArrayList<>();
        for (BufferedImage b : icons) {
            if (b.getWidth() >= 256) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ImageIO.write(b, "png", bytes);
                pngs.add(bytes.toByteArray());
            } else {
                pngs.add(bitmap(b));
            }
        }

        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(new File(args[0])))) {
            // ICONDIR
            le16(out, 0);
            le16(out, 1);
            le16(out, icons.size());
            int offset = 6 + 16 * icons.size();
            // ICONDIRENTRY for each size; the pictures are stored as PNG
            for (int i = 0; i < icons.size(); i++) {
                int s = icons.get(i).getWidth();
                out.writeByte(s >= 256 ? 0 : s);
                out.writeByte(s >= 256 ? 0 : s);
                out.writeByte(0);
                out.writeByte(0);
                le16(out, 1);
                le16(out, 32);
                le32(out, pngs.get(i).length);
                le32(out, offset);
                offset += pngs.get(i).length;
            }
            for (byte[] png : pngs) out.write(png);
        }
        System.out.println("Icon written with " + icons.size() + " sizes: " + args[0]);
    }

    /** A 32-bit icon bitmap: header, BGRA pixels bottom-up, then an empty transparency mask. */
    private static byte[] bitmap(BufferedImage b) throws Exception {
        int w = b.getWidth(), h = b.getHeight();
        int maskRow = ((w + 31) / 32) * 4;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        le32(out, 40);
        le32(out, w);
        le32(out, h * 2);
        le16(out, 1);
        le16(out, 32);
        le32(out, 0);
        le32(out, w * h * 4 + maskRow * h);
        le32(out, 0);
        le32(out, 0);
        le32(out, 0);
        le32(out, 0);
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                int argb = b.getRGB(x, y);
                out.writeByte(argb & 0xFF);
                out.writeByte((argb >> 8) & 0xFF);
                out.writeByte((argb >> 16) & 0xFF);
                out.writeByte((argb >>> 24) & 0xFF);
            }
        }
        out.write(new byte[maskRow * h]);
        out.flush();
        return bytes.toByteArray();
    }

    private static void le16(DataOutputStream out, int v) throws Exception {
        out.writeByte(v & 0xFF);
        out.writeByte((v >> 8) & 0xFF);
    }

    private static void le32(DataOutputStream out, int v) throws Exception {
        le16(out, v & 0xFFFF);
        le16(out, (v >> 16) & 0xFFFF);
    }
}
