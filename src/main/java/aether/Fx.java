package aether;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * All the motion in the app, kept cheap on purpose. Two shared timers: a fast one that only runs while something is
 * easing towards a new value, and a 25 fps one for ambient effects, which skips anything that is hidden, in a window
 * without focus, or switched off in Settings. No threads, no libraries, no images.
 */
final class Fx {
    /** One step of an animation. Return value: ambient = "repaint me", easing = "keep going". */
    interface Tick {
        boolean tick(float seconds);
    }

    private static final class Ambient {
        final Tick tick;
        final BooleanSupplier evenUnfocused;

        Ambient(Tick tick, BooleanSupplier evenUnfocused) {
            this.tick = tick;
            this.evenUnfocused = evenUnfocused;
        }
    }

    private static final boolean ALWAYS = Boolean.getBoolean("aether.fx.always");   // for testing without focus
    private static boolean enabled = true;
    private static final Set<Tick> easing = new LinkedHashSet<>();
    private static final Map<JComponent, Ambient> ambient = new LinkedHashMap<>();
    private static final Timer FAST = new Timer(15, e -> stepFast());
    private static final Timer SLOW = new Timer(40, e -> stepSlow());
    private static long fastLast, slowLast;

    private Fx() {}

    static boolean enabled() {
        return enabled;
    }

    static void setEnabled(boolean on) {
        enabled = on;
    }

    // ================================================================== timers
    private static float elapsed(long last, long now) {
        return Math.min(0.05f, (now - last) / 1e9f);     // never jump after a stall
    }

    /** One frame of the fast timer: advances every running ease or burst; stops the timer when none is left. */
    private static void stepFast() {
        long now = System.nanoTime();
        float dt = elapsed(fastLast, now);
        fastLast = now;
        for (Tick t : new ArrayList<>(easing)) {
            if (easing.contains(t) && !t.tick(dt)) easing.remove(t);
        }
        if (easing.isEmpty()) FAST.stop();
    }

    /** Adds an ease or burst to the fast timer, starting it if needed. */
    private static void start(Tick t) {
        easing.add(t);
        if (!FAST.isRunning()) {
            fastLast = System.nanoTime();
            FAST.start();
        }
    }

    /** One frame of the slow timer: moves the background animations of visible, focused windows. */
    private static void stepSlow() {
        long now = System.nanoTime();
        float dt = elapsed(slowLast, now);
        slowLast = now;
        if (!enabled) return;
        for (Map.Entry<JComponent, Ambient> e : new ArrayList<>(ambient.entrySet())) {
            JComponent c = e.getKey();
            if (!c.isShowing()) continue;
            Window w = SwingUtilities.getWindowAncestor(c);
            if (!ALWAYS && (w == null || !w.isActive()) && !e.getValue().evenUnfocused.getAsBoolean()) continue;
            if (e.getValue().tick.tick(dt)) c.repaint();
        }
    }

    /** Runs {@code tick} about 25 times a second while {@code c} is on screen. Unregisters itself with the window. */
    static void ambient(JComponent c, Tick tick) {
        ambient(c, tick, () -> false);
    }

    /**
     * Registers a slow background animation for {@code c} while it is on screen. {@code evenUnfocused}
     * says when it should keep moving although the window is not active (for example while music plays).
     */
    static void ambient(JComponent c, Tick tick, BooleanSupplier evenUnfocused) {
        Ambient a = new Ambient(tick, evenUnfocused);
        Runnable sync = () -> {
            if (c.isDisplayable()) {
                ambient.put(c, a);
                if (!SLOW.isRunning()) {
                    slowLast = System.nanoTime();
                    SLOW.start();
                }
            } else {
                ambient.remove(c);
                if (ambient.isEmpty()) SLOW.stop();
            }
        };
        c.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) sync.run();
        });
        sync.run();
    }

    // ================================================================== easing value
    /** A number that glides towards its target; repaints the owner while it moves. */
    static final class Anim implements Tick {
        private final Component owner;
        private final float speed;
        private float value;
        private float target;
        private float epsilon = 0.004f;
        private Runnable onStep;
        private Runnable onDone;

        Anim(Component owner, float initial, float speed) {
            this.owner = owner;
            this.speed = speed;
            value = target = initial;
        }

        Anim epsilon(float e) {
            epsilon = e;
            return this;
        }

        Anim onStep(Runnable r) {
            onStep = r;
            return this;
        }

        float get() {
            return value;
        }

        boolean running() {
            return easing.contains(this);
        }

        void snap(float v) {
            easing.remove(this);
            value = target = v;
            changed();
        }

        void to(float t) {
            to(t, null);
        }

        void to(float t, Runnable done) {
            target = t;
            onDone = done;
            if (!enabled || !owner.isShowing() || value == t) {
                value = t;
                changed();
                finish();
            } else {
                start(this);
            }
        }

        private void changed() {
            if (onStep != null) onStep.run();
            owner.repaint();
        }

        private void finish() {
            Runnable r = onDone;
            onDone = null;
            if (r != null) r.run();
        }

        @Override
        public boolean tick(float dt) {
            value += (target - value) * (float) (1 - Math.exp(-speed * dt));
            boolean more = Math.abs(target - value) > epsilon;
            if (!more) value = target;
            changed();
            if (!more) finish();
            return more;
        }
    }

    // ================================================================== ambient particles
    private static Color particleColor(int i) {
        Color c;
        switch (i % 4) {
            case 0: c = Theme.blue(); break;
            case 1: c = Theme.stemColor("drums"); break;
            case 2: c = Theme.ACCENT; break;
            default: c = Theme.stemColor("vocals");
        }
        return Theme.isDark() ? c : Theme.mix(c, Theme.NAVY, 0.22);      // pastels need more weight on light paper
    }

    static Color alpha(Color c, float a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, Math.round(a * 255))));
    }

    /** Slowly rising cogs, nuts, rivets and puffs of steam. Positions are fractions of the area, so resizing costs nothing. */
    static final class Field {
        private final Random random = new Random(11);
        private final float[] x, y, speed, size, phase;
        private float time;

        Field(int count) {
            x = new float[count];
            y = new float[count];
            speed = new float[count];
            size = new float[count];
            phase = new float[count];
            for (int i = 0; i < count; i++) {
                x[i] = random.nextFloat();
                y[i] = random.nextFloat();
                speed[i] = 6 + random.nextFloat() * 14;
                size[i] = 2.5f + random.nextFloat() * 4.5f;
                phase[i] = random.nextFloat() * 6.28f;
            }
        }

        /** {@code pull} above zero draws everything into the middle (used while files are dragged over). */
        void step(float dt, int height, float pull) {
            time += dt;
            for (int i = 0; i < x.length; i++) {
                if (pull > 0) {
                    x[i] += (0.5f - x[i]) * pull * dt;
                    y[i] += (0.5f - y[i]) * pull * dt;
                    if (Math.abs(x[i] - 0.5f) < 0.06f && Math.abs(y[i] - 0.5f) < 0.12f) {
                        x[i] = random.nextBoolean() ? 0f : 1f;
                        y[i] = random.nextFloat();
                    }
                } else {
                    y[i] -= speed[i] * dt / Math.max(height, 1);
                    if (y[i] < -0.12f) {
                        y[i] = 1.12f;
                        x[i] = random.nextFloat();
                    }
                }
            }
        }

        void paint(Graphics2D g, int w, int h, float strength) {
            if (!enabled) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            for (int i = 0; i < x.length; i++) {
                float px = x[i] * w + (float) Math.sin(time * 0.8f + phase[i]) * 7;
                float py = y[i] * h;
                float s = size[i];
                float twinkle = 0.7f + 0.3f * (float) Math.sin(time * 1.7f + phase[i] * 2);
                Color c = alpha(particleColor(i), strength * twinkle);
                float turn = phase[i] + time * (i % 2 == 0 ? 0.9f : -0.9f);
                switch (i % 5) {
                    case 0:
                        Gears.gear(g2, px, py, s + 3.5f, 8, turn, c);
                        break;
                    case 1:                                          // steam: swells and thins as it climbs
                        float climb = Math.max(0, Math.min(1, 1 - y[i]));
                        float puff = s * (1.3f + 1.6f * climb);
                        g2.setColor(alpha(Theme.isDark() ? Color.WHITE : Theme.NAVY, strength * (0.20f - 0.13f * climb)));
                        Path2D cloud = new Path2D.Float(Path2D.WIND_NON_ZERO);    // one shape, so no dark overlaps
                        cloud.append(new Ellipse2D.Float(px - puff, py - puff * 0.55f, 1.2f * puff, 1.2f * puff), false);
                        cloud.append(new Ellipse2D.Float(px - puff * 0.45f, py - puff, 1.4f * puff, 1.4f * puff), false);
                        cloud.append(new Ellipse2D.Float(px + puff * 0.25f, py - puff * 0.45f, 1.1f * puff, 1.1f * puff), false);
                        g2.fill(cloud);
                        break;
                    case 2:
                        Gears.nut(g2, px, py, s + 1, turn * 0.6f, c);
                        break;
                    case 3:
                        Gears.rivet(g2, px, py, s * 0.55f, c);
                        break;
                    default:
                        Gears.gear(g2, px, py, s + 1.5f, 6, -turn, c);
                }
            }
            g2.dispose();
        }
    }

    // ================================================================== bursts + confetti
    /** A small pop of particles around a point of {@code anchor}. */
    static void pop(Component anchor, int x, int y, Color color) {
        Window w = SwingUtilities.getWindowAncestor(anchor);
        if (!enabled || !(w instanceof JFrame) || !anchor.isShowing()) return;
        JLayeredPane pane = ((JFrame) w).getLayeredPane();
        Point at = SwingUtilities.convertPoint(anchor, x, y, pane);
        Burst b = new Burst(14, 0.6f, 150);
        b.setBounds(at.x - 70, at.y - 70, 140, 140);
        for (int i = 0; i < b.n; i++) {
            double angle = i * 2 * Math.PI / b.n + b.random.nextDouble() * 0.4;
            double v = 70 + b.random.nextDouble() * 70;
            b.put(i, 70, 70, (float) (Math.cos(angle) * v), (float) (Math.sin(angle) * v), 3 + b.random.nextFloat() * 4,
                    i % 3 == 0 ? Theme.ACCENT : color);
        }
        launch(pane, b);
    }

    /** Confetti from both lower corners: a job finished. */
    static void celebrate(JFrame frame) {
        if (!enabled || !frame.isShowing()) return;
        JLayeredPane pane = frame.getLayeredPane();
        int w = pane.getWidth(), h = pane.getHeight();
        Burst b = new Burst(110, 2.1f, 620);
        b.setBounds(0, 0, w, h);
        for (int i = 0; i < b.n; i++) {
            boolean fromLeft = i % 2 == 0;
            float vx = (60 + b.random.nextFloat() * w * 0.5f) * (fromLeft ? 1 : -1);
            float vy = -(float) Math.sqrt(2 * 620 * h * (0.35 + b.random.nextDouble() * 0.55));
            b.put(i, fromLeft ? 0 : w, h, vx, vy, 5 + b.random.nextFloat() * 6, particleColor(i / 2));
        }
        launch(pane, b);
    }

    /** Shows a burst of parts on top of the window. */
    private static void launch(JLayeredPane pane, Burst b) {
        pane.add(b, JLayeredPane.DRAG_LAYER);
        start(b);
    }

    private static final class Burst extends JComponent implements Tick {
        final int n;
        final Random random = new Random();
        private final float life, gravity;
        private final float[] x, y, vx, vy, size;
        private final Color[] color;
        private float age;

        Burst(int n, float life, float gravity) {
            this.n = n;
            this.life = life;
            this.gravity = gravity;
            x = new float[n];
            y = new float[n];
            vx = new float[n];
            vy = new float[n];
            size = new float[n];
            color = new Color[n];
            putClientProperty("aether.drop", Boolean.TRUE);      // never becomes a drop target
        }

        void put(int i, float px, float py, float dx, float dy, float s, Color c) {
            x[i] = px;
            y[i] = py;
            vx[i] = dx;
            vy[i] = dy;
            size[i] = s;
            color[i] = c;
        }

        @Override
        public boolean contains(int px, int py) {
            return false;                                        // clicks go straight through
        }

        @Override
        public boolean tick(float dt) {
            age += dt;
            for (int i = 0; i < n; i++) {
                vy[i] += gravity * dt;
                vx[i] *= 1 - 0.7f * dt;
                x[i] += vx[i] * dt;
                y[i] += vy[i] * dt;
            }
            if (age < life && getParent() != null) {
                repaint();
                return true;
            }
            java.awt.Container p = getParent();
            if (p != null) {
                p.remove(this);
                p.repaint(getX(), getY(), getWidth(), getHeight());
            }
            return false;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float fade = Math.min(1f, (life - age) / (life * 0.4f));
            for (int i = 0; i < n; i++) {
                g2.setColor(alpha(color[i], fade));
                float s = size[i];
                float spin = age * (i % 2 == 0 ? 7 : -7) + i;
                if (i % 3 == 0) {
                    Gears.gear(g2, x[i], y[i], s * 0.95f, 7, spin, g2.getColor());
                } else if (i % 3 == 1) {
                    Gears.nut(g2, x[i], y[i], s * 0.8f, spin, g2.getColor());
                } else {
                    g2.fill(new Ellipse2D.Float(x[i], y[i], s * 0.8f, s * 0.8f));
                }
            }
            g2.dispose();
        }
    }
}
