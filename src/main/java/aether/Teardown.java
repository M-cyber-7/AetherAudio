package aether;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JWindow;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Closing the app: claws rip across the window twice and the shreds drop away.
 *
 * A picture of the window is put in a see-through window of its own at the same place and the real one is hidden, so
 * the desktop shows through the cuts. Where windows cannot be see-through the same plays on a black page instead.
 */
final class Teardown extends JComponent {
    private static final float SWIPE = 0.2f;              // seconds one set of claws takes
    private static final float SECOND = 0.2f;             // when the second set strikes
    private static final float FALL = 0.46f;              // when the shreds let go
    private static final float END = 1.15f;

    private final BufferedImage picture;                  // the window as it was, in screen pixels
    private final double scale;                           // screen pixels per unit
    private final boolean seeThrough;
    private final List<Claw> claws = new ArrayList<>();
    private final List<Shred> shreds = new CopyOnWriteArrayList<>();
    private final BufferedImage torn;                     // the picture as the claws are opening it
    private long started;

    /** One claw's path across the window, a slightly ragged line. */
    private static final class Claw {
        final Point2D.Float[] line;
        final float begins, width;
        float drawn;                                      // how much of the gash is in the picture already, 0 to 1

        Claw(Point2D.Float[] line, float begins, float width) {
            this.line = line;
            this.begins = begins;
            this.width = width;
        }
    }

    /** A piece of the window between the cuts. */
    private static final class Shred {
        BufferedImage image;
        float x, y, vx, vy, spin, wait;
    }

    private Teardown(BufferedImage picture, double scale, boolean seeThrough) {
        this.picture = picture;
        this.scale = scale;
        this.seeThrough = seeThrough;
        setOpaque(!seeThrough);
        torn = new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = torn.createGraphics();
        g.drawImage(picture, 0, 0, null);
        g.dispose();
        Runnable pieces = cut();
        Thread t = new Thread(pieces, "aether-teardown");   // ready long before the pieces are needed
        t.setDaemon(true);
        t.start();
    }

    /** Plays it over {@code frame}, hides the frame and calls {@code done} when nothing is left. */
    static void run(JFrame frame, Runnable done) {
        JLayeredPane pane = frame.getLayeredPane();
        double s = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
        BufferedImage picture = frame.getGraphicsConfiguration().createCompatibleImage(
                Math.max(1, (int) Math.round(pane.getWidth() * s)), Math.max(1, (int) Math.round(pane.getHeight() * s)));
        Graphics2D g = picture.createGraphics();
        g.setColor(Theme.BG);
        g.fillRect(0, 0, picture.getWidth(), picture.getHeight());
        g.scale(s, s);
        pane.paint(g);
        g.dispose();

        GraphicsDevice screen = frame.getGraphicsConfiguration().getDevice();
        boolean seeThrough = screen.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        Teardown play = new Teardown(picture, s, seeThrough);
        if (seeThrough) {
            Point at = pane.getLocationOnScreen();
            JWindow over = new JWindow(frame.getGraphicsConfiguration());
            over.setBackground(new Color(0, 0, 0, 0));
            over.setContentPane(play);
            over.setBounds(new Rectangle(at.x, at.y, pane.getWidth(), pane.getHeight()));
            over.setAlwaysOnTop(true);
            over.setVisible(true);
            play.paintImmediately(0, 0, play.getWidth(), play.getHeight());
            frame.setVisible(false);
        } else {
            play.setBounds(0, 0, pane.getWidth(), pane.getHeight());
            pane.add(play, Integer.valueOf(JLayeredPane.DRAG_LAYER + 70));
        }
        play.started = System.nanoTime();
        Timer timer = new Timer(12, null);
        timer.addActionListener(e -> {
            if (play.seconds() >= END) {
                timer.stop();
                done.run();
            } else {
                play.repaint();
            }
        });
        timer.start();
    }

    private float seconds() {
        return (System.nanoTime() - started) / 1e9f;
    }

    // ================================================================== preparing
    /** Lays out the claw paths, and returns the work of cutting the picture into the pieces between them. */
    private Runnable cut() {
        Random random = new Random();
        int w = picture.getWidth(), h = picture.getHeight();
        List<Area> first = swipe(random, new Point2D.Float(w * 0.86f, -h * 0.12f), new Point2D.Float(w * 0.16f, h * 1.12f),
                4, w * 0.145f, 0f);
        List<Area> second = swipe(random, new Point2D.Float(w * 0.08f, -h * 0.02f), new Point2D.Float(w * 0.94f, h * 1.02f),
                3, h * 0.22f, SECOND);
        return () -> shred(random, first, second);
    }

    private void shred(Random random, List<Area> first, List<Area> second) {
        int w = picture.getWidth(), h = picture.getHeight();
        for (Area a : first) {
            for (Area b : second) {
                Area piece = new Area(a);
                piece.intersect(b);
                Rectangle box = piece.getBounds().intersection(new Rectangle(0, 0, w, h));
                if (box.width < 8 || box.height < 8) continue;
                Shred shred = new Shred();
                shred.x = box.x;
                shred.y = box.y;
                shred.image = new BufferedImage(box.width, box.height, BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D g = shred.image.createGraphics();
                g.translate(-box.x, -box.y);
                Graphics2D inside = (Graphics2D) g.create();
                inside.clip(piece);
                inside.drawImage(picture, 0, 0, null);
                inside.dispose();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setStroke(new BasicStroke((float) (2.2 * scale)));        // the pale torn edge
                g.setColor(new Color(255, 255, 255, 190));
                g.draw(piece);
                g.dispose();
                float dx = box.x + box.width / 2f - w / 2f, dy = box.y + box.height / 2f - h / 2f;
                shred.vx = dx * 0.55f + (random.nextFloat() - 0.5f) * w * 0.14f;
                shred.vy = dy * 0.25f - random.nextFloat() * h * 0.22f;
                shred.spin = (random.nextFloat() - 0.5f) * 2.4f;
                shred.wait = random.nextFloat() * 0.1f;
                shreds.add(shred);
            }
        }
    }

    /**
     * One paw: {@code count} parallel claws from {@code from} towards {@code to}, {@code apart} pixels from each other.
     * Returns the strips the picture falls into.
     */
    private List<Area> swipe(Random random, Point2D.Float from, Point2D.Float to, int count, float apart, float begins) {
        float dx = to.x - from.x, dy = to.y - from.y, length = (float) Math.hypot(dx, dy);
        float nx = -dy / length, ny = dx / length;                       // across the swipe
        List<Point2D.Float[]> lines = new ArrayList<>();
        int steps = 26;
        for (int c = 0; c < count; c++) {
            float off = (c - (count - 1) / 2f) * apart * (0.9f + 0.2f * random.nextFloat());
            float bow = length * (0.02f + 0.03f * random.nextFloat());
            Point2D.Float[] line = new Point2D.Float[steps + 1];
            for (int i = 0; i <= steps; i++) {
                float t = (float) i / steps;
                float aside = off + bow * (float) Math.sin(Math.PI * t) + (i % 2 == 0 ? 1 : -1) * random.nextFloat() * (float) (5 * scale);
                line[i] = new Point2D.Float(from.x + dx * t + nx * aside, from.y + dy * t + ny * aside);
            }
            lines.add(line);
            claws.add(new Claw(line, begins + c * 0.018f, (float) ((15 + 7 * random.nextFloat()) * scale)));
        }
        // the strips between neighbouring claws, and the two outside them
        float far = picture.getWidth() + picture.getHeight();
        List<Area> strips = new ArrayList<>();
        for (int c = 0; c <= count; c++) {
            Point2D.Float[] a = c == 0 ? moved(lines.get(0), -nx * far, -ny * far) : lines.get(c - 1);
            Point2D.Float[] b = c == count ? moved(lines.get(count - 1), nx * far, ny * far) : lines.get(c);
            float ex = dx / length * far, ey = dy / length * far;        // run well past both ends
            Path2D.Float p = new Path2D.Float();
            p.moveTo(a[0].x - ex, a[0].y - ey);
            for (Point2D.Float q : a) p.lineTo(q.x, q.y);
            p.lineTo(a[a.length - 1].x + ex, a[a.length - 1].y + ey);
            p.lineTo(b[b.length - 1].x + ex, b[b.length - 1].y + ey);
            for (int i = b.length - 1; i >= 0; i--) p.lineTo(b[i].x, b[i].y);
            p.lineTo(b[0].x - ex, b[0].y - ey);
            p.closePath();
            strips.add(new Area(p));
        }
        return strips;
    }

    private static Point2D.Float[] moved(Point2D.Float[] line, float dx, float dy) {
        Point2D.Float[] out = new Point2D.Float[line.length];
        for (int i = 0; i < line.length; i++) out[i] = new Point2D.Float(line[i].x + dx, line[i].y + dy);
        return out;
    }

    // ================================================================== painting
    @Override
    protected void paintComponent(Graphics g) {
        float t = started == 0 ? 0 : seconds();
        Graphics2D g2 = (Graphics2D) g.create();
        if (!seeThrough) {
            g2.setColor(Color.BLACK);
            g2.fillRect(0, 0, getWidth(), getHeight());
        }
        AffineTransform at = g2.getTransform();                          // work in screen pixels from here on
        g2.setTransform(AffineTransform.getTranslateInstance(at.getTranslateX(), at.getTranslateY()));
        if (t < FALL) {
            float shake = t < SWIPE ? 1 - t / SWIPE : t >= SECOND && t < SECOND + SWIPE ? 1 - (t - SECOND) / SWIPE : 0;
            int sx = Math.round((float) (Math.sin(t * 190) * 7 * scale * shake));
            int sy = Math.round((float) (Math.cos(t * 160) * 5 * scale * shake));
            for (Claw claw : claws) scratch(claw, Math.min(1, (t - claw.begins) / SWIPE));
            g2.translate(sx, sy);
            g2.drawImage(torn, 0, 0, null);
            for (Claw claw : claws) tip(g2, claw);
        } else {
            for (Shred s : shreds) {
                float age = Math.max(0, t - FALL - s.wait);
                float fade = Math.max(0, Math.min(1, (END - t) / 0.3f));
                float x = s.x + s.vx * age, y = s.y + s.vy * age + picture.getHeight() * 2.6f * age * age;
                AffineTransform move = AffineTransform.getTranslateInstance(x, y);
                move.rotate(s.spin * age, s.image.getWidth() / 2.0, s.image.getHeight() / 2.0);
                g2.setComposite(AlphaComposite.SrcOver.derive(fade));
                g2.drawImage(s.image, move, null);
            }
        }
        g2.dispose();
    }

    /**
     * Opens the claw's gash further, up to {@code done} of the way, in the kept picture: only the new stretch is drawn, so
     * a frame costs the same however much is torn already. Thin at both ends, wide in the middle.
     */
    private void scratch(Claw claw, float done) {
        if (done <= claw.drawn) return;
        Point2D.Float[] line = claw.line;
        int last = line.length - 1;
        float dx = line[last].x - line[0].x, dy = line[last].y - line[0].y;
        float length = (float) Math.hypot(dx, dy), nx = -dy / length, ny = dx / length;
        Graphics2D g = torn.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float from = claw.drawn * last, to = done * last;
        while (from < to - 0.001f) {
            float next = Math.min(to, (float) Math.floor(from + 0.001f) + 1);
            Point2D.Float a = along(line, from), b = along(line, next);
            float ha = halfWidth(claw, from / last), hb = halfWidth(claw, next / last);
            Path2D.Float quad = new Path2D.Float();
            quad.moveTo(a.x + nx * ha, a.y + ny * ha);
            quad.lineTo(b.x + nx * hb, b.y + ny * hb);
            quad.lineTo(b.x - nx * hb, b.y - ny * hb);
            quad.lineTo(a.x - nx * ha, a.y - ny * ha);
            quad.closePath();
            Line2D.Float left = new Line2D.Float(a.x + nx * ha, a.y + ny * ha, b.x + nx * hb, b.y + ny * hb);
            Line2D.Float right = new Line2D.Float(a.x - nx * ha, a.y - ny * ha, b.x - nx * hb, b.y - ny * hb);
            g.setComposite(AlphaComposite.SrcOver);
            g.setStroke(new BasicStroke((float) (8 * scale), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(0, 0, 0, 70));                        // the bruised edge
            g.draw(left);
            g.draw(right);
            g.setComposite(seeThrough ? AlphaComposite.Clear : AlphaComposite.SrcOver);
            g.setColor(Color.BLACK);
            g.fill(quad);                                              // the hole
            g.setComposite(AlphaComposite.SrcOver);
            g.setStroke(new BasicStroke((float) (2.4 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(255, 255, 255, 225));                 // the torn rim
            g.draw(left);
            g.draw(right);
            from = next;
        }
        g.dispose();
        claw.drawn = done;
    }

    /** The bright point where a claw is cutting right now. */
    private void tip(Graphics2D g, Claw claw) {
        if (claw.drawn <= 0 || claw.drawn >= 1) return;
        Point2D.Float p = along(claw.line, claw.drawn * (claw.line.length - 1));
        float r = (float) (10 * scale);
        g.setColor(Fx.alpha(Theme.ACCENT, 0.85f));
        g.fill(new java.awt.geom.Ellipse2D.Float(p.x - r / 2, p.y - r / 2, r, r));
    }

    private static float halfWidth(Claw claw, float t) {
        return claw.width / 2 * (float) Math.pow(Math.max(0, Math.sin(Math.PI * t)), 0.7);
    }

    /** The point {@code at} steps along the path. */
    private static Point2D.Float along(Point2D.Float[] line, float at) {
        int i = Math.min(line.length - 2, (int) at);
        float f = at - i;
        return new Point2D.Float(line[i].x + (line[i + 1].x - line[i].x) * f, line[i].y + (line[i + 1].y - line[i].y) * f);
    }
}
