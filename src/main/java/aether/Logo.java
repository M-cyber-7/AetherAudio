package aether;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * The app's face: a rounded tile fading from ink to blue, two white oval eyes and a lime tuft of hair.
 * Drawn as vectors, so it is sharp at every size. The colours are the same in the light and the dark theme.
 */
final class Logo {
    private Logo() {}

    private static final Color INK = new Color(0x0B0D12);
    private static final Color NAVY = new Color(0x13296B);
    private static final Color BLUE = new Color(0x4F7BEA);
    private static final Color LIME = new Color(0xCEF058);

    private static List<BufferedImage> images;

    /** The window and taskbar icons. */
    static List<BufferedImage> images() {
        if (images != null) return images;
        List<BufferedImage> list = new ArrayList<>();
        for (int s : new int[]{16, 24, 32, 48, 64, 128, 256}) {
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            paint(g, 0, 0, s);
            g.dispose();
            list.add(img);
        }
        images = list;
        return list;
    }

    /** The mark as a Swing icon (used in the sidebar). */
    static Icon icon(int size) {
        return new Icon() {
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                paint(g2, x, y, size);
                g2.dispose();
            }
        };
    }

    static void paint(Graphics2D target, float x, float y, float size) {
        Graphics2D g = (Graphics2D) target.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / 100.0, size / 100.0);                   // everything below is drawn on a 100 x 100 tile

        Path2D tile = squircle();
        g.setPaint(new LinearGradientPaint(0, 0, 0, 100, new float[]{0f, 0.40f, 0.76f, 1f},
                new Color[]{INK, new Color(0x0C1738), new Color(0x1E449F), BLUE}));
        g.fill(tile);
        // fill, not clip: clipping would leave jagged corners
        g.setPaint(new RadialGradientPaint(new Point2D.Float(50, 106), 56, new float[]{0f, 1f},
                new Color[]{new Color(255, 255, 255, 120), new Color(255, 255, 255, 0)}));
        g.fill(tile);

        eye(g, 33);
        eye(g, 67);

        g.setPaint(new LinearGradientPaint(0, 4, 0, 45, new float[]{0f, 1f},
                new Color[]{new Color(0xE6FA9E), LIME}));
        g.fill(hair());
        g.dispose();
    }

    private static void eye(Graphics2D g, float cx) {
        g.setPaint(new LinearGradientPaint(0, 48, 0, 82, new float[]{0f, 0.55f, 1f},
                new Color[]{Color.WHITE, Color.WHITE, new Color(0xD2DCF2)}));
        g.fill(new Ellipse2D.Float(cx - 11.5f, 49, 23, 32));
    }

    /** A square with continuously rounded corners. */
    private static Path2D squircle() {
        Path2D p = new Path2D.Float();
        p.moveTo(32, 0);
        p.lineTo(68, 0);
        p.curveTo(92, 0, 100, 8, 100, 32);
        p.lineTo(100, 68);
        p.curveTo(100, 92, 92, 100, 68, 100);
        p.lineTo(32, 100);
        p.curveTo(8, 100, 0, 92, 0, 68);
        p.lineTo(0, 32);
        p.curveTo(0, 8, 8, 0, 32, 0);
        p.closePath();
        return p;
    }

    /** One soft side-swept tuft that sits above the eyes, with the dark of the tile around it. */
    private static Path2D hair() {
        Path2D p = new Path2D.Float();
        p.moveTo(14, 45);
        p.curveTo(9, 24, 25, 10, 48, 11);                      // up over the left of the head
        p.curveTo(62, 11, 73, 10, 82, 4);                      // the flick on top
        p.curveTo(82, 9, 80, 13, 77, 15);
        p.curveTo(88, 20, 92, 31, 88, 45);                     // down the right side
        p.curveTo(83, 37, 75, 33, 69, 28);                     // the parting
        p.curveTo(59, 40, 39, 46, 23, 41);                     // the long sweep
        p.curveTo(19, 41, 16, 43, 14, 45);
        p.closePath();
        return p;
    }
}
