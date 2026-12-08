package aether;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.HashMap;
import java.util.Map;

/**
 * The clockwork parts of the look: gears, a meshed gear train, a pressure gauge, nuts and rivets.
 * Flat shapes in the app's own colours. Each gear outline is built once and only rotated afterwards.
 */
final class Gears {
    private Gears() {}

    private static final float R = 100f;                       // outline radius used for the cached shapes
    private static final Map<Integer, Shape> SPOKED = new HashMap<>();
    private static final Map<Integer, Shape> SOLID = new HashMap<>();

    private static Ellipse2D circle(float r) {
        return new Ellipse2D.Float(-r, -r, 2 * r, 2 * r);
    }

    /** The outline of a gear with {@code teeth} teeth and radius R (cached; spoked ones have holes). */
    private static Shape outline(int teeth, boolean spoked) {
        Map<Integer, Shape> cache = spoked ? SPOKED : SOLID;
        Shape cached = cache.get(teeth);
        if (cached != null) return cached;
        double step = 2 * Math.PI / teeth;
        double pitch = R / (1 + 2.0 / teeth);                  // so that the tooth tips sit exactly at R
        double root = Math.max(R * 0.62, pitch - 2.4 * pitch / teeth);
        double[][] profile = {{-0.31, root}, {-0.17, R}, {0.17, R}, {0.31, root}, {0.5, root}};
        Path2D path = new Path2D.Double();
        for (int i = 0; i < teeth; i++) {
            for (double[] p : profile) {
                double a = (i + p[0]) * step, x = Math.cos(a) * p[1], y = Math.sin(a) * p[1];
                if (path.getCurrentPoint() == null) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
        }
        path.closePath();
        Area gear = new Area(path);
        if (spoked) {
            Area openings = new Area(circle((float) root - R * 0.13f));
            openings.subtract(new Area(circle(R * 0.27f)));
            int spokes = teeth >= 14 ? 6 : 4;
            Area bar = new Area(new Rectangle2D.Float(0, -R * 0.065f, R, R * 0.13f));
            for (int i = 0; i < spokes; i++) {
                openings.subtract(bar.createTransformedArea(AffineTransform.getRotateInstance(i * 2 * Math.PI / spokes)));
            }
            gear.subtract(openings);
            gear.subtract(new Area(circle(R * 0.11f)));
        } else {
            gear.subtract(new Area(circle(R * 0.30f)));
        }
        Shape flat = new Path2D.Float(gear);                   // fills faster than the Area it came from
        cache.put(teeth, flat);
        return flat;
    }

    /** A gear whose tooth tips reach {@code radius}. Small ones are drawn without spokes. */
    static void gear(Graphics2D g, float cx, float cy, float radius, int teeth, float angle, Color color) {
        AffineTransform before = g.getTransform();
        g.translate(cx, cy);
        g.rotate(angle);
        g.scale(radius / R, radius / R);
        g.setColor(color);
        g.fill(outline(teeth, radius >= 13));
        g.setTransform(before);
    }

    /** Theme colour for a piece of machinery: blue and lime, the lime with more weight on light paper. */
    static Color metal(int i) {
        return metal(i, Theme.isDark());
    }

    private static Color metal(int i, boolean onDark) {
        if (i % 2 == 0) return onDark ? Theme.BLUE : Theme.ACCENT_HI;
        return onDark ? Theme.ACCENT : Theme.mix(Theme.ACCENT, Theme.NAVY, 0.36);
    }

    private static final int[] TEETH = {18, 10, 13, 8};
    private static final double[] HEADING = {0, 24, -36, 22};      // direction from the previous gear, in degrees

    /** Interlocking gears, as large as fits into the box, right-aligned. Returns the width they use. */
    static float train(Graphics2D g, float x, float y, float width, float height, int count, float time, float strength) {
        return train(g, x, y, width, height, count, time, strength, Theme.isDark());
    }

    /** The same, saying whether the background is dark (the player's screen is, in both themes). */
    static float train(Graphics2D g, float x, float y, float width, float height, int count, float time, float strength,
                       boolean onDark) {
        double[] px = new double[count], py = new double[count], tip = new double[count];
        double minX = 0, maxX = 0, minY = 0, maxY = 0;
        for (int i = 0; i < count; i++) {
            tip[i] = TEETH[i] / 2.0 + 1;                           // module 1: pitch radius = teeth / 2
            if (i > 0) {
                double a = Math.toRadians(HEADING[i]), d = (TEETH[i - 1] + TEETH[i]) / 2.0;
                px[i] = px[i - 1] + d * Math.cos(a);
                py[i] = py[i - 1] + d * Math.sin(a);
            }
            minX = Math.min(minX, px[i] - tip[i]);
            maxX = Math.max(maxX, px[i] + tip[i]);
            minY = Math.min(minY, py[i] - tip[i]);
            maxY = Math.max(maxY, py[i] + tip[i]);
        }
        double scale = Math.min(width / (maxX - minX), height / (maxY - minY));
        double ox = x + width - maxX * scale, oy = y + height / 2.0 - (minY + maxY) / 2 * scale;

        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double angle = time * 0.55;
        for (int i = 0; i < count; i++) {
            if (i > 0) {                                           // turn the other way, tooth into gap
                double heading = Math.toRadians(HEADING[i]);
                double mine = 2 * Math.PI / TEETH[i], before = 2 * Math.PI / TEETH[i - 1];
                angle = heading + Math.PI - mine * (0.5 - (heading - angle) / before);
            }
            float cx = (float) (ox + px[i] * scale), cy = (float) (oy + py[i] * scale), r = (float) (tip[i] * scale);
            gear(g2, cx, cy, r, TEETH[i], (float) angle, Fx.alpha(metal(i, onDark), strength));
            g2.setColor(Fx.alpha(metal(i + 1, onDark), strength)); // the axle, in the other colour
            float axle = Math.max(1.6f, r * 0.09f);
            g2.fill(new Ellipse2D.Float(cx - axle, cy - axle, 2 * axle, 2 * axle));
        }
        g2.dispose();
        return (float) ((maxX - minX) * scale);
    }

    /** A round pressure gauge with a restless needle. */
    static void gauge(Graphics2D g, float cx, float cy, float r, float time, float strength) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setColor(Fx.alpha(Theme.SURFACE, 0.75f * strength));
        g2.fill(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
        g2.setStroke(new BasicStroke(Math.max(2f, r * 0.12f)));
        g2.setColor(Fx.alpha(metal(0), strength));
        g2.draw(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
        g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(Fx.alpha(Theme.TEXT, 0.45f * strength));
        for (int i = 0; i <= 8; i++) {
            double a = Math.toRadians(135 + i * 33.75);
            float from = r * (i % 4 == 0 ? 0.60f : 0.68f), to = r * 0.78f;
            g2.draw(new Line2D.Double(cx + Math.cos(a) * from, cy + Math.sin(a) * from, cx + Math.cos(a) * to, cy + Math.sin(a) * to));
        }
        double needle = Math.toRadians(268) + 0.55 * Math.sin(time * 0.9) + 0.09 * Math.sin(time * 6.1);
        g2.setStroke(new BasicStroke(Math.max(1.8f, r * 0.08f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(Fx.alpha(metal(1), strength));
        g2.draw(new Line2D.Double(cx, cy, cx + Math.cos(needle) * r * 0.66, cy + Math.sin(needle) * r * 0.66));
        float hub = r * 0.13f;
        g2.fill(new Ellipse2D.Float(cx - hub, cy - hub, 2 * hub, 2 * hub));
        g2.dispose();
    }

    /** A six-sided nut. */
    static void nut(Graphics2D g, float cx, float cy, float r, float angle, Color color) {
        Path2D p = new Path2D.Float(Path2D.WIND_EVEN_ODD);
        for (int i = 0; i < 6; i++) {
            double a = angle + i * Math.PI / 3;
            if (i == 0) p.moveTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
            else p.lineTo(cx + Math.cos(a) * r, cy + Math.sin(a) * r);
        }
        p.closePath();
        p.append(new Ellipse2D.Float(cx - r * 0.42f, cy - r * 0.42f, r * 0.84f, r * 0.84f), false);
        g.setColor(color);
        g.fill(p);
    }

    /** A domed rivet head with a small highlight. */
    static void rivet(Graphics2D g, float cx, float cy, float r, Color color) {
        g.setColor(color);
        g.fill(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
        g.setColor(new Color(255, 255, 255, Math.min(150, color.getAlpha())));
        g.fill(new Ellipse2D.Float(cx - r * 0.55f, cy - r * 0.6f, r * 0.7f, r * 0.7f));
    }
}
