package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.Transparency;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** The larger animated components: page banner, progress bar, page transition and the drop-area outline. */
final class Fancy {
    private Fancy() {}

    // ================================================================== page banner
    /** Riveted gradient banner at the top of every page, with drifting parts, a gauge and a gear train on the right. */
    static final class Hero extends JPanel {
        private final Fx.Field field = new Fx.Field(26);
        private final Component[] texts;
        private float time = 0.8f;
        private BufferedImage backdrop;

        Hero(Component tag, JLabel title, JLabel subtitle) {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(BorderFactory.createEmptyBorder(20, 26, 20, 26));
            texts = new Component[]{title, subtitle};
            add(tag);
            add(Widgets.vgap(10));
            add(title);
            add(Widgets.vgap(4));
            add(subtitle);
            setAlignmentX(0f);
            Fx.ambient(this, dt -> {
                time += dt;
                field.step(dt, getHeight(), 0);
                return true;
            });
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        /** The rounded gradient, rendered at the screen's real resolution. */
        private BufferedImage backdrop(Graphics2D target, int w, int h) {
            double sx = target.getTransform().getScaleX(), sy = target.getTransform().getScaleY();
            int pw = Math.max(1, (int) Math.ceil(w * sx)), ph = Math.max(1, (int) Math.ceil(h * sy));
            if (backdrop != null && backdrop.getWidth() == pw && backdrop.getHeight() == ph) return backdrop;
            backdrop = target.getDeviceConfiguration().createCompatibleImage(pw, ph, Transparency.TRANSLUCENT);
            Graphics2D g = backdrop.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.scale((double) pw / w, (double) ph / h);
            boolean dark = Theme.isDark();
            g.setPaint(new GradientPaint(0, 0, Theme.mix(Theme.SURFACE, Theme.ACCENT_HI, dark ? 0.58 : 0.32),
                    w, h, Theme.mix(Theme.SURFACE, Theme.ACCENT, dark ? 0.16 : 0.45)));
            g.fill(new RoundRectangle2D.Float(0, 0, w, h, 34, 34));
            for (int i = 0; i < 4; i++) {
                Gears.rivet(g, i % 2 == 0 ? 13 : w - 13, i < 2 ? 13 : h - 13, 3.2f,
                        Theme.mix(Theme.SURFACE, Theme.TEXT, dark ? 0.38 : 0.30));
            }
            g.dispose();
            return backdrop;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.drawImage(backdrop(g2, w, h), 0, 0, w, h, null);
            Graphics2D inner = (Graphics2D) g2.create();
            inner.clipRect(3, 3, w - 6, h - 6);
            field.paint(inner, w, h, 0.75f);
            inner.dispose();
            int textRight = 0;
            for (Component c : texts) textRight = Math.max(textRight, c.getX() + c.getPreferredSize().width);
            int from = Math.max(textRight + 30, w - 420), room = w - 24 - from;
            if (room >= 110) {
                float used = Gears.train(g2, from, 10, room, h - 20, 4, time, 0.9f);
                float r = Math.min(30, h * 0.24f);
                if (room - used >= 2 * r + 22) Gears.gauge(g2, w - 24 - used - r - 18, h / 2f, r, time, 0.95f);
            }
            g2.dispose();
        }
    }

    // ================================================================== progress bar
    /** Pipe-like progress bar: a cog rolls along at its head, with puffs of steam behind it while a job runs. */
    static final class GlowBar extends JProgressBar {
        private static final int HEIGHT = 20, PIPE = 10;
        private float shown;
        private float time;

        GlowBar(int min, int max) {
            super(min, max);
            setOpaque(false);
            setBorderPainted(false);
            Fx.ambient(this, dt -> {
                float target = fraction();
                if (target < shown) shown = target;
                boolean moving = target - shown > 0.001f;
                shown = moving ? shown + (target - shown) * (float) (1 - Math.exp(-9 * dt)) : target;
                time += dt;
                return moving || working();
            }, () -> working() || shown < fraction());     // progress stays truthful behind other windows
        }

        GlowBar() {
            this(0, 100);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, HEIGHT);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, HEIGHT);
        }

        private float fraction() {
            return (float) (getValue() - getMinimum()) / Math.max(1, getMaximum() - getMinimum());
        }

        private boolean working() {
            return isIndeterminate() || (getValue() > getMinimum() && getValue() < getMaximum());
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            int w = getWidth(), h = getHeight();
            float pipe = Math.min(PIPE, h), top = (h - pipe) / 2f, r = h / 2f;
            RoundRectangle2D track = new RoundRectangle2D.Float(0, top, w, pipe, pipe, pipe);
            g2.setColor(Theme.SURFACE2);
            g2.fill(track);
            float from = 0, len;
            if (isIndeterminate()) {
                len = w * 0.32f;
                from = (time * 0.7f % 1f) * (w + len) - len;
            } else {
                float f = Fx.enabled() ? Math.min(shown, fraction()) : fraction();
                len = f <= 0 ? 0 : Math.max(pipe, w * f);
            }
            if (len > 0) {
                Graphics2D fill = (Graphics2D) g2.create();
                fill.clip(track);
                fill.setPaint(new GradientPaint(from, 0, Theme.blue(), from + len, 0, Theme.ACCENT));
                fill.fill(new RoundRectangle2D.Float(from, top, len, pipe, pipe, pipe));
                fill.dispose();
                float head = Math.max(r, Math.min(w - r, from + len));
                if (Fx.enabled() && working()) {
                    for (int i = 0; i < 4; i++) {                       // steam left behind by the cog
                        float p = (time * 0.9f + i * 0.25f) % 1f;
                        float s = 2f + 4.5f * p;
                        float px = head - r - p * 34, py = h / 2f - p * 5 + (float) Math.sin(i * 2.1f + time * 3) * 2;
                        g2.setColor(new Color(255, 255, 255, Math.round(170 * (1 - p))));
                        if (px > 0) g2.fill(new Ellipse2D.Float(px - s / 2, py - s / 2, s, s));
                    }
                }
                Color cog = Theme.isDark() ? Theme.BLUE : Theme.NAVY;
                float turn = head / r + (isIndeterminate() ? time * 3 : 0) + (working() && Fx.enabled() ? time * 1.6f : 0);
                Gears.gear(g2, head, h / 2f, r - 0.5f, 8, turn, cog);
            }
            g2.dispose();
        }
    }

    // ================================================================== page transition
    /** Holds the pages; a page that has just been chosen fades in while sliding up a little. */
    static final class Stage extends JPanel {
        private final Fx.Anim in = new Fx.Anim(this, 1f, 14f).epsilon(0.01f);

        Stage(LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        void enter() {
            if (!Fx.enabled() || !isShowing()) return;
            in.snap(0);
            in.to(1);
        }

        @Override
        protected boolean isPaintingOrigin() {
            return in.get() < 1;           // while fading, repaints of children must come through here
        }

        @Override
        protected void paintChildren(Graphics g) {
            float t = in.get();
            if (t >= 1) {
                super.paintChildren(g);
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(0, Math.round((1 - t) * 22));
            super.paintChildren(g2);
            g2.dispose();
            g.setColor(Fx.alpha(Theme.BG, 1 - t));
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }

    // ================================================================== drop area outline
    /** Rounded dashed outline; the dashes march while files are held over the area. */
    static void dashed(Graphics2D g, int w, int h, boolean highlight, float time) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(highlight ? Theme.TEXT : Theme.BORDER_HI);
        float phase = highlight && Fx.enabled() ? 13f - (time * 30 % 13f) : 0f;
        g2.setStroke(new BasicStroke(highlight ? 2f : 1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{6f, 7f}, phase));
        g2.draw(new RoundRectangle2D.Float(7, 7, w - 15, h - 15, 26, 26));
        for (int i = 0; i < 4; i++) {
            Gears.rivet(g2, i % 2 == 0 ? 18 : w - 19, i < 2 ? 18 : h - 19, 3f, highlight ? Theme.TEXT : Theme.BORDER_HI);
        }
        g2.dispose();
    }
}
