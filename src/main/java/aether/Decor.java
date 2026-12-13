package aether;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

/**
 * The decoration style: what turns, floats and glitters around the app. Gears are the original; the others replace
 * every one of them (banner art, drop area, player screen, progress bar, particles and confetti). The colours always
 * come from the colour theme.
 */
final class Decor {
    private Decor() {}

    static final String GEARS = "steampunk", WAVES = "waves", CYBER = "cyberpunk", SPACE = "space", NONE = "minimal";

    /** id, name, what it looks like. */
    static final String[][] STYLES = {
            {GEARS, "Steampunk", "gears, gauges and steam"},
            {WAVES, "Waves", "flowing sound waves and bubbles"},
            {CYBER, "Cyberpunk", "neon rings, bars and falling data"},
            {SPACE, "Space", "a ringed planet, orbits and stars"},
            {NONE, "Minimal", "no decoration, only the colours"}};

    private static String style = GEARS;

    static void use(String id) {
        style = GEARS;
        for (String[] s : STYLES) if (s[0].equals(id)) style = id;
    }

    static String id() {
        return style;
    }

    private static Graphics2D smooth(Graphics2D g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    /** The two decoration colours, for a dark or a light background. */
    private static Color ink(int i, float strength, boolean onDark) {
        Color c = i % 2 == 0 ? (onDark ? Theme.BLUE : Theme.ACCENT_HI)
                : onDark ? Theme.ACCENT : Theme.mix(Theme.ACCENT, Theme.NAVY, 0.36);
        return Fx.alpha(c, strength);
    }

    // ================================================================== large art
    /** The art at the right end of a page banner, inside the box given. */
    static void banner(Graphics2D g, float x, float y, float w, float h, float time, float strength) {
        banner(style, g, x, y, w, h, time, strength, Theme.isDark());
    }

    /** The same in a chosen style (the Appearance tab shows each one). */
    static void banner(String id, Graphics2D g, float x, float y, float w, float h, float time, float strength,
                       boolean onDark) {
        switch (id) {
            case GEARS: {
                float used = Gears.train(g, x, y, w, h, 4, time, strength, onDark);
                float r = Math.min(30, (h + 20) * 0.24f);
                if (w - used >= 2 * r + 22) Gears.gauge(g, x + w - used - r - 18, y + h / 2, r, time, strength);
                break;
            }
            case WAVES:
                waves(g, x, y, w, h, time, strength, onDark);
                break;
            case CYBER: {
                float r = Math.min(h / 2, w / 4);
                reticle(g, x + w - r, y + h / 2, r, time, strength, onDark);
                float barsW = Math.min(w - 2 * r - 16, r * 2.6f);
                if (barsW > 30) bars(g, x + w - 2 * r - 16 - barsW, y + h * 0.18f, barsW, h * 0.64f, time, strength, onDark);
                break;
            }
            case SPACE:
                space(g, x, y, w, h, time, strength, onDark);
                break;
            default:
        }
    }

    /** A small piece centred on cx, cy: the top of the drop area. */
    static void crest(Graphics2D g, float cx, float cy, float w, float h, float time, float strength) {
        switch (style) {
            case GEARS:
                Gears.train(g, cx - w / 2, cy - h / 2, w, h, 3, time, strength);
                break;
            case WAVES:
                waves(g, cx - w, cy - h / 2, w * 2, h, time * 1.4f, strength, Theme.isDark());
                break;
            case CYBER:
                reticle(g, cx, cy, h / 2, time, strength, Theme.isDark());
                bars(g, cx - h / 2 - 46, cy - h * 0.3f, 36, h * 0.6f, time, strength, Theme.isDark());
                bars(g, cx + h / 2 + 10, cy - h * 0.3f, 36, h * 0.6f, time + 2, strength, Theme.isDark());
                break;
            case SPACE:
                space(g, cx - w / 2, cy - h / 2, w, h, time, strength, Theme.isDark());
                break;
            default:
        }
    }

    /** The picture the player shows for sound without video; its screen is dark in both modes. */
    static void screen(Graphics2D g, float x, float y, float w, float h, float time, float strength) {
        switch (style) {
            case GEARS: {
                float used = Gears.train(g, x, y, w, h, 4, time, 0f, true);                // measure only
                Gears.train(g, x - (w - used) / 2, y, w, h, 4, time, strength, true);
                break;
            }
            case WAVES:
                waves(g, x, y, w, h, time, strength, true);
                break;
            case CYBER: {
                float r = h * 0.42f;
                reticle(g, x + w / 2, y + h / 2, r, time, strength, true);
                float side = Math.min(w / 2 - r - 14, h);
                if (side > 30) {
                    bars(g, x + w / 2 - r - 14 - side, y + h * 0.25f, side, h * 0.5f, time, strength, true);
                    bars(g, x + w / 2 + r + 14, y + h * 0.25f, side, h * 0.5f, time + 3, strength, true);
                }
                break;
            }
            case SPACE: {
                float side = Math.min(w, h * 2);
                space(g, x + (w - side) / 2, y, side, h, time, strength, true);
                break;
            }
            default: {
                Graphics2D g2 = smooth(g);
                g2.setStroke(new BasicStroke(Math.max(1.5f, h * 0.015f)));
                for (int i = 0; i < 3; i++) {
                    float r = h * (0.16f + 0.11f * i) * (1 + 0.04f * (float) Math.sin(time * 3 - i));
                    g2.setColor(ink(i, strength * (1 - 0.25f * i), true));
                    g2.draw(new Ellipse2D.Float(x + w / 2 - r, y + h / 2 - r, 2 * r, 2 * r));
                }
                g2.dispose();
            }
        }
    }

    /** Layered sound waves, quiet at the ends and loud in the middle. */
    private static void waves(Graphics2D g, float x, float y, float w, float h, float time, float strength, boolean onDark) {
        Graphics2D g2 = smooth(g);
        float mid = y + h / 2;
        for (int k = 3; k >= 0; k--) {
            Path2D p = new Path2D.Float();
            int steps = 48;
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps, window = Math.sin(Math.PI * t);
                double v = Math.sin(t * (7 + k * 2.3) - time * (2.2 - k * 0.3) + k * 1.7);
                float px = x + (float) t * w, py = mid + (float) (v * window * window * h * (0.44 - k * 0.07));
                if (i == 0) p.moveTo(px, py);
                else p.lineTo(px, py);
            }
            g2.setStroke(new BasicStroke(Math.max(1.4f, h * (0.035f - k * 0.006f)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(ink(k, strength * (1 - k * 0.18f), onDark));
            g2.draw(p);
        }
        g2.dispose();
    }

    /** A neon targeting ring: broken circles turning against each other. */
    private static void reticle(Graphics2D g, float cx, float cy, float r, float time, float strength, boolean onDark) {
        Graphics2D g2 = smooth(g);
        double turn = time * 38;
        float[] radius = {1f, 0.74f, 0.48f};
        for (int k = 0; k < 3; k++) {
            float rr = r * radius[k] - 1;
            int parts = k == 0 ? 3 : k == 1 ? 8 : 2;
            float sweep = k == 0 ? 82 : k == 1 ? 28 : 130;
            g2.setStroke(new BasicStroke(Math.max(1.3f, r * (k == 1 ? 0.12f : 0.055f)), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g2.setColor(ink(k, strength * (k == 1 ? 0.75f : 1f), onDark));
            for (int i = 0; i < parts; i++) {
                double start = (k % 2 == 0 ? turn : -turn * 1.4) + i * 360.0 / parts;
                g2.draw(new Arc2D.Double(cx - rr, cy - rr, 2 * rr, 2 * rr, start, sweep, Arc2D.OPEN));
            }
        }
        float s = r * 0.16f * (1 + 0.25f * (float) Math.sin(time * 5));
        Path2D diamond = new Path2D.Float();
        diamond.moveTo(cx, cy - s);
        diamond.lineTo(cx + s, cy);
        diamond.lineTo(cx, cy + s);
        diamond.lineTo(cx - s, cy);
        diamond.closePath();
        g2.setColor(ink(1, strength, onDark));
        g2.fill(diamond);
        g2.dispose();
    }

    /** Slanted level bars that jump like a meter. */
    private static void bars(Graphics2D g, float x, float y, float w, float h, float time, float strength, boolean onDark) {
        Graphics2D g2 = smooth(g);
        int n = Math.max(4, Math.min(14, (int) (w / 9)));
        float step = w / n, bw = step * 0.62f, slant = bw * 0.5f;
        for (int i = 0; i < n; i++) {
            float level = 0.2f + 0.8f * (float) Math.abs(Math.sin(time * 2.3 + i * 0.9) * Math.cos(time * 1.1 + i * 0.37));
            float bh = h * level, bx = x + i * step, base = y + h;
            Path2D p = new Path2D.Float();
            p.moveTo(bx, base);
            p.lineTo(bx + slant, base - bh);
            p.lineTo(bx + slant + bw, base - bh);
            p.lineTo(bx + bw, base);
            p.closePath();
            g2.setColor(ink(i % 5 == 4 ? 1 : 0, strength * 0.85f, onDark));
            g2.fill(p);
        }
        g2.dispose();
    }

    /** A ringed planet with two moons on their orbits, and stars around. */
    private static void space(Graphics2D g, float x, float y, float w, float h, float time, float strength, boolean onDark) {
        Graphics2D g2 = smooth(g);
        float r = h * 0.24f, cx = x + w - Math.min(w / 2, h * 1.05f), cy = y + h / 2;
        for (int i = 0; i < 9; i++) {
            float sx = x + w * ((i * 0.381f) % 1f), sy = y + h * ((i * 0.734f + 0.11f) % 1f);
            float s = h * (0.02f + 0.018f * (i % 3)) * (0.75f + 0.25f * (float) Math.sin(time * 2 + i * 2.1));
            sparkle(g2, sx, sy, s * 1.8f, 0, ink(i, strength * 0.8f, onDark));
        }
        AffineTransform before = g2.getTransform();
        g2.rotate(-0.32, cx, cy);
        g2.setStroke(new BasicStroke(Math.max(1f, h * 0.012f)));
        g2.setColor(ink(0, strength * 0.45f, onDark));
        g2.draw(new Ellipse2D.Float(cx - r * 3.1f, cy - r * 1.35f, r * 6.2f, r * 2.7f));
        g2.setStroke(new BasicStroke(Math.max(2f, h * 0.05f)));
        Arc2D back = new Arc2D.Float(cx - r * 1.9f, cy - r * 0.55f, r * 3.8f, r * 1.1f, 0, 180, Arc2D.OPEN);
        g2.setColor(ink(1, strength * 0.55f, onDark));
        g2.draw(back);
        g2.setColor(ink(0, strength, onDark));
        g2.fill(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
        g2.setColor(new Color(255, 255, 255, Math.round(60 * strength)));
        g2.fill(new Ellipse2D.Float(cx - r * 0.66f, cy - r * 0.7f, r * 0.8f, r * 0.62f));
        g2.setColor(ink(1, strength, onDark));
        g2.draw(new Arc2D.Float(cx - r * 1.9f, cy - r * 0.55f, r * 3.8f, r * 1.1f, 180, 180, Arc2D.OPEN));
        for (int i = 0; i < 2; i++) {
            double a = time * (0.55 + 0.35 * i) + i * 3.4;
            float mx = cx + (float) Math.cos(a) * r * 3.1f, my = cy + (float) Math.sin(a) * r * 1.35f;
            float mr = r * (0.26f - 0.08f * i);
            g2.setColor(ink(i + 1, strength, onDark));
            g2.fill(new Ellipse2D.Float(mx - mr, my - mr, 2 * mr, 2 * mr));
        }
        g2.setTransform(before);
        g2.dispose();
    }

    // ================================================================== small pieces
    /** The small turning emblem of the style (progress bar, menu highlight, sliders), about {@code r} in radius. */
    static void token(Graphics2D g, float cx, float cy, float r, float angle, Color color) {
        switch (style) {
            case GEARS:
                Gears.gear(g, cx, cy, r, 8, angle, color);
                break;
            case WAVES: {                                        // a drop of sound: a disc with rings leaving it
                g.setColor(color);
                float core = r * 0.42f;
                g.fill(new Ellipse2D.Float(cx - core, cy - core, 2 * core, 2 * core));
                Graphics2D g2 = smooth(g);
                g2.setStroke(new BasicStroke(Math.max(1f, r * 0.2f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                float rr = r * 0.86f, deg = (float) Math.toDegrees(angle) % 360;
                g2.draw(new Arc2D.Float(cx - rr, cy - rr, 2 * rr, 2 * rr, deg - 40, 80, Arc2D.OPEN));
                g2.draw(new Arc2D.Float(cx - rr, cy - rr, 2 * rr, 2 * rr, deg + 140, 80, Arc2D.OPEN));
                g2.dispose();
                break;
            }
            case CYBER: {                                        // a hexagon with a lit core
                Graphics2D g2 = smooth(g);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(Math.max(1f, r * 0.24f)));
                g2.draw(hexagon(cx, cy, r * 0.88f, angle));
                g2.fill(hexagon(cx, cy, r * 0.38f, -angle));
                g2.dispose();
                break;
            }
            case SPACE:
                sparkle(g, cx, cy, r * 1.15f, angle * 0.5f, color);
                break;
            default:
                g.setColor(color);
                float d = r * 0.7f;
                g.fill(new Ellipse2D.Float(cx - d, cy - d, 2 * d, 2 * d));
        }
    }

    /** A second, simpler shape, mixed into the confetti. */
    static void bit(Graphics2D g, float cx, float cy, float r, float angle, Color color) {
        switch (style) {
            case GEARS:
                Gears.nut(g, cx, cy, r, angle, color);
                break;
            case CYBER: {
                AffineTransform before = g.getTransform();
                g.rotate(angle, cx, cy);
                g.setColor(color);
                g.fill(new Rectangle2D.Float(cx - r, cy - r * 0.35f, 2 * r, r * 0.7f));
                g.setTransform(before);
                break;
            }
            case SPACE:
                sparkle(g, cx, cy, r, angle, color);
                break;
            default: {
                Graphics2D g2 = smooth(g);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(Math.max(1f, r * 0.3f)));
                g2.draw(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
                g2.dispose();
            }
        }
    }

    /** The detail in the corners of banners and the drop area. */
    static void corner(Graphics2D g, float cx, float cy, float r, Color color) {
        switch (style) {
            case GEARS:
                Gears.rivet(g, cx, cy, r, color);
                break;
            case CYBER:
                g.setColor(color);
                g.fill(hexagon(cx, cy, r * 1.3f, 0));
                break;
            case SPACE:
                sparkle(g, cx, cy, r * 1.9f, 0, color);
                break;
            case WAVES:
                g.setColor(color);
                g.fill(new Ellipse2D.Float(cx - r * 0.8f, cy - r * 0.8f, r * 1.6f, r * 1.6f));
                break;
            default:
        }
    }

    // ================================================================== drifting particles
    /** Which way particles travel: -1 rises, +1 falls. */
    static float drift() {
        return CYBER.equals(style) ? 1.7f : SPACE.equals(style) ? -0.3f : -1f;
    }

    static boolean hasParticles() {
        return !NONE.equals(style);
    }

    /** One drifting part; {@code i} picks which kind, {@code climb} is how far up the area it is (0 to 1). */
    static void particle(Graphics2D g, int i, float x, float y, float s, float turn, float climb, Color color, float strength) {
        switch (style) {
            case GEARS:
                switch (i % 5) {
                    case 0:
                        Gears.gear(g, x, y, s + 3.5f, 8, turn, color);
                        break;
                    case 1: {                                    // steam: swells and thins as it climbs
                        float puff = s * (1.3f + 1.6f * climb);
                        g.setColor(Fx.alpha(Theme.isDark() ? Color.WHITE : Theme.NAVY, strength * (0.20f - 0.13f * climb)));
                        Path2D cloud = new Path2D.Float(Path2D.WIND_NON_ZERO);    // one shape, so no dark overlaps
                        cloud.append(new Ellipse2D.Float(x - puff, y - puff * 0.55f, 1.2f * puff, 1.2f * puff), false);
                        cloud.append(new Ellipse2D.Float(x - puff * 0.45f, y - puff, 1.4f * puff, 1.4f * puff), false);
                        cloud.append(new Ellipse2D.Float(x + puff * 0.25f, y - puff * 0.45f, 1.1f * puff, 1.1f * puff), false);
                        g.fill(cloud);
                        break;
                    }
                    case 2:
                        Gears.nut(g, x, y, s + 1, turn * 0.6f, color);
                        break;
                    case 3:
                        Gears.rivet(g, x, y, s * 0.55f, color);
                        break;
                    default:
                        Gears.gear(g, x, y, s + 1.5f, 6, -turn, color);
                }
                break;
            case WAVES:
                g.setColor(color);
                g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if (i % 3 == 0) {                                // a short ripple
                    Path2D p = new Path2D.Float();
                    p.moveTo(x - s * 2, y);
                    p.quadTo(x - s, y - s * (float) Math.sin(turn * 2), x, y);
                    p.quadTo(x + s, y + s * (float) Math.sin(turn * 2), x + s * 2, y);
                    g.draw(p);
                } else {                                         // a bubble
                    float r = i % 3 == 1 ? s : s * 0.55f;
                    g.draw(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
                    g.fill(new Ellipse2D.Float(x - r * 0.5f, y - r * 0.55f, r * 0.4f, r * 0.4f));
                }
                break;
            case CYBER:
                g.setColor(color);
                g.setStroke(new BasicStroke(1.5f));
                switch (i % 4) {
                    case 0:                                      // a falling streak with a bright head
                        g.draw(new Line2D.Float(x, y - s * 5, x, y - s));
                        g.fill(new Rectangle2D.Float(x - 1.5f, y - s, 3, s));
                        break;
                    case 1:
                        g.fill(new Rectangle2D.Float(x - s / 2, y - s / 2, s, s));
                        break;
                    case 2:
                        g.draw(hexagon(x, y, s + 1, turn * 0.5f));
                        break;
                    default:
                        g.draw(new Line2D.Float(x - s, y, x + s, y));
                        g.draw(new Line2D.Float(x, y - s, x, y + s));
                }
                break;
            case SPACE:
                if (i % 3 == 0) {
                    sparkle(g, x, y, s * 1.7f, 0, color);
                } else {
                    g.setColor(color);
                    float r = i % 3 == 1 ? s * 0.34f : s * 0.2f;
                    g.fill(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
                }
                break;
            default:
        }
    }

    private static Path2D hexagon(float cx, float cy, float r, float angle) {
        Path2D p = new Path2D.Float();
        for (int i = 0; i < 6; i++) {
            double a = angle + i * Math.PI / 3;
            if (i == 0) p.moveTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
            else p.lineTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
        }
        p.closePath();
        return p;
    }

    /** A four-pointed star. */
    private static void sparkle(Graphics2D g, float cx, float cy, float r, float angle, Color color) {
        Path2D p = new Path2D.Float();
        for (int i = 0; i < 4; i++) {
            double a = angle + i * Math.PI / 2, mid = a + Math.PI / 4;
            if (i == 0) p.moveTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
            p.quadTo(cx + Math.cos(mid) * r * 0.16, cy + Math.sin(mid) * r * 0.16,
                    cx + Math.cos(a + Math.PI / 2) * r, cy + Math.sin(a + Math.PI / 2) * r);
        }
        p.closePath();
        g.setColor(color);
        g.fill(p);
    }
}
