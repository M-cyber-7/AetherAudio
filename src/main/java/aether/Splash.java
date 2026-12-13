package aether;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;

/**
 * The opening page: an empty window with the logo and the name in the middle, which then fades into the app. It lies
 * over the window while the app is already there underneath, so it costs less than a second.
 */
final class Splash extends JComponent {
    private static final float HOLD = 0.6f, FADE = 0.28f;      // seconds

    private final Timer timer = new Timer(15, e -> step());
    private long started;                                       // when the first picture was drawn

    private Splash() {
        setOpaque(false);
        addMouseListener(new MouseAdapter() {});                // nothing underneath can be clicked by accident
        putClientProperty("aether.drop", Boolean.TRUE);         // never becomes a drop target
    }

    static void show(JFrame frame) {
        Splash s = new Splash();
        s.setBounds(0, 0, 20000, 20000);                        // the pane cuts it to its own size
        frame.getLayeredPane().add(s, Integer.valueOf(JLayeredPane.DRAG_LAYER + 60));
    }

    private float seconds() {
        return started == 0 ? 0 : (System.nanoTime() - started) / 1e9f;
    }

    private void step() {
        java.awt.Container pane = getParent();
        if (pane == null) {
            timer.stop();
        } else if (seconds() >= HOLD + FADE) {
            timer.stop();
            pane.remove(this);
            pane.repaint();
        } else {
            repaint();
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (started == 0) {                                     // the clock starts when there is something to see
            started = System.nanoTime();
            timer.start();
        }
        float t = seconds();
        int w = getParent().getWidth(), h = getParent().getHeight();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float page = Math.max(0, Math.min(1, 1 - (t - HOLD) / FADE));
        g2.setComposite(AlphaComposite.SrcOver.derive(page));
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        float arrive = Math.min(1, t / 0.3f), eased = 1 - (1 - arrive) * (1 - arrive) * (1 - arrive);
        g2.setComposite(AlphaComposite.SrcOver.derive(page * (0.25f + 0.75f * eased)));
        float size = 116 * (0.86f + 0.14f * eased);
        Logo.paint(g2, (w - size) / 2f, h / 2f - 92 + (116 - size) / 2f, size);
        g2.setFont(Theme.display(34f, Font.PLAIN));
        FontMetrics fm = g2.getFontMetrics();
        String name = "Aether Audio";
        g2.setColor(Theme.TEXT);
        g2.drawString(name, (w - fm.stringWidth(name)) / 2, h / 2 + 76 + Math.round((1 - eased) * 8));
        g2.dispose();
    }
}
