package aether;

import javax.swing.JButton;
import java.util.function.Consumer;

/** The Microphone tab: listen to the microphone, set its sensitivity and clean up the noise. */
final class MicPage extends LivePage {
    MicPage(App app) {
        super(app, "Microphone", "Check how you sound, set the level and take the noise out - nothing is recorded.");

        // ---------------------------------------------------------------- monitor
        Widgets.Round monitor = card("Monitor", 0, 0);
        monitor.add(devices("Microphone", "micDevice", LiveAudio.DEFAULT, true,
                new String[][]{{LiveAudio.DEFAULT, "System default"}}, this::restartMic));
        monitor.add(devices("Hear myself on", "micMonitor", "off", false,
                new String[][]{{"off", "Off"}, {LiveAudio.DEFAULT, "System default"}}, this::restartMic));
        monitor.add(devices("Send to", "micSend", "off", false,
                new String[][]{{"off", "Off"}, {LiveAudio.DEFAULT, "System default"}}, this::restartMic));
        monitor.add(Widgets.vgap(8));
        monitor.add(note("Use headphones when you hear yourself: speakers would feed back into the microphone."));
        monitor.add(Widgets.vgap(14));
        monitor.add(micSwitch());

        // ---------------------------------------------------------------- sound
        Widgets.Round sound = card("Sound", 1, 1);
        sound.add(slider("Sensitivity", -20, 30, Math.round(live.voice.gain), LivePage::decibels, v -> {
            live.voice.gain = v;
            app.settings.set("micGain", String.valueOf(v));
        }));
        sound.add(slider("Noise gate", -90, -20, Math.round(live.voice.gate), v -> v <= -89 ? "Off" : "silent below " + v + " dB", v -> {
            live.voice.gate = v;
            app.settings.set("micGate", String.valueOf(v));
        }));
        sound.add(Widgets.vgap(8));
        sound.add(row("Noise cancellation", new Widgets.Segmented(
                new String[][]{{"0.0", "Off"}, {"0.25", "Low"}, {"0.5", "Medium"}, {"1.0", "High"}},
                String.valueOf(live.voice.noise), v -> {
            live.voice.noise = Float.parseFloat(v);
            app.settings.set("micNoise", v);
        })));
        JButton learn = Widgets.button("Learn my room's noise", Widgets.Kind.SECONDARY, null);
        learn.addActionListener(e -> {
            if (!live.mic.running()) {
                app.toast("Start the microphone first, then press this and stay quiet for two seconds.", App.Toast.INFO);
                return;
            }
            live.voice.learnNoise(2);
            app.toast("Stay quiet for two seconds...", App.Toast.INFO);
        });
        JButton forget = Widgets.button("Forget", Widgets.Kind.GHOST, () -> live.voice.forgetNoise());
        sound.add(Widgets.vgap(8));
        sound.add(row("", learn, forget));
        whileShown(() -> {
            String text = live.voice.learn > 0 && live.mic.running() ? "Listening..."
                    : live.voice.hasNoiseProfile() ? "Learn the noise again" : "Learn my room's noise";
            if (!learn.getText().equals(text)) learn.setText(text);
        });
        sound.add(Widgets.vgap(8));
        sound.add(row("Low cut", onOff("micLowCut", live.voice.lowCut, on -> live.voice.lowCut = on)));
        sound.add(Widgets.vgap(8));
        sound.add(row("Automatic level", onOff("micAuto", live.voice.autoLevel, on -> live.voice.autoLevel = on)));
        sound.add(Widgets.vgap(10));
        sound.add(note("Low cut removes rumble and desk bumps. Automatic level keeps your voice about as loud whether you lean in or away."));

        // ---------------------------------------------------------------- where it can be used
        card("Use it in calls and games", 0, 2).add(cableHelp());
    }

    private Widgets.Segmented onOff(String key, boolean on, Consumer<Boolean> changed) {
        return new Widgets.Segmented(new String[][]{{"on", "On"}, {"off", "Off"}}, on ? "on" : "off", v -> {
            app.settings.set(key, v);
            changed.accept(v.equals("on"));
        });
    }

    /** How the cleaned (or changed) voice gets into another program; also shown on the Voice changer tab. */
    static javax.swing.JComponent cableHelp() {
        javax.swing.JPanel col = Widgets.column();
        col.add(note("Other programs can only hear the changed voice through a <b>virtual audio cable</b>, a free extra "
                + "program you install yourself (VB-CABLE on Windows, BlackHole on macOS):<br><br>"
                + "1. Install it and restart Aether Audio.<br>"
                + "2. On the Microphone tab set <b>Send to</b> to <b>CABLE Input</b>.<br>"
                + "3. In Discord, Zoom, a game... choose <b>CABLE Output</b> as the microphone."));
        col.add(Widgets.vgap(10));
        col.add(row(null, Widgets.button("Get VB-CABLE", Widgets.Kind.SECONDARY,
                () -> App.systemOpen("https://vb-audio.com/Cable/"))));
        col.setAlignmentX(0f);
        return col;
    }
}
