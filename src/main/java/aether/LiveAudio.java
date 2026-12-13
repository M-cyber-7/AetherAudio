package aether;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Line;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

/**
 * Live sound: reads a microphone (or another source), runs it through {@link Dsp} and writes it to one or two
 * outputs, a hundredth of a second at a time. Two of these run independently: the microphone, and the computer's own
 * sound on its way to the speakers.
 *
 * Nothing is opened until the user presses Start, and nothing is recorded or sent anywhere.
 */
final class LiveAudio {
    static final int RATE = 48000, BLOCK = 480;                  // 10 ms

    /** Chosen in the device lists for "whatever the system uses". */
    static final String DEFAULT = "";

    // ================================================================== devices
    static List<String> inputs() {
        return devices(TargetDataLine.class);
    }

    static List<String> outputs() {
        return devices(SourceDataLine.class);
    }

    private static List<String> devices(Class<?> kind) {
        List<String> names = new ArrayList<>();
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            try {
                Mixer m = AudioSystem.getMixer(info);
                if (!m.isLineSupported(new Line.Info(kind))) continue;
                String name = info.getName();
                // Windows' own stand-ins for "the default device", which is offered separately
                if (name.startsWith("Primary ") || name.startsWith("Port ")) continue;
                if (!names.contains(name)) names.add(name);
            } catch (RuntimeException ignored) {
            }
        }
        return names;
    }

    /** A headset's microphone and earphones can share one name, so what the device can do matters too. */
    private static Mixer mixer(String name, Class<?> kind) throws Exception {
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (!info.getName().equals(name)) continue;
            Mixer m = AudioSystem.getMixer(info);
            if (m.isLineSupported(new Line.Info(kind))) return m;
        }
        throw new IllegalStateException("The device \"" + name + "\" is not there any more.");
    }

    // ================================================================== ends of the pipe
    /** Where sound comes from: fills two-channel samples, returns false when there is no more. */
    interface Source {
        boolean read(float[] stereo, int frames) throws Exception;

        void close();
    }

    interface Sink {
        void write(float[] stereo, int frames);

        void close();
    }

    static Source source(String name) throws Exception {
        TargetDataLine line = null;
        int channels = 2;
        Exception problem = null;
        for (int c = 2; c >= 1 && line == null; c--) {           // some microphones only offer one channel
            AudioFormat format = new AudioFormat(RATE, 16, c, true, false);
            try {
                line = name.equals(DEFAULT) ? AudioSystem.getTargetDataLine(format)
                        : (TargetDataLine) mixer(name, TargetDataLine.class).getLine(new javax.sound.sampled.DataLine.Info(TargetDataLine.class, format));
                line.open(format, BLOCK * 8 * c * 2);
                channels = c;
            } catch (Exception e) {
                problem = e;
                line = null;
            }
        }
        if (line == null) throw problem;
        line.start();
        TargetDataLine open = line;
        int count = channels;
        byte[] bytes = new byte[BLOCK * count * 2];
        return new Source() {
            @Override
            public boolean read(float[] stereo, int frames) {
                // fallen behind (the computer was busy): skip to the present rather than lag for ever
                while (open.available() > bytes.length * 5) open.read(bytes, 0, bytes.length);
                int got = 0;
                while (got < bytes.length) {
                    int n = open.read(bytes, got, bytes.length - got);
                    if (n <= 0) return false;                    // the line was closed
                    got += n;
                }
                for (int f = 0; f < frames; f++) {
                    int at = f * count * 2;
                    float left = ((short) ((bytes[at] & 0xff) | (bytes[at + 1] << 8))) / 32768f;
                    float right = count == 1 ? left : ((short) ((bytes[at + 2] & 0xff) | (bytes[at + 3] << 8))) / 32768f;
                    stereo[2 * f] = left;
                    stereo[2 * f + 1] = right;
                }
                return true;
            }

            @Override
            public void close() {
                open.stop();
                open.close();
            }
        };
    }

    static Sink sink(String name) throws Exception {
        AudioFormat format = new AudioFormat(RATE, 16, 2, true, false);
        SourceDataLine line = name.equals(DEFAULT) ? AudioSystem.getSourceDataLine(format)
                : (SourceDataLine) mixer(name, SourceDataLine.class).getLine(new javax.sound.sampled.DataLine.Info(SourceDataLine.class, format));
        line.open(format, BLOCK * 4 * 8);                        // room for 80 ms
        line.start();
        line.write(new byte[BLOCK * 4 * 3], 0, BLOCK * 4 * 3);    // 30 ms of silence ahead, against gaps
        byte[] bytes = new byte[BLOCK * 4];
        return new Sink() {
            @Override
            public void write(float[] stereo, int frames) {
                for (int i = 0; i < frames * 2; i++) {
                    int v = Math.round(Math.max(-1, Math.min(1, stereo[i])) * 32767);
                    bytes[2 * i] = (byte) v;
                    bytes[2 * i + 1] = (byte) (v >> 8);
                }
                // an output running a little slow would otherwise hold the input up: drop a block instead
                if (line.available() >= frames * 4) line.write(bytes, 0, frames * 4);
            }

            @Override
            public void close() {
                line.stop();
                line.flush();
                line.close();
            }
        };
    }

    /** What happens to each block, in place (two channels). */
    interface Work {
        void on(float[] stereo, int frames);
    }

    // ================================================================== one running pipe
    static final class Pipe {
        private volatile Thread thread;
        private volatile Source source;
        private final List<Sink> sinks = new ArrayList<>();
        private volatile String error;
        private volatile Runnable ended = () -> {};

        boolean running() {
            return thread != null;
        }

        /** Why it stopped by itself, or null. */
        String error() {
            return error;
        }

        synchronized void start(Source from, List<Sink> to, Work work) {
            stop();
            error = null;
            source = from;
            synchronized (sinks) {
                sinks.addAll(to);
            }
            Thread t = new Thread(() -> {
                float[] block = new float[BLOCK * 2];
                try {
                    while (thread == Thread.currentThread() && from.read(block, BLOCK)) {
                        work.on(block, BLOCK);
                        synchronized (sinks) {
                            for (Sink s : sinks) s.write(block, BLOCK);
                        }
                    }
                } catch (Exception e) {
                    if (thread == Thread.currentThread()) error = String.valueOf(e.getMessage());
                } finally {
                    from.close();
                    if (thread == Thread.currentThread()) {      // ended on its own (a device was unplugged)
                        if (error == null) error = "The sound stopped - was the device unplugged?";
                        thread = null;
                        closeSinks();
                        ended.run();
                    }
                }
            }, "aether-live");
            t.setDaemon(true);
            t.setPriority(Thread.MAX_PRIORITY);
            thread = t;
            t.start();
        }

        synchronized void stop() {
            Thread t = thread;
            thread = null;
            if (t != null) {
                try {
                    t.join(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (t.isAlive() && source != null) source.close();   // stuck in a read: closing the line frees it
            }
            closeSinks();
        }

        private void closeSinks() {
            synchronized (sinks) {
                for (Sink s : sinks) s.close();
                sinks.clear();
            }
        }
    }

    // ================================================================== what the app keeps
    final Dsp.Voice voice = new Dsp.Voice(RATE);
    final Dsp.Equalizer equalizer = new Dsp.Equalizer(RATE);        // for the sound routed through a virtual cable
    final Dsp.Equalizer playerEq = new Dsp.Equalizer(44100);        // the same settings, for the app's own player
    volatile Runnable changed = () -> {};                            // a pipe stopped by itself
    final Pipe mic = new Pipe(), output = new Pipe();
    private final Settings settings;
    volatile String micProblem;                                      // why the microphone did not start, or null

    LiveAudio(Settings settings) {
        this.settings = settings;
        voice.gain = number("micGain", 0);
        voice.gate = number("micGate", -90);
        voice.noise = number("micNoise", 0.5f);
        voice.lowCut = !"off".equals(settings.get("micLowCut", "on"));
        voice.autoLevel = "on".equals(settings.get("micAuto", "off"));
        voice.effect = settings.get("voiceEffect", "normal");
        voice.semitones = number("voicePitch", 0);
        applyEqualizer();
        mic.ended = () -> changed.run();
        output.ended = () -> changed.run();
    }

    /** Hands the equalizer settings on the Sound output tab to both equalizers. */
    void applyEqualizer() {
        for (Dsp.Equalizer e : new Dsp.Equalizer[]{equalizer, playerEq}) {
            for (int i = 0; i < Dsp.BANDS.length; i++) e.band(i, number("eq" + i, 0));
            e.preamp = number("eqPre", 0);
            e.balance = number("eqBalance", 0);
            e.mono = "on".equals(settings.get("eqMono", "off"));
        }
    }

    float number(String key, float def) {
        try {
            return Float.parseFloat(settings.get(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * Starts the microphone with the devices chosen in the settings. Returns null, or why it could not start.
     * "Hear myself" and "Send to" are each a device, or "off".
     */
    String startMic() {
        mic.stop();                                          // a device cannot always be opened twice
        voice.learn = 0;                                     // a noise lesson cut short by Stop is over
        micProblem = null;
        String from = settings.get("micDevice", DEFAULT);
        List<Sink> to = new ArrayList<>();
        Source in = null;
        try {
            in = source(from);
            for (String key : new String[]{"micMonitor", "micSend"}) {
                String name = settings.get(key, "off");
                if (!name.equals("off") && !(key.equals("micSend") && name.equals(settings.get("micMonitor", "off")))) {
                    to.add(sink(name));
                }
            }
        } catch (Exception e) {
            if (in != null) in.close();
            for (Sink s : to) s.close();
            return micProblem = "Could not open the " + (in == null ? "microphone" : "output") + ": " + e.getMessage();
        }
        float[] one = new float[BLOCK];
        mic.start(in, to, (stereo, frames) -> {
            for (int i = 0; i < frames; i++) one[i] = (stereo[2 * i] + stereo[2 * i + 1]) / 2;
            voice.process(one, frames);
            for (int i = 0; i < frames; i++) stereo[2 * i] = stereo[2 * i + 1] = one[i];
        });
        return null;
    }

    /** Takes the sound of a virtual cable (or other source) through the equalizer to the speakers. */
    String startOutput() {
        String from = settings.get("outSource", DEFAULT), to = settings.get("outDest", DEFAULT);
        String why = loopProblem(from, to);
        if (why != null) return why;
        output.stop();
        Source in = null;
        try {
            in = source(from);
            output.start(in, List.of(sink(to)), equalizer::process);
            return null;
        } catch (Exception e) {
            if (in != null) in.close();
            return "Could not open the " + (in == null ? "source" : "speakers") + ": " + e.getMessage();
        }
    }

    /** A source that hears the speakers would feed back into them, louder each time round. */
    static String loopProblem(String from, String to) {
        String f = from.toLowerCase(), t = to.toLowerCase();
        if (from.equals(DEFAULT)) return "Choose the source: the virtual cable that the computer plays into.";
        // "the default" may well be the cable itself, and then the sound would go round and round
        if (to.equals(DEFAULT)) return "Choose your speakers or headphones by name.";
        if (f.contains("stereo mix") || f.contains("what u hear") || f.contains("wave out")) {
            return "\"" + from + "\" hears your speakers, so playing it back to them would howl. Use a virtual cable.";
        }
        if (t.contains("cable") && f.contains("cable")) return "The source and the destination are the same cable.";
        return null;
    }

    /** Names of devices that carry sound between programs rather than to a person. */
    static boolean looksVirtual(String name) {
        String n = name.toLowerCase();
        return n.contains("cable") || n.contains("virtual") || n.contains("vb-audio") || n.contains("voicemeeter")
                || n.contains("blackhole") || n.contains("loopback") || n.contains("monitor of");
    }

    void stopAll() {
        mic.stop();
        output.stop();
    }
}
