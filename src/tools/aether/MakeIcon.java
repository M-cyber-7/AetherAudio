package aether;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Build helper (not part of the app): writes the logo, drawn by {@link Logo}, as a Windows .ico file for the .exe
 * made by build-exe.bat. Each size is stored as a PNG inside the .ico (allowed since Windows Vista).
 * Usage: java -cp "build\classes;build\tools" aether.MakeIcon out.ico
 */
public final class MakeIcon {
    private MakeIcon() {}

    public static void main(String[] args) throws IOException {
        List<BufferedImage> images = Logo.images();
        List<byte[]> pngs = new ArrayList<>();
        for (BufferedImage img : images) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            ImageIO.write(img, "png", b);
            pngs.add(b.toByteArray());
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(args[0]))) {
            // header: reserved, type 1 (icon), image count - all little-endian
            le16(out, 0);
            le16(out, 1);
            le16(out, images.size());
            int offset = 6 + 16 * images.size();
            for (int i = 0; i < images.size(); i++) {
                int s = images.get(i).getWidth();
                out.writeByte(s >= 256 ? 0 : s);          // width (0 means 256)
                out.writeByte(s >= 256 ? 0 : s);          // height
                out.writeByte(0);                         // no palette
                out.writeByte(0);                         // reserved
                le16(out, 1);                             // colour planes
                le16(out, 32);                            // bits per pixel
                le32(out, pngs.get(i).length);
                le32(out, offset);
                offset += pngs.get(i).length;
            }
            for (byte[] png : pngs) out.write(png);
        }
    }

    private static void le16(DataOutputStream o, int v) throws IOException {
        o.writeByte(v);
        o.writeByte(v >> 8);
    }

    private static void le32(DataOutputStream o, int v) throws IOException {
        le16(o, v);
        le16(o, v >> 16);
    }
}
