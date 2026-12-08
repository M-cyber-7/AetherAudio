package aether;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/**
 * The small player in the sidebar, above the engine status: what is playing, with 10 seconds back, play / pause and 10 seconds
 * forward. Clicking it opens the Player tab; the picture flies between this box and the tab's screen.
 */
final class MiniPlayer extends Widgets.Round {
    private static final int FLIGHT_MS = 420;
    private static final int AROUND = 78;             // height of everything but the picture

    private final App app;
    private final PlayerPage player;
    private final Thumb thumb = new Thumb();
    private final JLabel title = Widgets.label("Player", 12f, Font.BOLD, Theme.TEXT);
    private final PlayerPage.IconButton back, play, forward;
    private final Fx.Anim hover = new Fx.Anim(this, 0, 14f);
    private boolean compact;
    private int thumbHeight = 105;
    private boolean open;                  // the Player tab is showing, so the picture is over there
    private Flight flight;

    MiniPlayer(App app, PlayerPage player) {
        super(Theme.SURFACE, Theme.BORDER, 0);
        this.app = app;
        this.player = player;
        setLayout(null);
        setAlignmentX(0f);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText("Open the player");

        back = new PlayerPage.IconButton("back", "Back 10 seconds", () -> player.skip(-10));
        play = new PlayerPage.IconButton("play", "Play / pause", player::toggle);
        forward = new PlayerPage.IconButton("forward", "Forward 10 seconds", () -> player.skip(10));
        play.primary = true;
        back.small = play.small = forward.small = true;

        add(thumb);
        add(title);
        add(back);
        add(play);
        add(forward);

        MouseAdapter openIt = new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && ((JComponent) e.getSource()).contains(e.getPoint())) app.showPage("player");
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                hover.to(1);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (getMousePosition(true) == null) hover.to(0);
            }
        };
        addMouseListener(openIt);
        thumb.addMouseListener(openIt);
        title.addMouseListener(openIt);

        player.watch(this::refresh, () -> {
            if (!open) thumb.repaint();          // a new video frame (called from the decoder's thread)
        });
        Fx.ambient(thumb, dt -> !open && flight == null && player.turnGears(dt), player::isPlaying);
        refresh();
    }

    // ------------------------------------------------------------------ size: smaller when the sidebar is short
    /** Fits the box into {@code room} pixels of height. */
    void setRoom(int room) {
        boolean small = room < 68 + AROUND;
        int wide = Math.max(60, (getWidth() > 0 ? getWidth() : 200) - 14);
        int picture = Math.max(68, Math.min(Math.round(wide * 9 / 16f), room - AROUND));
        if (small != compact || picture != thumbHeight) {
            compact = small;
            thumbHeight = picture;
            revalidate();
            repaint();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, compact ? 96 : thumbHeight + AROUND);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();                  // never squeezed: the buttons would stick out
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    /** Places picture, title and the three buttons; compact mode puts a small picture beside the title. */
    @Override
    public void doLayout() {
        int w = getWidth(), row;
        if (compact) {
            thumb.setBounds(7, 7, 62, 36);
            title.setHorizontalAlignment(SwingConstants.LEFT);
            title.setBounds(77, 7, w - 85, 36);
            row = 47;
        } else {
            thumb.setBounds(7, 7, w - 14, thumbHeight);
            title.setHorizontalAlignment(SwingConstants.CENTER);
            title.setBounds(10, thumbHeight + 11, w - 20, 17);
            row = thumbHeight + 30;
        }
        int x = (w - (30 + 36 + 30 + 2 * 14)) / 2;
        back.setBounds(x, row + 3, 30, 30);
        play.setBounds(x + 44, row, 36, 36);
        forward.setBounds(x + 94, row + 3, 30, 30);
    }

    // ------------------------------------------------------------------ state
    private void refresh() {
        String name = player.trackName();
        title.setText(name == null ? "Player" : name);
        String icon = player.isPlaying() ? "pause" : "play";
        if (!icon.equals(play.icon)) {
            play.icon = icon;
            play.repaint();
        }
        back.setEnabled(name != null);
        forward.setEnabled(name != null);
        if (!open) thumb.repaint();
    }

    void setOpen(boolean on) {
        open = on;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        float h = hover.get();
        if (!open && h <= 0) return;
        Graphics2D g2 = Widgets.smooth(g);
        g2.setStroke(new BasicStroke(open ? 2f : 1.4f));
        g2.setColor(open ? Theme.mix(Theme.ACCENT, Theme.INK, Theme.isDark() ? 0 : 0.25) : Fx.alpha(Theme.blue(), h));
        g2.draw(new RoundRectangle2D.Float(1, 1, getWidth() - 2, getHeight() - 5, 30, 30));
        g2.dispose();
    }

    private final class Thumb extends JComponent {
        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            int w = getWidth(), h = getHeight();
            if (open || flight != null) {
                g2.setColor(Theme.SURFACE2);
                g2.fillRoundRect(0, 0, w, h, 18, 18);
                if (!compact) {
                    g2.setColor(Theme.MUTED);
                    g2.setFont(Theme.font(12f, Font.PLAIN));
                    String text = player.trackName() == null ? "Player is open" : "Playing on screen";
                    g2.drawString(text, (w - g2.getFontMetrics().stringWidth(text)) / 2, h / 2 + 4);
                }
            } else {
                player.art(g2, 0, 0, w, h, 18);
                float done = player.progress();
                if (done > 0) {
                    g2.setColor(new Color(255, 255, 255, 70));
                    g2.fillRoundRect(9, h - 6, w - 18, 3, 3, 3);
                    g2.setColor(Theme.ACCENT);
                    g2.fillRoundRect(9, h - 6, Math.round((w - 18) * done), 3, 3, 3);
                }
            }
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ the picture flying between box and screen
    /** Starts the flight; call after the page has changed. */
    void fly(boolean toScreen) {
        Rectangle begin = flight == null ? null : flight.now();
        land();
        if (!Fx.enabled() || !isShowing() || player.trackName() == null) return;
        JLayeredPane pane = app.frame.getLayeredPane();
        Rectangle box = SwingUtilities.convertRectangle(this, thumb.getBounds(), pane);
        Rectangle screen = player.screenBounds(pane);
        if (screen.width < 20 || screen.height < 20 || box.width < 10) return;
        if (begin == null) begin = toScreen ? box : screen;       // turned round half way: start where it is
        flight = new Flight(begin, toScreen ? screen : box);
        flight.setBounds(0, 0, pane.getWidth(), pane.getHeight());
        pane.add(flight, JLayeredPane.DRAG_LAYER);
        player.setFlying(true);
        thumb.repaint();
        flight.timer.start();
    }

    boolean flying() {
        return flight != null;
    }

    /** Ends the flight animation: removes the moving picture and lets both places draw it again. */
    private void land() {
        if (flight == null) return;
        flight.timer.stop();
        JComponent gone = flight;
        flight = null;
        java.awt.Container pane = gone.getParent();
        if (pane != null) {
            pane.remove(gone);
            pane.repaint();
        }
        player.setFlying(false);
        thumb.repaint();
    }

    private final class Flight extends JComponent {
        private final Rectangle from, to;
        private final long began = System.nanoTime();
        final Timer timer = new Timer(15, null);

        Flight(Rectangle from, Rectangle to) {
            this.from = from;
            this.to = to;
            timer.addActionListener(e -> {
                if (progress() >= 1) land();
                else repaint();
            });
        }

        private float progress() {
            return Math.min(1f, (System.nanoTime() - began) / (FLIGHT_MS * 1e6f));
        }

        Rectangle now() {
            float p = progress();
            float e = p < 0.5f ? 4 * p * p * p : 1 - (float) Math.pow(-2 * p + 2, 3) / 2;      // ease in and out
            return new Rectangle(Math.round(from.x + (to.x - from.x) * e), Math.round(from.y + (to.y - from.y) * e),
                    Math.round(from.width + (to.width - from.width) * e), Math.round(from.height + (to.height - from.height) * e));
        }

        @Override
        public boolean contains(int x, int y) {
            return false;                                  // clicks go through to what is underneath
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            Rectangle r = now();
            float lift = (float) Math.sin(Math.PI * progress());        // a shadow that is strongest half way
            for (int i = 3; i >= 1; i--) {
                g2.setColor(new Color(5, 10, 30, Math.round(26 * lift)));
                g2.fillRoundRect(r.x - i * 3, r.y - i * 2 + 6, r.width + i * 6, r.height + i * 4, 30, 30);
            }
            player.art(g2, r.x, r.y, r.width, r.height, 22);
            g2.dispose();
        }
    }
}
