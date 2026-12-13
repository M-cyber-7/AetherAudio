package aether;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * What lies behind every page and the sidebar: soft washes of the theme's colours and a few small parts of the
 * decoration style drifting slowly, so that empty space is not a flat sheet.
 *
 * It is built to cost next to nothing: the washes are drawn once, small, and stretched; and when the parts move only
 * the few pixels around each one are painted again, not the window.
 */
final class Backdrop extends JPanel {
    private static final int PARTS = 24, SHRINK = 8;

    private final JComponent sidebar;
    private final float[] x = new float[PARTS], y = new float[PARTS], speed = new float[PARTS],
            size = new float[PARTS], phase = new float[PARTS];
    private final float[] drawnX = new float[PARTS], drawnY = new float[PARTS];
    private BufferedImage wash;
    private float time, waited;

    Backdrop(JComponent sidebar) {
        super(new BorderLayout());
        this.sidebar = sidebar;
        sidebar.setOpaque(false);
        Random random = new Random(5);
        for (int i = 0; i < PARTS; i++) {
            x[i] = (i + random.nextFloat()) / PARTS;              // spread across the width
            y[i] = random.nextFloat();
            speed[i] = 4 + random.nextFloat() * 7;                // units a second: barely moving
            size[i] = 2.2f + random.nextFloat() * 3.4f;
            phase[i] = random.nextFloat() * 6.28f;
        }
        Theme.onChange(this, () -> wash = null);
        Fx.ambient(this, this::drift);
    }

    /** Moves the parts a little and paints just the places that changed. */
    private boolean drift(float dt) {
        waited += dt;
        if (waited < 0.075f || !Decor.hasParticles()) return false;
        float step = waited;
        waited = 0;
        time += step;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return false;
        for (int i = 0; i < PARTS; i++) {
            y[i] += Decor.drift() * speed[i] * step / h;
            if (y[i] < -0.05f) y[i] = 1.05f;
            if (y[i] > 1.05f) y[i] = -0.05f;
        }
        for (int i = 0; i < PARTS; i++) {
            float nx = px(i, w), ny = y[i] * h;
            Rectangle area = around(drawnX[i], drawnY[i]);
            area.add(around(nx, ny));
            paintImmediately(area);
        }
        return false;                                             // nothing else needs painting
    }

    private float px(int i, int w) {
        return x[i] * w + (float) Math.sin(time * 0.35f + phase[i]) * 9;
    }

    private static Rectangle around(float cx, float cy) {
        return new Rectangle(Math.round(cx) - 18, Math.round(cy) - 36, 36, 54);      // room for a falling streak
    }

    private BufferedImage wash(int w, int h) {
        int sw = Math.max(2, w / SHRINK), sh = Math.max(2, h / SHRINK);
        if (wash != null && wash.getWidth() == sw && wash.getHeight() == sh) return wash;
        wash = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = wash.createGraphics();
        boolean dark = Theme.isDark();
        glow(g, sw * 0.96f, sh * 0.02f, sw * 0.62f, Theme.ACCENT_HI, dark ? 0.30f : 0.20f);
        glow(g, sw * 0.72f, sh * 1.08f, sw * 0.52f, Theme.ACCENT, dark ? 0.10f : 0.34f);
        glow(g, sw * 0.02f, sh * 1.02f, sw * 0.42f, Theme.BLUE, dark ? 0.20f : 0.18f);
        glow(g, sw * 0.40f, sh * 0.44f, sw * 0.40f, Theme.ACCENT_HI, dark ? 0.08f : 0.05f);
        g.dispose();
        return wash;
    }

    private static void glow(Graphics2D g, float cx, float cy, float r, Color c, float strength) {
        g.setPaint(new RadialGradientPaint(cx, cy, Math.max(1, r), new float[]{0f, 0.55f, 1f},
                new Color[]{Fx.alpha(c, strength), Fx.alpha(c, strength * 0.4f), Fx.alpha(c, 0)}));
        g.fillRect(0, 0, 4096, 4096);             // the picture cuts it to its size
    }

    @Override
    protected void paintComponent(Graphics g) {
        int w = getWidth(), h = getHeight();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        g2.setColor(Theme.SIDEBAR);
        g2.fillRect(sidebar.getX(), sidebar.getY(), sidebar.getWidth(), sidebar.getHeight());
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(wash(w, h), 0, 0, w, h, null);
        if (Fx.enabled() && Decor.hasParticles()) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float strength = Theme.isDark() ? 0.42f : 0.55f;
            Rectangle clip = g2.getClipBounds();
            for (int i = 0; i < PARTS; i++) {
                float cx = px(i, w), cy = y[i] * h;
                drawnX[i] = cx;
                drawnY[i] = cy;
                if (clip != null && !clip.intersects(around(cx, cy))) continue;
                float twinkle = 0.7f + 0.3f * (float) Math.sin(time * 1.2f + phase[i] * 2);
                float turn = phase[i] + time * (i % 2 == 0 ? 0.5f : -0.5f);
                Decor.particle(g2, i, cx, cy, size[i], turn, 0.5f, Fx.alpha(Fx.particleColor(i), strength * twinkle), strength);
            }
        }
        g2.dispose();
    }
}
