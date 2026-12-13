package aether;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plays one audio or video file. Java cannot decode video (or most audio formats) by itself, so FFmpeg - which the
 * app needs anyway - does the decoding: one process sends raw sound, which goes to a Java audio line, and a second
 * one sends raw pictures. The sound card's position is the clock the pictures follow. Seeking starts new processes.
 *
 * The control methods are meant to be called from one thread (Swing's); the listener is called from others.
 */
final class Playback {
    private static final int RATE = 44100;
    private static final int MAX_W = 1920, MAX_H = 1080;
    private static final double MAX_FPS = 30;

    interface Listener {
        void frame();                    // a new picture is ready

        void ended();

        void failed(String why);
    }

    /** What FFmpeg says is inside a file. */
    static final class Info {
        double duration;                 // seconds, 0 = unknown
        boolean audio, video, cover;     // video = moving pictures; cover = a still picture inside an audio file
        int width, height;               // size the pictures are decoded at
        double fps;
    }

    private static final Set<Process> LIVE = ConcurrentHashMap.newKeySet();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> LIVE.forEach(Process::destroyForcibly)));
    }

    // ================================================================== looking into a file
    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d\\d):(\\d\\d(?:\\.\\d+)?)");
    private static final Pattern SIZE = Pattern.compile(", (\\d{2,5})x(\\d{2,5})(?=[ ,\\[]|$)");
    private static final Pattern SAR = Pattern.compile("SAR (\\d+):(\\d+)");
    private static final Pattern FPS = Pattern.compile("([\\d.]+) fps");
    private static final Pattern ROTATION = Pattern.compile("rotation of (-?\\d+(?:\\.\\d+)?) degrees|rotate\\s*:\\s*(-?\\d+)");

    /** Reads duration, streams, picture size and frame rate from FFmpeg's description of {@code file}. */
    static Info probe(String ffmpeg, File file) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(ffmpeg, "-hide_banner", "-nostdin", "-i", file.getAbsolutePath())
                .redirectErrorStream(true).start();
        LIVE.add(p);
        try {
            String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor();
            return parse(text);
        } finally {
            LIVE.remove(p);
        }
    }

    /** Parses the text FFmpeg prints for "ffmpeg -i file" (kept separate so it can be tested without FFmpeg). */
    static Info parse(String text) {
        Info info = new Info();
        Matcher m = DURATION.matcher(text);
        if (m.find()) info.duration = Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60
                + Double.parseDouble(m.group(3));
        int w = 0, h = 0;
        boolean inVideo = false, turned = false;
        for (String line : text.split("\\r?\\n")) {
            if (line.contains("Stream #")) {
                inVideo = false;
                if (line.contains(": Audio:")) info.audio = true;
                if (line.contains(": Video:")) {
                    boolean still = line.contains("(attached pic)");
                    if (still) info.cover = true;
                    Matcher size = SIZE.matcher(line);
                    if (!still && !info.video && size.find()) {
                        info.video = inVideo = true;
                        w = Integer.parseInt(size.group(1));
                        h = Integer.parseInt(size.group(2));
                        Matcher sar = SAR.matcher(line);          // pixels that are not square
                        if (sar.find() && !sar.group(1).equals("0") && !sar.group(2).equals("0")) {
                            w = (int) Math.round(w * Double.parseDouble(sar.group(1)) / Double.parseDouble(sar.group(2)));
                        }
                        Matcher fps = FPS.matcher(line);
                        info.fps = fps.find() ? Double.parseDouble(fps.group(1)) : 25;
                    }
                }
            } else if (inVideo) {                                  // phone videos: stored sideways with a note to turn them
                Matcher r = ROTATION.matcher(line);
                if (r.find()) {
                    double deg = Double.parseDouble(r.group(1) != null ? r.group(1) : r.group(2));
                    turned = Math.abs(Math.round(deg)) % 180 == 90;
                }
            }
        }
        if (info.video) {
            if (turned) {
                int t = w;
                w = h;
                h = t;
            }
            double k = Math.min(1, Math.min((double) MAX_W / Math.max(1, w), (double) MAX_H / Math.max(1, h)));
            info.width = Math.max(2, (int) Math.round(w * k / 2) * 2);
            info.height = Math.max(2, (int) Math.round(h * k / 2) * 2);
            info.fps = info.fps <= 0 || info.fps > 1000 ? 25 : Math.min(MAX_FPS, info.fps);
        }
        return info;
    }

    /** The still picture stored inside an audio file, or null. */
    static BufferedImage cover(String ffmpeg, File file) {
        try {
            Process p = new ProcessBuilder(ffmpeg, "-nostdin", "-v", "error", "-i", file.getAbsolutePath(), "-map", "0:v:0",
                    "-frames:v", "1", "-vf", "scale='min(900,iw)':-2", "-f", "image2pipe", "-c:v", "png", "pipe:1")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            LIVE.add(p);
            try {
                byte[] png = p.getInputStream().readAllBytes();
                p.waitFor();
                return png.length == 0 ? null : ImageIO.read(new ByteArrayInputStream(png));
            } finally {
                LIVE.remove(p);
            }
        } catch (IOException | InterruptedException e) {
            return null;
        }
    }

    // ================================================================== controls
    private final Listener listener;
    private String ffmpeg = "ffmpeg";
    private File file;
    private Info info;
    private Session session;             // null while stopped
    private double resumeAt;             // where play() starts while stopped
    private volatile float gain = 1f;
    private volatile boolean mono;
    private volatile Dsp.Equalizer equalizer;
    private volatile BufferedImage picture;
    private volatile boolean noSound;    // there is no audio device to play on

    Playback(Listener listener) {
        this.listener = listener;
    }

    void open(String ffmpegPath, File media, Info what) {
        close();
        ffmpeg = ffmpegPath;
        file = media;
        info = what;
    }

    void close() {
        stop();
        file = null;
        info = null;
    }

    /** Like close(), and waits for FFmpeg to end, so that the file can be deleted (Windows locks it until then). */
    void release() {
        Session was = session;
        close();
        if (was != null) was.await();
    }

    Info info() {
        return info;
    }

    boolean playing() {
        return session != null && !session.paused && !session.finished;
    }

    /** The file has played to its end (and nothing else was started since). */
    boolean finished() {
        return session != null && session.finished;
    }

    boolean noSound() {
        return noSound;
    }

    void play() {
        if (file == null) return;
        if (session == null || session.finished) {
            double from = session == null ? resumeAt : 0;
            kill();
            session = new Session(from, false);
        } else {
            session.setPaused(false);
        }
    }

    /** Gets ready at the current position without making a sound: paused, with the picture showing. */
    void cue() {
        if (file != null && session == null) session = new Session(resumeAt, true);
    }

    void pause() {
        if (session != null) session.setPaused(true);
    }

    void stop() {
        kill();
        resumeAt = 0;
        picture = null;
    }

    void seek(double seconds) {
        if (file == null) return;
        double end = info.duration > 0 ? Math.max(0, info.duration - 0.25) : Double.MAX_VALUE;
        double to = Math.max(0, Math.min(end, seconds));
        if (session == null) {
            resumeAt = to;
            return;
        }
        boolean paused = session.paused;
        kill();
        session = new Session(to, paused);
    }

    double position() {
        double p = session == null ? resumeAt : session.clock();
        if (info != null && info.duration > 0) p = Math.min(p, info.duration);
        return Math.max(0, p);
    }

    /** 0..1 as shown on the slider. */
    void volume(double v) {
        gain = (float) (v * v);          // closer to how loudness is heard
    }

    BufferedImage picture() {
        return picture;
    }

    /** The equalizer of the Sound output tab. */
    void equalizer(Dsp.Equalizer e) {
        equalizer = e;
    }

    /** Both ears get the same: the two channels mixed together. */
    void mono(boolean on) {
        mono = on;
    }

    /** Ends the current decoder processes, if any. */
    private void kill() {
        if (session != null) session.end();
        session = null;
    }

    // ================================================================== one run of the decoders
    private final class Session {
        final double start;
        volatile boolean paused, dead, finished;
        private final List<Process> processes = new ArrayList<>();
        private final boolean wantsPicture;
        private SourceDataLine line;
        private volatile boolean lineStarted, pictureReady, soundDone;
        private boolean pictureDone, gotData;
        private double wallBase;                 // clock used when no sound is playing
        private long wallStart;
        private boolean wallRunning;

        Session(double from, boolean startPaused) {
            start = from;
            paused = startPaused;
            wallBase = from;
            wantsPicture = info.video;
            String path = file.getAbsolutePath(), at = String.format(Locale.ROOT, "%.3f", from);
            try {
                if (info.audio) startSound(path, at);
                else soundDone = true;
                if (info.video) startPicture(path, at);
                else pictureDone = true;
                if (!info.audio && !info.video) fail("There is no sound or video in this file.");
                else if (!info.video && line == null) fail("No speakers or headphones were found.");
            } catch (IOException e) {
                fail("FFmpeg could not be started: " + e.getMessage());
            }
        }

        private Process spawn(List<String> command) throws IOException {
            Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            p.getOutputStream().close();
            processes.add(p);
            LIVE.add(p);
            return p;
        }

        private void thread(String name, Runnable r) {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.start();
        }

        private void startSound(String path, String at) throws IOException {
            try {
                AudioFormat format = new AudioFormat(RATE, 16, 2, true, false);
                line = AudioSystem.getSourceDataLine(format);
                line.open(format, RATE * 4 / 5);                    // about 200 ms
                noSound = false;
            } catch (Exception e) {                                 // no speakers: play silently
                line = null;
                noSound = true;
                soundDone = true;
                return;
            }
            Process p = spawn(List.of(ffmpeg, "-nostdin", "-v", "error", "-ss", at, "-i", path, "-map", "0:a:0", "-vn", "-sn",
                    "-ac", "2", "-ar", String.valueOf(RATE), "-f", "s16le", "pipe:1"));
            if (!wantsPicture) startLine();
            thread("aether-sound", () -> pumpSound(p.getInputStream(), line));
        }

        private synchronized void startLine() {
            if (line == null || soundDone || dead) return;
            if (!paused && (!wantsPicture || pictureReady)) {
                line.start();
                lineStarted = true;
            }
        }

        private final float[] samples = new float[2048];     // one block, as the equalizer wants it

        private void equalize(byte[] b, int length) {
            Dsp.Equalizer e = equalizer;
            if (e == null || e.flat()) return;
            int count = Math.min(length / 2, samples.length);
            for (int i = 0; i < count; i++) samples[i] = (short) ((b[2 * i] & 0xff) | (b[2 * i + 1] << 8)) / 32768f;
            e.process(samples, count / 2);
            for (int i = 0; i < count; i++) {
                int v = Math.round(samples[i] * 32767);
                b[2 * i] = (byte) v;
                b[2 * i + 1] = (byte) (v >> 8);
            }
        }

        private void toMono(byte[] b, int length) {
            for (int i = 0; i + 3 < length; i += 4) {
                int left = (short) ((b[i] & 0xff) | (b[i + 1] << 8)), right = (short) ((b[i + 2] & 0xff) | (b[i + 3] << 8));
                int both = (left + right) >> 1;
                b[i] = b[i + 2] = (byte) both;
                b[i + 1] = b[i + 3] = (byte) (both >> 8);
            }
        }

        private void pumpSound(InputStream in, SourceDataLine out) {
            byte[] buf = new byte[4096];
            int fill = 0;
            long frames = 0;
            long began = System.nanoTime();
            try {
                int n;
                while (!dead && (n = in.read(buf, fill, buf.length - fill)) >= 0) {
                    fill += n;
                    int whole = fill & ~3;
                    if (mono) toMono(buf, whole);
                    equalize(buf, whole);
                    float g = gain;
                    if (g < 0.999f) {
                        for (int i = 0; i < whole; i += 2) {
                            int s = (short) ((buf[i] & 0xff) | (buf[i + 1] << 8));
                            s = Math.round(s * g);
                            buf[i] = (byte) s;
                            buf[i + 1] = (byte) (s >> 8);
                        }
                    }
                    int off = 0;
                    while (off < whole && !dead) {
                        off += out.write(buf, off, whole - off);    // returns early while the line is stopped
                        if (off < whole) {
                            if (!lineStarted && !paused && System.nanoTime() - began > 2_000_000_000L) pictureArrived();
                            Thread.sleep(8);
                        }
                    }
                    if (whole > 0) {
                        frames += whole / 4;
                        synchronized (this) {
                            gotData = true;
                        }
                        System.arraycopy(buf, whole, buf, 0, fill - whole);
                        fill -= whole;
                    }
                }
                long last = -1, still = 0;                          // let what is buffered play out
                while (!dead && out.getLongFramePosition() < frames) {
                    if (!paused && !lineStarted) pictureArrived();
                    long now = out.getLongFramePosition();
                    still = now == last && !paused ? still + 1 : 0;
                    if (still > 40) break;                          // some drivers stop a few samples short
                    last = now;
                    Thread.sleep(15);
                }
            } catch (IOException | InterruptedException ignored) {
            }
            synchronized (this) {
                if (dead) return;
                wallBase = start + frames / (double) RATE;
                wallStart = System.nanoTime();
                wallRunning = !paused;
                soundDone = true;
                out.close();
            }
            finishIfDone();
        }

        private synchronized void pictureArrived() {
            if (pictureReady) {
                startLine();
                return;
            }
            pictureReady = true;
            if (line == null) runWall();
            startLine();
        }

        private void startPicture(String path, String at) throws IOException {
            int w = info.width, h = info.height;
            double fps = info.fps;
            Process p = spawn(List.of(ffmpeg, "-nostdin", "-v", "error", "-ss", at, "-i", path, "-map", "0:V:0", "-an", "-sn",
                    "-vf", String.format(Locale.ROOT, "fps=%.3f,scale=%d:%d", fps, w, h),
                    "-pix_fmt", "bgr24", "-f", "rawvideo", "pipe:1"));
            thread("aether-picture", () -> pumpPicture(p.getInputStream(), w, h, fps));
        }

        /**
         * Reads one whole picture, in small pieces: asking a Windows pipe for megabytes at once is about twenty times
         * slower, far too slow for video.
         */
        private boolean readFrame(InputStream in, byte[] frame) throws IOException {
            for (int off = 0; off < frame.length; ) {
                int n = in.read(frame, off, Math.min(65536, frame.length - off));
                if (n < 0) return false;
                off += n;
            }
            return true;
        }

        private void pumpPicture(InputStream in, int w, int h, double fps) {
            byte[] raw = new byte[w * h * 3];
            BufferedImage[] buffers = {new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR),
                    new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR)};
            int side = 0, skipped = 0;
            try {
                for (long i = 0; !dead && readFrame(in, raw); i++) {
                    double due = start + i / fps;
                    if (i > 0) {
                        while (!dead && clock() < due - 0.004) Thread.sleep(4);
                        if (clock() > due + 0.1 && skipped < 5) {   // running late: drop, but never freeze
                            skipped++;
                            continue;
                        }
                    }
                    if (dead) return;
                    skipped = 0;
                    BufferedImage next = buffers[side ^= 1];
                    System.arraycopy(raw, 0, ((DataBufferByte) next.getRaster().getDataBuffer()).getData(), 0, raw.length);
                    picture = next;
                    if (i == 0) {
                        synchronized (this) {
                            gotData = true;
                        }
                        pictureArrived();
                    }
                    listener.frame();
                }
            } catch (IOException | InterruptedException ignored) {
            }
            synchronized (this) {
                if (dead) return;
                pictureDone = true;
                if (!pictureReady) pictureArrived();
            }
            finishIfDone();
        }

        private synchronized void runWall() {
            if (!paused) {
                wallStart = System.nanoTime();
                wallRunning = true;
            }
        }

        synchronized double clock() {
            if (line != null && !soundDone) return start + line.getMicrosecondPosition() / 1e6;
            return wallBase + (wallRunning ? (System.nanoTime() - wallStart) / 1e9 : 0);
        }

        synchronized void setPaused(boolean p) {
            if (p == paused || dead) return;
            if (line == null || soundDone) {
                if (p) {
                    wallBase = clock();
                    wallRunning = false;
                } else if (pictureReady || !wantsPicture) {
                    wallStart = System.nanoTime();
                    wallRunning = true;
                }
                paused = p;
            } else {
                paused = p;
                if (p) {
                    line.stop();
                    lineStarted = false;
                } else {
                    startLine();
                }
            }
        }

        private void finishIfDone() {
            boolean anything;
            synchronized (this) {
                if (dead || finished || !soundDone || !pictureDone) return;
                finished = true;
                wallBase = clock();
                wallRunning = false;
                anything = gotData;
            }
            if (anything) listener.ended();
            else listener.failed("This file could not be played. It may be damaged or of an unknown type.");
        }

        private void fail(String why) {
            finished = true;
            listener.failed(why);
        }

        /** Waits (briefly) until the decoder processes of an ended session are really gone. */
        void await() {
            for (Process p : processes) {
                try {
                    p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        void end() {
            double where = clock();
            synchronized (this) {
                dead = true;
                wallBase = where;
                wallRunning = false;
                if (line != null && !soundDone) {
                    line.stop();
                    line.flush();
                    line.close();
                }
                soundDone = true;
            }
            for (Process p : processes) {
                p.destroyForcibly();
                LIVE.remove(p);
            }
        }
    }
}
