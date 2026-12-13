package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/** How the app looks: light or dark mode, the colour theme, animations and the interface size. */
public final class AppearancePage extends JPanel {
    private final App app;

    public AppearancePage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);

        JPanel col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);
        Widgets.header(col, "Appearance", "Appearance", "Light or dark, the colours, motion and size.");
        Responsive layout = new Responsive(1080, 36);             // two columns when there is room
        col.add(layout);

        // ---------------------------------------------------------------- mode
        Widgets.Round mode = card("Mode");
        ModeToggle toggle = new ModeToggle(app, 300, 68);
        toggle.setAlignmentX(0f);
        mode.add(toggle);
        mode.add(Widgets.vgap(8));
        mode.add(Widgets.left(Widgets.muted("Press to swap them. The same switch is at the bottom of the sidebar.")));
        layout.add(spaced(mode), 0, 0);

        // ---------------------------------------------------------------- colour themes
        Widgets.Round colors = card("Color theme");
        colors.add(Widgets.left(Widgets.muted("Each theme has a light and a dark side - press the one you want to see.")));
        colors.add(Widgets.vgap(12));
        JPanel grid = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 12, 12));
        grid.setOpaque(false);
        grid.setAlignmentX(0f);
        for (Theme.Look look : Theme.LOOKS) grid.add(new Swatch(look));
        // how many fit in a row, and so how tall this is, is only known once the width is
        grid.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                grid.revalidate();
            }
        });
        colors.add(grid);
        layout.add(spaced(colors), 1, 1);

        // ---------------------------------------------------------------- decoration style
        Widgets.Round decor = card("Decoration");
        decor.add(Widgets.left(Widgets.muted("What turns and drifts around the app, in the colors of your theme.")));
        decor.add(Widgets.vgap(12));
        JPanel styles = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 12, 12));
        styles.setOpaque(false);
        styles.setAlignmentX(0f);
        for (String[] s : Decor.STYLES) styles.add(new StyleTile(s[0], s[1], s[2]));
        styles.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                styles.revalidate();
            }
        });
        decor.add(styles);
        layout.add(spaced(decor), 1, 2);

        // ---------------------------------------------------------------- motion and size
        Widgets.Round motion = card("Motion and size");
        JPanel fxRow = row("Animations");
        fxRow.add(new Widgets.Segmented(new String[][]{{"on", "On"}, {"off", "Off"}}, app.settings.get("animations", "on"), v -> {
            app.settings.set("animations", v);
            Fx.setEnabled(v.equals("on"));
            app.frame.repaint();
        }));
        motion.add(fxRow);
        motion.add(Widgets.vgap(8));
        motion.add(Widgets.left(Widgets.muted("Particles and motion. They pause while the window is not in use.")));
        motion.add(Widgets.vgap(16));
        JPanel sizeRow = row("Interface size");
        JLabel sizeNote = Widgets.muted(sizeNote());
        sizeRow.add(new Widgets.Segmented(new String[][]{{"auto", "Auto"}, {"1.0", "100%"}, {"1.25", "125%"}, {"1.5", "150%"}, {"2.0", "200%"}, {"2.5", "250%"}},
                app.settings.get("uiScale", "auto"), v -> {
            app.settings.set("uiScale", v);
            if (v.equals("auto")) app.settings.set("autoScale", null);
            java.awt.Point from = Wave.origin(this);
            SwingUtilities.invokeLater(() -> {                     // after the click has been handled
                if (Wave.reveal(app.frame, from, () -> Scaling.applyLive(app.frame))) sizeNote.setText(sizeNote());
                else offerRestart();
            });
        }));
        motion.add(sizeRow);
        motion.add(Widgets.vgap(8));
        motion.add(Widgets.left(sizeNote));
        layout.add(spaced(motion), 0, 3);

        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);
    }

    /** A card with room below it. */
    private static JPanel spaced(Widgets.Round card) {
        JPanel box = Widgets.column();
        box.add(card);
        box.add(Widgets.vgap(20));
        return box;
    }

    private static Widgets.Round card(String title) {
        Widgets.Round r = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
        r.setLayout(new BoxLayout(r, BoxLayout.Y_AXIS));
        r.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
        r.setAlignmentX(0f);
        r.add(Widgets.left(Widgets.heading(title)));
        r.add(Widgets.vgap(12));
        return r;
    }

    private static JPanel row(String name) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        p.setOpaque(false);
        p.add(Widgets.label(name, 14f, Font.PLAIN, Theme.TEXT));
        p.setAlignmentX(0f);
        return p;
    }

    private static String sizeNote() {
        return String.format("Auto fits the size to your screen (now %d%%).", Math.round(Scaling.current() * 100));
    }

    /** Only where the size cannot be changed while running (Linux). */
    private void offerRestart() {
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            app.toast("macOS sets the interface size itself.", App.Toast.INFO);
            return;
        }
        boolean busy = app.isBusy();
        int r = JOptionPane.showConfirmDialog(app.frame, busy
                        ? "The new size applies the next time Aether Audio starts. A job is running, so it cannot restart now."
                        : "Restart Aether Audio now to use the new size?",
                "Interface size", busy ? JOptionPane.DEFAULT_OPTION : JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (!busy && r == JOptionPane.YES_OPTION && !Scaling.restart())
            app.toast("Could not restart by itself - close and open Aether Audio again.", App.Toast.WARN);
    }

    /**
     * A colour theme: a small picture of the app in its light mode (left half) and dark mode (right half). Pressing a
     * half chooses the theme in that mode.
     */
    private final class Swatch extends JButton {
        private static final int W = 224, H = 132, PICTURE = 96;

        private final Theme.Look look;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 14f);
        private final java.util.function.BooleanSupplier keyboardFocus = Widgets.keyboardFocus(this);
        private Boolean clickedDark;                       // the half that was pressed; the keyboard keeps the mode

        Swatch(Theme.Look look) {
            this.look = look;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRequestFocusEnabled(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(W, H));
            setToolTipText(look.name + ": press the left half for light, the right half for dark");
            getAccessibleContext().setAccessibleName(look.name + " color theme");
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    clickedDark = e.getX() >= getWidth() / 2;
                }

            });
            addActionListener(e -> {
                boolean toDark = clickedDark != null ? clickedDark : Theme.isDark();
                clickedDark = null;
                java.awt.Point from = Wave.origin(this);
                SwingUtilities.invokeLater(() -> app.switchLook(look.id, toDark, from));   // after the click
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            boolean chosen = look.id.equals(Theme.lookId());
            int w = getWidth();
            RoundRectangle2D frame = new RoundRectangle2D.Float(3, 3, w - 6, PICTURE, 22, 22);
            Graphics2D half = (Graphics2D) g2.create();
            half.clip(frame);
            picture(half, false, 3, 3, (w - 6) / 2, PICTURE);
            picture(half, true, 3 + (w - 6) / 2, 3, w - 6 - (w - 6) / 2, PICTURE);
            half.dispose();
            float h = hover.get();
            g2.setStroke(new BasicStroke(chosen ? 3f : 1f + h));
            g2.setColor(chosen ? Theme.blue() : Theme.mix(Theme.BORDER, Theme.BORDER_HI, h));
            g2.draw(frame);
            if (keyboardFocus.getAsBoolean()) {
                g2.setStroke(new BasicStroke(1.5f));
                g2.setColor(Theme.TEXT);
                g2.drawRoundRect(0, 0, w - 1, PICTURE + 5, 26, 26);
            }
            g2.setFont(Theme.font(14f, chosen ? Font.BOLD : Font.PLAIN));
            g2.setColor(Theme.TEXT);
            g2.drawString(look.name, 6, H - 10);
            if (chosen) {
                String mode = Theme.isDark() ? "Dark" : "Light";
                g2.setFont(Theme.font(12f, Font.BOLD));
                int tw = g2.getFontMetrics().stringWidth(mode) + 18;
                g2.setColor(Theme.ACCENT);
                g2.fillRoundRect(w - tw - 4, H - 25, tw, 20, 20, 20);
                g2.setColor(Theme.INK);
                g2.drawString(mode, w - tw + 5, H - 11);
            }
            g2.dispose();
        }

        /** A tiny version of the window in one mode: sidebar, a card with lines of text, the accent buttons. */
        private void picture(Graphics2D g, boolean dark, int x, int y, int w, int h) {
            Color bg = look.color(dark, 0), surface = look.color(dark, 2), line = look.color(dark, 4);
            Color text = look.color(dark, 7), muted = look.color(dark, 9);
            g.setColor(bg);
            g.fillRect(x, y, w, h);
            g.setColor(look.color(dark, 1));
            g.fillRect(x, y, 22, h);
            g.setColor(look.accent);
            g.fillRoundRect(x + 4, y + 16, 14, 7, 7, 7);
            g.setColor(muted);
            for (int i = 0; i < 3; i++) g.fillRoundRect(x + 5, y + 30 + i * 11, 12, 3, 3, 3);
            g.setPaint(new java.awt.GradientPaint(x + 28, y, Theme.mix(surface, look.deep, dark ? 0.6 : 0.34),
                    x + w, y + 24, Theme.mix(surface, look.accent, dark ? 0.2 : 0.5)));
            g.fillRoundRect(x + 28, y + 9, w - 36, 24, 9, 9);
            g.setColor(surface);
            g.fillRoundRect(x + 28, y + 39, w - 36, h - 47, 10, 10);
            g.setColor(line);
            g.setStroke(new BasicStroke(1f));
            g.drawRoundRect(x + 28, y + 39, w - 36, h - 47, 10, 10);
            g.setColor(text);
            g.fillRoundRect(x + 35, y + 48, w - 62, 5, 5, 5);
            g.setColor(muted);
            g.fillRoundRect(x + 35, y + 59, w - 52, 4, 4, 4);
            g.setColor(look.accent);
            g.fillRoundRect(x + 35, y + 71, 30, 12, 12, 12);
            g.setColor(dark ? look.lighter : look.deep);
            g.fillOval(x + w - 24, y + 71, 12, 12);
        }
    }

    /** One decoration style, shown as a small banner. */
    private final class StyleTile extends JButton {
        private static final int W = 184, H = 112, PICTURE = 78;

        private final String id, name;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 14f);
        private final java.util.function.BooleanSupplier keyboardFocus = Widgets.keyboardFocus(this);
        private float time = 1.3f;

        StyleTile(String id, String name, String about) {
            this.id = id;
            this.name = name;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRequestFocusEnabled(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(W, H));
            setToolTipText(name + ": " + about);
            getAccessibleContext().setAccessibleName(name + " decoration");
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
            Fx.ambient(this, dt -> {                                  // the one pointed at or chosen moves
                if (!getModel().isRollover() && !id.equals(Decor.id())) return false;
                time += dt;
                return true;
            });
            addActionListener(e -> {
                java.awt.Point from = Wave.origin(this);
                SwingUtilities.invokeLater(() -> app.switchDecor(id, from));       // after the click
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            boolean chosen = id.equals(Decor.id()), dark = Theme.isDark();
            int w = getWidth();
            RoundRectangle2D frame = new RoundRectangle2D.Float(3, 3, w - 6, PICTURE, 22, 22);
            g2.setPaint(new java.awt.GradientPaint(0, 0, Theme.mix(Theme.SURFACE, Theme.ACCENT_HI, dark ? 0.5 : 0.28),
                    w, PICTURE, Theme.mix(Theme.SURFACE, Theme.ACCENT, dark ? 0.14 : 0.4)));
            g2.fill(frame);
            Graphics2D art = (Graphics2D) g2.create();
            art.clip(frame);
            Decor.banner(id, art, 14, 13, w - 28, PICTURE - 20, time, 0.95f, dark);
            art.dispose();
            float h = hover.get();
            g2.setStroke(new BasicStroke(chosen ? 3f : 1f + h));
            g2.setColor(chosen ? Theme.blue() : Theme.mix(Theme.BORDER, Theme.BORDER_HI, h));
            g2.draw(frame);
            if (keyboardFocus.getAsBoolean()) {
                g2.setStroke(new BasicStroke(1.5f));
                g2.setColor(Theme.TEXT);
                g2.drawRoundRect(0, 0, w - 1, PICTURE + 5, 26, 26);
            }
            g2.setFont(Theme.font(14f, chosen ? Font.BOLD : Font.PLAIN));
            g2.setColor(Theme.TEXT);
            g2.drawString(name, 6, H - 10);
            g2.dispose();
        }
    }

    private static final class Column extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 200; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
