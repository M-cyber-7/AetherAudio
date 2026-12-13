package aether;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;

/**
 * The Sound output tab: an equalizer for what you hear. It always works on the app's own player; for the sound of the
 * whole computer the sound has to be passed through a virtual audio cable and back out to the speakers.
 */
final class OutputPage extends LivePage {
    private static final Object[][] PRESETS = {
            {"Flat", new int[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0}},
            {"Bass boost", new int[]{7, 6, 4, 2, 0, 0, 0, 0, 0, 0}},
            {"Clear voices", new int[]{-6, -4, -2, 0, 1, 3, 4, 3, 1, 0}},
            {"Bright", new int[]{0, 0, 0, 0, 0, 1, 2, 4, 5, 5}},
            {"Night", new int[]{-8, -6, -4, -1, 0, 1, 2, 1, -1, -2}}};

    private final JSlider[] bands = new JSlider[Dsp.BANDS.length];

    OutputPage(App app) {
        super(app, "Sound output", "Shape what you hear: more bass, clearer voices, one ear or both.");

        // ---------------------------------------------------------------- equalizer
        Widgets.Round eq = card("Equalizer", 0, 0);
        JPanel presets = new JPanel(new Widgets.WrapLayout(java.awt.FlowLayout.LEFT, 6, 4));
        presets.setOpaque(false);
        presets.setAlignmentX(0f);
        for (Object[] p : PRESETS) {
            JButton b = Widgets.button((String) p[0], Widgets.Kind.SECONDARY, () -> {
                int[] values = (int[]) p[1];
                for (int i = 0; i < bands.length; i++) bands[i].setValue(values[i]);
            });
            presets.add(b);
        }
        eq.add(presets);
        eq.add(Widgets.vgap(12));
        JPanel row = new JPanel(new GridLayout(1, Dsp.BANDS.length, 2, 0));
        row.setOpaque(false);
        row.setAlignmentX(0f);
        for (int i = 0; i < Dsp.BANDS.length; i++) row.add(band(i));
        row.setPreferredSize(new Dimension(440, 210));
        row.setMaximumSize(new Dimension(560, 210));
        eq.add(row);
        eq.add(Widgets.vgap(14));
        eq.add(slider("Loudness", -12, 12, Math.round(live.number("eqPre", 0)), LivePage::decibels, v -> set("eqPre", v)));
        eq.add(slider("Balance", -100, 100, Math.round(live.number("eqBalance", 0) * 100),
                v -> v == 0 ? "centre" : Math.abs(v) + "% " + (v < 0 ? "left" : "right"), v -> set("eqBalance", v / 100f)));
        eq.add(Widgets.vgap(8));
        eq.add(LivePage.row("Channels", new Widgets.Segmented(new String[][]{{"off", "Stereo"}, {"on", "Mono"}},
                app.settings.get("eqMono", "off"), v -> {
            app.settings.set("eqMono", v);
            live.applyEqualizer();
        })));
        eq.add(Widgets.vgap(10));
        eq.add(note("These work on the app's own <b>Player</b> straight away."));

        // ---------------------------------------------------------------- the whole computer
        Widgets.Round route = card("All sound on this computer", 1, 1);
        route.add(note("To shape the sound of every program, it has to pass through a <b>virtual audio cable</b> (a free "
                + "extra program, for example VB-CABLE):<br><br>"
                + "1. Install it and restart Aether Audio.<br>"
                + "2. In the system's sound settings make <b>CABLE Input</b> the output.<br>"
                + "3. Below, take the sound from <b>CABLE Output</b> and play it on your speakers, then press Start.<br><br>"
                + "When you stop, set your speakers as the output again, or you will hear nothing."));
        route.add(Widgets.vgap(8));
        route.add(LivePage.row(null, Widgets.button("Get VB-CABLE", Widgets.Kind.GHOST,
                () -> App.systemOpen("https://vb-audio.com/Cable/"))));
        route.add(Widgets.vgap(8));
        route.add(devices("Take sound from", "outSource", LiveAudio.DEFAULT, true,
                new String[][]{{LiveAudio.DEFAULT, "Choose..."}}, this::restart));
        route.add(devices("Play it on", "outDest", LiveAudio.DEFAULT, false,
                new String[][]{{LiveAudio.DEFAULT, "Choose..."}}, this::restart));
        route.add(Widgets.vgap(12));

        JButton button = Widgets.button("Start", Widgets.Kind.PRIMARY, null);
        JLabel state = Widgets.muted("Off");
        state.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 0));
        Runnable show = () -> {
            boolean on = live.output.running();
            String text = on ? "Stop" : "Start";
            if (!button.getText().equals(text)) button.setText(text);
            String says = on ? "Sound is passing through" : live.output.error() != null ? live.output.error() : "Off";
            if (!state.getText().equals(says)) {
                state.setText(says);
                state.setForeground(on ? Theme.GOOD : Theme.MUTED);
            }
        };
        button.addActionListener(e -> {
            String why = null;
            if (live.output.running()) live.output.stop();
            else why = live.startOutput();
            if (why != null) app.toast(why, App.Toast.WARN);
            app.liveChanged();
            show.run();
        });
        whenShown(show);
        whileShown(show);
        route.add(LivePage.row(null, button, state));
    }

    private JPanel band(int i) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(false);
        JSlider s = new JSlider(SwingConstants.VERTICAL, -12, 12, Math.round(live.number("eq" + i, 0)));
        s.setOpaque(false);
        s.setFocusable(false);
        s.setToolTipText(decibels(s.getValue()));
        s.addChangeListener(e -> {
            s.setToolTipText(decibels(s.getValue()));
            set("eq" + i, s.getValue());
        });
        bands[i] = s;
        int hz = Dsp.BANDS[i];
        JLabel name = Widgets.muted(hz < 1000 ? String.valueOf(hz) : hz / 1000 + "k");
        name.setHorizontalAlignment(SwingConstants.CENTER);
        p.add(s, BorderLayout.CENTER);
        p.add(name, BorderLayout.SOUTH);
        return p;
    }

    private void set(String key, float value) {
        app.settings.set(key, String.valueOf(value));
        live.applyEqualizer();
    }

    private void restart() {
        if (!live.output.running()) return;
        String why = live.startOutput();
        if (why != null) {
            live.output.stop();
            app.toast(why, App.Toast.WARN);
        }
        app.liveChanged();
    }
}
