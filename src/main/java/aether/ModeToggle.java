package aether;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

/**
 * The light / dark switch: two pill pictures lying over each other, "Dark Mode" to the left and "Light Mode" to the
 * right. The one in use is in front; the end of the other, with its mascot, sticks out from behind it. A click swaps
 * them and changes the mode.
 */
final class ModeToggle extends JButton {
    private static final BufferedImage DARK = load("/ui/mode-dark.png"), LIGHT = load("/ui/mode-light.png");
    private static final float RATIO = 166f / 676f;            // height / width of the pictures
    private static final float PEEK = 0.21f;                   // how much of the back pill shows, of a pill's width
    private static final int EDGE = 3;                         // room around the pills for shadow and glow
    private static final int SWAP_MS = 340;

    private final int height;
    private final Fx.Anim hover = new Fx.Anim(this, 0, 14f);
    private final Cache darkCache = new Cache(DARK), lightCache = new Cache(LIGHT);
    private final java.util.function.BooleanSupplier keyboardFocus = Widgets.keyboardFocus(this);
    private float position;                                    // 0 = the dark pill is in front, 1 = the light one
    private Timer swap;

    ModeToggle(App app, int width, int height) {
        this.height = height;
        position = Theme.isDark() ? 0 : 1;
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRequestFocusEnabled(false);                         // Tab reaches it, a click does not leave a ring
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setPreferredSize(new Dimension(width, height));
        setMaximumSize(new Dimension(width, height));
        getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
        addActionListener(e -> {
            java.awt.Point from = Wave.origin(this);
            javax.swing.SwingUtilities.invokeLater(() -> app.switchLook(Theme.lookId(), !Theme.isDark(), from));
        });
        Theme.onChange(this, this::follow);
    }

    int fullHeight() {
        return height;
    }

    /** The mode may have changed, here or elsewhere: bring its pill to the front. */
    private void follow() {
        String does = Theme.isDark() ? "Switch to light mode" : "Switch to dark mode";
        setToolTipText(does);
        getAccessibleContext().setAccessibleName(does);
        float from = position, to = Theme.isDark() ? 0 : 1;
        if (swap != null) swap.stop();
        if (from == to) return;
        if (!Fx.enabled() || !isShowing()) {
            position = to;
            return;
        }
        long[] start = {0};
        swap = new Timer(10, null);
        swap.addActionListener(e -> {
            if (start[0] == 0) start[0] = System.nanoTime();   // from the first frame that can be seen
            float t = Math.min(1, (System.nanoTime() - start[0]) / (SWAP_MS * 1_000_000f));
            float eased = t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
            position = from + (to - from) * eased;
            repaint();
            if (t >= 1) swap.stop();
        });
        swap.start();
    }

    private static BufferedImage load(String path) {
        try (InputStream in = ModeToggle.class.getResourceAsStream(path)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = Widgets.smooth(g);
        int w = getWidth(), h = getHeight();
        float pillW = (w - 2 * EDGE) / (1 + PEEK);
        float pillH = Math.min(h - 2 * EDGE, pillW * RATIO);
        pillW = Math.min(pillW, pillH / RATIO);
        float y = (h - pillH) / 2f;
        float left = (w - pillW * (1 + PEEK)) / 2f, right = w - left - pillW;
        // half way through a swap both draw back to their own side, so that one can pass the other
        float apart = (float) Math.sin(Math.PI * position);
        float out = 2 * hover.get();                            // the back one comes out a little on hover
        float darkFront = 1 - position, lightFront = position;
        float width = pillW, tall = pillH;
        Runnable dark = () -> pill(g2, darkCache, left - out * lightFront, y, width, tall, darkFront, apart, false);
        Runnable light = () -> pill(g2, lightCache, right + out * darkFront, y, width, tall, lightFront, apart, true);
        float darkOnTop = Math.max(0, Math.min(1, (0.62f - position) / 0.24f));   // hands over around the middle
        if (darkOnTop < 1) {
            dark.run();
            light.run();
        }
        if (darkOnTop > 0) {
            if (darkOnTop >= 1) light.run();
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, darkOnTop));
            dark.run();
        }
        if (keyboardFocus.getAsBoolean()) {
            g2.setComposite(AlphaComposite.SrcOver);
            g2.setColor(Theme.blue());
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new RoundRectangle2D.Float(0.75f, 0.75f, w - 1.5f, h - 1.5f, h, h));
        }
        g2.dispose();
    }

    /**
     * One pill. The one behind is a little smaller; the one in front casts a shadow (dark) or a glow (light) on it.
     *
     * @param front 1 when this pill is in front, 0 when it is behind
     * @param apart how far the two are pulled apart in the middle of a swap, 0 to 1
     */
    private void pill(Graphics2D g, Cache picture, float x, float y, float w, float h, float front, float apart,
                      boolean light) {
        Graphics2D g2 = (Graphics2D) g.create();           // keeps the transparency it was given
        float scale = (0.9f + 0.1f * front) * (1 - 0.14f * apart);
        float anchorX = light ? x + w : x;                  // the outer end stays where it is
        g2.translate(anchorX, y + h / 2);
        g2.scale(scale, scale);
        g2.translate(-anchorX, -(y + h / 2));
        if (front > 0.5f) {
            for (int i = 4; i > 0; i--) {
                g2.setColor(Fx.alpha(light ? new java.awt.Color(0xFFF1B0) : java.awt.Color.BLACK,
                        (light ? 0.13f : 0.09f) * front));
                g2.fill(new RoundRectangle2D.Float(x - i, y - i + (light ? 0 : 1), w + 2 * i, h + 2 * i, h + 2 * i, h + 2 * i));
            }
        }
        picture.draw(g2, getGraphicsConfiguration().getDefaultTransform().getScaleX(), x, y, w, h);
        g2.dispose();
    }

    /** A picture scaled once to the size it has on screen (in real pixels), so that it stays sharp. */
    private static final class Cache {
        private final BufferedImage source;
        private BufferedImage scaled;

        Cache(BufferedImage source) {
            this.source = source;
        }

        /** {@code unit} is the number of screen pixels in one unit of the window. */
        void draw(Graphics2D g, double unit, float x, float y, float w, float h) {
            if (source == null) return;
            int pw = Math.max(1, (int) Math.round(w * unit)), ph = Math.max(1, (int) Math.round(h * unit));
            if (scaled == null || Math.abs(scaled.getWidth() - pw) > 6) scaled = resize(source, pw, ph);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.translate(x, y);
            g2.scale(w / scaled.getWidth(), h / scaled.getHeight());
            g2.drawImage(scaled, 0, 0, null);
            g2.dispose();
        }

        /** Shrinks by halves first: one big step would leave jagged edges and broken lines. */
        private static BufferedImage resize(BufferedImage from, int w, int h) {
            BufferedImage img = from;
            while (true) {
                int nw = Math.max(w, img.getWidth() / 2), nh = Math.max(h, img.getHeight() / 2);
                if (img.getWidth() < w) {
                    nw = w;
                    nh = h;
                }
                BufferedImage next = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = next.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(img, 0, 0, nw, nh, null);
                g.dispose();
                img = next;
                if (nw == w && nh == h) return img;
            }
        }
    }
}
