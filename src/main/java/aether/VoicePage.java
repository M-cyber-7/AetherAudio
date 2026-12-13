package aether;

import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.RoundRectangle2D;

/** The Voice changer tab: talk as a child, a robot, a monster... while you are talking. */
final class VoicePage extends LivePage {
    private static final String[][] ABOUT = {
            {"normal", "Only cleaned up"}, {"child", "Small and high"}, {"higher", "A little higher"},
            {"deep", "Lower and fuller"}, {"monster", "Huge and rough"}, {"chipmunk", "Very squeaky"},
            {"robot", "Flat machine drone"}, {"alien", "Ringing and strange"}, {"whisper", "All breath"},
            {"radio", "Like a walkie-talkie"}, {"echo", "Repeats what you say"}, {"cave", "A large hollow room"}};

    VoicePage(App app) {
        super(app, "Voice changer", "Pick a voice and talk - it changes as you speak.");

        // ---------------------------------------------------------------- voices
        Widgets.Round voices = card("Voice", 0, 0);
        JPanel grid = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 10, 10));
        grid.setOpaque(false);
        grid.setAlignmentX(0f);
        ButtonGroup group = new ButtonGroup();
        for (Object[] e : Dsp.EFFECTS) {
            String id = (String) e[0];
            String about = "";
            for (String[] a : ABOUT) if (a[0].equals(id)) about = a[1];
            Tile tile = new Tile((String) e[1], about);
            tile.setSelected(id.equals(live.voice.effect));
            tile.addActionListener(ev -> {
                live.voice.effect = id;
                app.settings.set("voiceEffect", id);
                app.liveChanged();
            });
            group.add(tile);
            grid.add(tile);
        }
        grid.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                grid.revalidate();                          // how many fit in a row depends on the width
            }
        });
        voices.add(grid);
        voices.add(Widgets.vgap(10));
        voices.add(slider("Fine tune pitch", -12, 12, Math.round(live.voice.semitones),
                v -> v == 0 ? "as the voice is" : (v > 0 ? "+" : "") + v + " semitones", v -> {
            live.voice.semitones = v;
            app.settings.set("voicePitch", String.valueOf(v));
        }));

        // ---------------------------------------------------------------- try it
        Widgets.Round use = card("Try it", 1, 1);
        use.add(devices("Hear myself on", "micMonitor", "off", false,
                new String[][]{{"off", "Off"}, {LiveAudio.DEFAULT, "System default"}}, this::restartMic));
        use.add(Widgets.vgap(8));
        use.add(note("Choose your headphones to hear the new voice. It arrives a fraction of a second after you speak. "
                + "The microphone and its noise settings are on the Microphone tab."));
        use.add(Widgets.vgap(14));
        use.add(micSwitch());

        card("Use it in calls and games", 1, 2).add(MicPage.cableHelp());
    }

    /** One voice to choose. */
    private static final class Tile extends JToggleButton {
        private final String about;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 15f);

        Tile(String name, String about) {
            super(name);
            this.about = about;
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(160, 60));
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            boolean on = isSelected();
            RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 22, 22);
            g2.setColor(on ? Theme.ACCENT : Theme.mix(Theme.SURFACE, Theme.SURFACE2, hover.get()));
            g2.fill(shape);
            g2.setColor(on ? Theme.ACCENT : Theme.BORDER);
            g2.draw(shape);
            Color main = on ? Theme.INK : Theme.TEXT, small = on ? Theme.INK : Theme.MUTED;
            g2.setColor(main);
            g2.setFont(Theme.font(15f, Font.BOLD));
            g2.drawString(getText(), 14, 26);
            g2.setColor(small);
            g2.setFont(Theme.font(12f, Font.PLAIN));
            g2.drawString(about, 14, 45);
            g2.dispose();
        }
    }
}
