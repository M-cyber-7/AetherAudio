package aether;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AWTEvent;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.function.BooleanSupplier;

/**
 * Changes the look of the window while it stays open: a picture of the old look is laid over the window, the change
 * (theme, mode or size) is made underneath, and a circle opens from where the user clicked, with a wave along its
 * edge, until the new look fills the window.
 *
 * Everything here is measured in screen pixels, so that it stays put when the interface size is what changes.
 */
final class Wave extends JComponent {
    private static final int MILLIS = 560;
    private static Wave current;

    private final JFrame frame;
    private final BufferedImage old;          // the window as it was
    private final Color oldBackground;        // for where the window has grown since
    private final Point from;                 // where the wave starts
    private Timer timer;
    private float progress;                   // 0..1

    private Wave(JFrame frame, Point from) {
        this.frame = frame;
        this.from = from;
        setOpaque(false);
        oldBackground = new Color(Theme.BG.getRGB());         // the value now, not the one that follows the theme
        // the layered pane holds the title bar as well as the page; the glass pane would start below the title bar
        JLayeredPane pane = frame.getLayeredPane();
        double s = scale(frame);
        old = frame.getGraphicsConfiguration().createCompatibleImage(
                Math.max(1, (int) Math.round(pane.getWidth() * s)), Math.max(1, (int) Math.round(pane.getHeight() * s)));
        Graphics2D g = old.createGraphics();
        g.setColor(oldBackground);
        g.fillRect(0, 0, old.getWidth(), old.getHeight());
        g.scale(s, s);
        pane.paint(g);
        g.dispose();
    }

    private static double scale(Window w) {
        return w.getGraphicsConfiguration().getDefaultTransform().getScaleX();
    }

    /** Where the click being handled was, as a place in {@code c}'s window; the middle of {@code c} without a click. */
    static Point origin(Component c) {
        Window w = SwingUtilities.getWindowAncestor(c);
        if (!(w instanceof JFrame)) return new Point();
        JLayeredPane pane = ((JFrame) w).getLayeredPane();
        AWTEvent e = EventQueue.getCurrentEvent();
        Point p = e instanceof MouseEvent
                ? SwingUtilities.convertPoint(((MouseEvent) e).getComponent(), ((MouseEvent) e).getPoint(), pane)
                : SwingUtilities.convertPoint(c, c.getWidth() / 2, c.getHeight() / 2, pane);
        double s = scale(w);
        return new Point((int) Math.round(p.x * s), (int) Math.round(p.y * s));
    }

    /**
     * Makes {@code change} and shows it spreading from {@code from} (see {@link #origin}). Returns what the change
     * returned; when that is false nothing is shown. With animations off the change is simply made.
     */
    static boolean reveal(JFrame frame, Point from, BooleanSupplier change) {
        if (current != null) current.finish();
        if (!Fx.enabled() || !frame.isShowing()) return change.getAsBoolean();
        Wave wave = new Wave(frame, from);
        wave.cover();
        boolean changed = false;
        try {
            changed = change.getAsBoolean();
        } finally {
            if (!changed) wave.finish();
        }
        if (changed) SwingUtilities.invokeLater(wave::open);      // once what the change queued has been done
        return changed;
    }

    private void cover() {
        current = this;
        frame.getLayeredPane().add(this, Integer.valueOf(JLayeredPane.DRAG_LAYER + 50));      // above everything
        fit();
    }

    private void fit() {
        JLayeredPane pane = frame.getLayeredPane();
        setBounds(0, 0, pane.getWidth(), pane.getHeight());
    }

    private void open() {
        if (current != this) return;
        fit();                                        // a change of size changes the window in the new units
        long start = System.nanoTime();
        timer = new Timer(10, e -> {
            progress = Math.min(1, (System.nanoTime() - start) / (MILLIS * 1_000_000f));
            if (progress >= 1) finish();
            else repaint();
        });
        timer.start();
    }

    private void finish() {
        if (timer != null) timer.stop();
        if (current == this) current = null;
        JLayeredPane pane = frame.getLayeredPane();
        pane.remove(this);
        pane.repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        double s = g2.getTransform().getScaleX();
        g2.scale(1 / s, 1 / s);                                  // from here on one unit is one screen pixel
        double w = getWidth() * s, h = getHeight() * s;
        double far = Math.hypot(Math.max(from.x, w - from.x), Math.max(from.y, h - from.y));
        double eased = 1 - Math.pow(1 - progress, 2.4);
        double soft = 34 * s;                                    // width of the edge where old turns into new
        double r = eased * (far + soft);

        Area all = new Area(new Rectangle2D.Double(0, 0, w, h));
        Area outside = (Area) all.clone();
        outside.subtract(circle(r));
        before(g2, outside, 1f, w, h);
        int steps = 6;
        for (int i = 0; i < steps; i++) {                        // fade the edge from old to new
            Area band = circle(r - soft * i / steps);
            band.subtract(circle(r - soft * (i + 1) / steps));
            band.intersect(all);
            before(g2, band, 1 - (i + 1f) / (steps + 1), w, h);
        }

        if (progress > 0) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float fade = 1 - progress * progress;
            ring(g2, r, 30 * s, 0.14f * fade, Theme.ACCENT);     // the crest of the wave
            ring(g2, r, 13 * s, 0.26f * fade, Theme.ACCENT);
            ring(g2, r, 3 * s, 0.85f * fade, Theme.ACCENT);
            ring(g2, r * 0.84, 9 * s, 0.16f * fade, Theme.blue());   // and a smaller one following it
            ring(g2, r * 0.84, 2 * s, 0.45f * fade, Theme.blue());
        }
        g2.dispose();
    }

    private void before(Graphics2D g, Area where, float alpha, double w, double h) {
        if (where.isEmpty()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        g2.clip(where);
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        if (w > old.getWidth() || h > old.getHeight()) {
            g2.setColor(oldBackground);
            g2.fill(new Rectangle2D.Double(0, 0, w, h));
        }
        g2.drawImage(old, 0, 0, null);
        g2.dispose();
    }

    private Area circle(double r) {
        double d = Math.max(0, r) * 2;
        return new Area(new Ellipse2D.Double(from.x - d / 2, from.y - d / 2, d, d));
    }

    private void ring(Graphics2D g, double r, double width, float alpha, Color color) {
        if (r <= 0 || alpha <= 0) return;
        g.setColor(Fx.alpha(color, alpha));
        g.setStroke(new BasicStroke((float) width));
        g.draw(new Ellipse2D.Double(from.x - r, from.y - r, 2 * r, 2 * r));
    }
}
