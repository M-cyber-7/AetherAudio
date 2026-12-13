package aether;

import java.util.Arrays;
import java.util.Random;

/**
 * The sound processing behind the Microphone, Voice changer and Sound output tabs: filters, noise cancellation,
 * voice effects and the equalizer. Plain arithmetic on blocks of samples between -1 and 1 - no devices here, so all
 * of it can be tested with made-up signals.
 *
 * The settings are volatile fields: the window changes them while the audio thread is working.
 */
final class Dsp {
    private Dsp() {}

    static float db(float decibels) {
        return (float) Math.pow(10, decibels / 20.0);
    }

    static float toDb(float level) {
        return level <= 1e-6f ? -120f : (float) (20 * Math.log10(level));
    }

    /** Leaves normal levels alone and rounds off what would clip. */
    static float softClip(float x) {
        float a = Math.abs(x);
        if (a <= 0.85f) return x;
        return Math.signum(x) * (0.85f + 0.15f * (float) Math.tanh((a - 0.85f) / 0.15f));
    }

    /** Fast Fourier transform, in place; the length must be a power of two. The inverse is scaled by 1/n. */
    static void fft(float[] re, float[] im, boolean inverse) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j |= bit;
            if (i < j) {
                float t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = 2 * Math.PI / len * (inverse ? 1 : -1);
            double stepRe = Math.cos(angle), stepIm = Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                double wr = 1, wi = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = a + len / 2;
                    float xr = (float) (re[b] * wr - im[b] * wi), xi = (float) (re[b] * wi + im[b] * wr);
                    re[b] = re[a] - xr;
                    im[b] = im[a] - xi;
                    re[a] += xr;
                    im[a] += xi;
                    double next = wr * stepRe - wi * stepIm;
                    wi = wr * stepIm + wi * stepRe;
                    wr = next;
                }
            }
        }
        if (inverse) {
            for (int i = 0; i < n; i++) {
                re[i] /= n;
                im[i] /= n;
            }
        }
    }

    // ================================================================== filters
    /** A second-order filter (the well-known "Audio EQ Cookbook" shapes). */
    static final class Biquad {
        private float b0 = 1, b1, b2, a1, a2, z1, z2;

        private Biquad set(double nb0, double nb1, double nb2, double a0, double na1, double na2) {
            b0 = (float) (nb0 / a0);
            b1 = (float) (nb1 / a0);
            b2 = (float) (nb2 / a0);
            a1 = (float) (na1 / a0);
            a2 = (float) (na2 / a0);
            return this;
        }

        Biquad highPass(double rate, double hz, double q) {
            double w = 2 * Math.PI * hz / rate, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            return set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al);
        }

        Biquad lowPass(double rate, double hz, double q) {
            double w = 2 * Math.PI * hz / rate, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            return set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al);
        }

        Biquad peak(double rate, double hz, double q, double gainDb) {
            double w = 2 * Math.PI * hz / rate, c = Math.cos(w), al = Math.sin(w) / (2 * q), a = Math.pow(10, gainDb / 40);
            return set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a);
        }

        float next(float x) {
            float y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    }

    // ================================================================== equalizer
    static final int[] BANDS = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};

    /** Ten bands, loudness, left / right balance and mono, for two-channel sound. */
    static final class Equalizer {
        private final int rate;
        private final float[] gains = new float[BANDS.length];       // dB
        private volatile boolean dirty = true;
        volatile float preamp;                                       // dB
        volatile float balance;                                      // -1 left ... 1 right
        volatile boolean mono;
        private Biquad[][] filters;

        Equalizer(int rate) {
            this.rate = rate;
        }

        void band(int i, float dB) {
            gains[i] = dB;
            dirty = true;
        }

        private void build() {
            dirty = false;
            Biquad[][] next = new Biquad[2][BANDS.length];
            for (int c = 0; c < 2; c++) {
                for (int i = 0; i < BANDS.length; i++) {
                    if (Math.abs(gains[i]) < 0.05f || BANDS[i] >= rate / 2) continue;
                    next[c][i] = new Biquad().peak(rate, BANDS[i], 1.2, gains[i]);
                    if (filters != null && filters[c][i] != null) {      // keep what the old one remembers: no click
                        next[c][i].z1 = filters[c][i].z1;
                        next[c][i].z2 = filters[c][i].z2;
                    }
                }
            }
            filters = next;
        }

        /** Nothing is changed, so the sound can be left exactly as it is. */
        boolean flat() {
            for (float g : gains) if (Math.abs(g) >= 0.05f) return false;
            return Math.abs(preamp) < 0.05f && Math.abs(balance) < 0.005f && !mono;
        }

        /** {@code s} holds left, right, left, right...; {@code frames} pairs of it are changed in place. */
        void process(float[] s, int frames) {
            if (flat()) return;
            if (dirty) build();
            float pre = db(preamp), bal = balance;
            float left = pre * Math.min(1, 1 - bal), right = pre * Math.min(1, 1 + bal);
            boolean one = mono;
            for (int f = 0; f < frames; f++) {
                float l = s[2 * f], r = s[2 * f + 1];
                if (one) l = r = (l + r) / 2;
                for (int i = 0; i < BANDS.length; i++) {
                    if (filters[0][i] != null) l = filters[0][i].next(l);
                    if (filters[1][i] != null) r = filters[1][i].next(r);
                }
                s[2 * f] = softClip(l * left);
                s[2 * f + 1] = softClip(r * right);
            }
        }
    }

    // ================================================================== voice effects
    /** id, name, pitch (times), formant (times). Pitch is how high the voice is, formant how big the speaker sounds. */
    static final Object[][] EFFECTS = {
            {"normal", "My voice", 1.0f, 1.0f},
            {"child", "Child", 1.55f, 1.22f},
            {"higher", "Higher", 1.32f, 1.10f},
            {"deep", "Deep", 0.76f, 0.88f},
            {"monster", "Monster", 0.60f, 0.78f},
            {"chipmunk", "Chipmunk", 1.90f, 1.45f},
            {"robot", "Robot", 1.0f, 1.0f},
            {"alien", "Alien", 1.22f, 1.0f},
            {"whisper", "Whisper", 1.0f, 1.0f},
            {"radio", "Radio", 1.0f, 1.0f},
            {"echo", "Echo", 1.0f, 1.0f},
            {"cave", "Cave", 1.0f, 1.0f}};

    /**
     * Everything done to the microphone, for one channel: loudness, low cut, noise cancellation, the voice effect,
     * noise gate, automatic level.
     */
    static final class Voice {
        private static final int N = 2048, HOP = N / 4, HALF = N / 2;

        volatile float gain;                 // dB
        volatile float gate = -90;           // dB; quieter than this is silence (-90 = off)
        volatile float noise;                // noise cancellation, 0 (off) to 1
        volatile boolean lowCut = true;
        volatile boolean autoLevel;
        volatile String effect = "normal";
        volatile float semitones;            // fine tuning on top of the effect
        volatile int learn;                  // frames of room noise still to listen to

        volatile float inputPeak, outputPeak;
        volatile boolean gateOpen = true;

        private final int rate;
        private final Biquad cut1 = new Biquad(), cut2 = new Biquad(), radioHigh = new Biquad(), radioLow = new Biquad();
        private final Random random = new Random(3);

        // the short-time Fourier transform: sound goes in and comes out one sample at a time
        private final float[] window = new float[N], in = new float[N], out = new float[N], sum = new float[2 * N];
        private final float[] re = new float[N], im = new float[N];
        private int rover = N - HOP;
        private boolean spectralWas;

        // noise cancellation
        private final float[] smooth = new float[HALF + 1], minNow = new float[HALF + 1], minBefore = new float[HALF + 1],
                clean = new float[HALF + 1], learned = new float[HALF + 1];
        private int frames, learnedFrames;
        private boolean hasProfile;

        // pitch shifting
        private final float[] lastPhase = new float[HALF + 1], sumPhase = new float[HALF + 1], mag = new float[HALF + 1],
                bin = new float[HALF + 1], envelope = new float[HALF + 1], outMag = new float[HALF + 1], outBin = new float[HALF + 1];

        // after the transform
        private final float[] delay;
        private final float[][] comb;
        private final int[] combAt = new int[4];
        private int delayAt;
        private double phase;
        private float level, gateGain = 1, agc = 1;

        Voice(int rate) {
            this.rate = rate;
            for (int i = 0; i < N; i++) window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N));
            cut1.highPass(rate, 85, 0.71);
            cut2.highPass(rate, 85, 0.71);
            radioHigh.highPass(rate, 450, 0.8);
            radioLow.lowPass(rate, 3000, 0.8);
            delay = new float[rate / 2];
            comb = new float[][]{new float[rate * 30 / 1000], new float[rate * 37 / 1000], new float[rate * 41 / 1000],
                    new float[rate * 44 / 1000]};
        }

        /** Listens to the next {@code seconds} and takes that as the noise to remove (stay quiet meanwhile). */
        void learnNoise(float seconds) {
            Arrays.fill(learned, 0);
            learnedFrames = 0;
            hasProfile = false;
            learn = Math.max(1, Math.round(seconds * rate / HOP));
        }

        void forgetNoise() {
            hasProfile = false;
            learn = 0;
        }

        boolean hasNoiseProfile() {
            return hasProfile;
        }

        /** Works on {@code n} samples in place. */
        void process(float[] s, int n) {
            String fx = effect;
            float pre = db(gain), peakIn = 0, peakOut = 0;
            float pitch = 1, formant = 1;
            for (Object[] e : EFFECTS) {
                if (e[0].equals(fx)) {
                    pitch = (Float) e[2];
                    formant = (Float) e[3];
                }
            }
            pitch *= (float) Math.pow(2, semitones / 12.0);
            boolean spectral = noise > 0.001f || learn > 0 || Math.abs(pitch - 1) > 0.005f || Math.abs(formant - 1) > 0.005f
                    || fx.equals("robot") || fx.equals("whisper");
            if (spectral != spectralWas) {                       // starting or stopping the transform: forget old sound
                Arrays.fill(in, 0);
                Arrays.fill(out, 0);
                Arrays.fill(sum, 0);
                rover = N - HOP;
                spectralWas = spectral;
            }
            float gateAt = gate <= -89 ? 0 : db(gate);
            float attack = 1 - (float) Math.exp(-1.0 / (0.004 * rate)), release = 1 - (float) Math.exp(-1.0 / (0.12 * rate));
            for (int i = 0; i < n; i++) {
                float x = s[i] * pre;
                peakIn = Math.max(peakIn, Math.abs(x));
                if (lowCut) x = cut2.next(cut1.next(x));
                if (spectral) {
                    in[rover] = x;
                    x = out[rover - (N - HOP)];
                    if (++rover >= N) {
                        rover = N - HOP;
                        frame(fx, pitch, formant);
                    }
                }
                // ---- the gate listens to the cleaned voice, before any echo is added to it
                float a = Math.abs(x);
                level += (a - level) * (a > level ? attack : release * 0.25f);
                boolean open = gateAt == 0 || level > gateAt;
                gateGain += ((open ? 1 : 0) - gateGain) * (open ? attack : release);
                x *= gateGain;
                gateOpen = open;
                x = after(fx, x);
                if (autoLevel) {                                 // towards a steady, comfortable loudness
                    if (level > 0.01f) {
                        float want = Math.max(0.4f, Math.min(6f, 0.12f / level));
                        agc += (want - agc) * (want < agc ? 0.0006f : 0.00006f);
                    }
                    x *= agc;
                }
                x = softClip(x);
                peakOut = Math.max(peakOut, Math.abs(x));
                s[i] = x;
            }
            inputPeak = peakIn;
            outputPeak = peakOut;
        }

        /** Effects that work on the sound itself rather than on its spectrum. */
        private float after(String fx, float x) {
            switch (fx) {
                case "alien": {
                    phase += 2 * Math.PI * 140 / rate;
                    return x * 0.45f + x * (float) Math.sin(phase) * 0.75f;
                }
                case "monster":
                    return (float) Math.tanh(x * 2.2f) * 0.6f;
                case "radio":
                    return (float) Math.tanh(radioLow.next(radioHigh.next(x)) * 3.5f) * 0.55f;
                case "echo": {
                    int back = (delayAt - rate * 28 / 100 + delay.length) % delay.length;
                    float old = delay[back];
                    delay[delayAt] = x + old * 0.42f;
                    delayAt = (delayAt + 1) % delay.length;
                    return x + old * 0.55f;
                }
                case "cave": {
                    float wet = 0;
                    for (int c = 0; c < comb.length; c++) {
                        float old = comb[c][combAt[c]];
                        comb[c][combAt[c]] = x + old * 0.80f;
                        combAt[c] = (combAt[c] + 1) % comb[c].length;
                        wet += old;
                    }
                    return x * 0.8f + wet * 0.16f;
                }
                default:
                    return x;
            }
        }

        /** One frame of the transform: clean it, change the voice, add it back to the stream. */
        private void frame(String fx, float pitch, float formant) {
            for (int i = 0; i < N; i++) {
                re[i] = in[i] * window[i];
                im[i] = 0;
            }
            fft(re, im, false);
            if (noise > 0.001f || learn > 0) cancelNoise();
            if (fx.equals("robot")) {                            // no phase of its own: the voice turns into a drone
                for (int k = 0; k <= HALF; k++) {
                    float m = (float) Math.hypot(re[k], im[k]);
                    re[k] = (k & 1) == 0 ? m : -m;               // the pulse in the middle of the frame
                    im[k] = 0;
                }
            } else if (fx.equals("whisper")) {                   // random phase: breath instead of voice
                for (int k = 1; k < HALF; k++) {
                    float m = (float) Math.hypot(re[k], im[k]);
                    double p = random.nextDouble() * 2 * Math.PI;
                    re[k] = (float) (m * Math.cos(p));
                    im[k] = (float) (m * Math.sin(p));
                }
            } else if (Math.abs(pitch - 1) > 0.005f || Math.abs(formant - 1) > 0.005f) {
                shift(pitch, formant);
            }
            for (int k = 1; k < HALF; k++) {                     // the other half mirrors the first: a real signal
                re[N - k] = re[k];
                im[N - k] = -im[k];
            }
            fft(re, im, true);
            for (int i = 0; i < N; i++) sum[i] += re[i] * window[i] * (2f / 3f);
            System.arraycopy(sum, 0, out, 0, HOP);
            System.arraycopy(sum, HOP, sum, 0, 2 * N - HOP);
            Arrays.fill(sum, 2 * N - HOP, 2 * N, 0);
            System.arraycopy(in, HOP, in, 0, N - HOP);
        }

        /**
         * Spectral noise cancellation: the steady part of each frequency (the quietest it has been lately, or what was
         * heard while learning) is taken to be noise, and each frequency is turned down by how little it rises above it.
         */
        private void cancelNoise() {
            boolean listening = learn > 0;
            float floor = db(-(8 + 26 * noise));
            for (int k = 0; k <= HALF; k++) {
                float power = re[k] * re[k] + im[k] * im[k] + 1e-12f;
                smooth[k] = frames == 0 ? power : 0.8f * smooth[k] + 0.2f * power;
                if (frames == 0) minNow[k] = minBefore[k] = smooth[k];
                minNow[k] = Math.min(minNow[k], smooth[k]);
                if (listening) learned[k] += power;
                float expected = hasProfile ? learned[k] * 1.5f : Math.min(minNow[k], minBefore[k]) * 2.2f;
                expected *= 0.7f + 1.3f * noise;                 // turned up, more of what is faint counts as noise
                float ratio = power / (expected + 1e-12f);
                // weigh mostly what was kept last frame: this is what keeps the noise from "twinkling"
                float prior = 0.96f * clean[k] / (expected + 1e-12f) + 0.04f * Math.max(ratio - 1, 0);
                float g = Math.max(floor, prior / (1 + prior));
                clean[k] = g * g * power;
                if (noise > 0.001f && !listening) {
                    re[k] *= g;
                    im[k] *= g;
                }
            }
            frames++;
            if (frames % 140 == 0) {                             // forget minimums older than about three seconds
                System.arraycopy(minNow, 0, minBefore, 0, minNow.length);
                System.arraycopy(smooth, 0, minNow, 0, smooth.length);
            }
            if (listening) {
                learnedFrames++;
                if (--learn == 0) {
                    for (int k = 0; k <= HALF; k++) learned[k] /= learnedFrames;
                    hasProfile = true;
                }
            }
        }

        /**
         * Phase vocoder. The spectrum is split into its smooth shape (the throat and mouth: formants) and the fine
         * detail (the vocal cords: pitch), so that the two can be moved by different amounts.
         */
        private void shift(float pitch, float formant) {
            final int overlap = N / HOP;
            for (int k = 0; k <= HALF; k++) {
                mag[k] = (float) Math.hypot(re[k], im[k]);
                float p = (float) Math.atan2(im[k], re[k]);
                double d = p - lastPhase[k] - k * 2 * Math.PI / overlap;
                lastPhase[k] = p;
                d -= 2 * Math.PI * Math.round(d / (2 * Math.PI));
                bin[k] = (float) (k + d * overlap / (2 * Math.PI));      // the frequency really in this bin
            }
            final int around = 7;                                        // about 160 Hz each way
            double running = 0;
            for (int k = 0; k <= around; k++) running += mag[k];
            for (int k = 0; k <= HALF; k++) {
                int lo = Math.max(0, k - around), hi = Math.min(HALF, k + around);
                envelope[k] = (float) (running / (hi - lo + 1)) + 1e-9f;
                if (k + around + 1 <= HALF) running += mag[k + around + 1];
                if (k - around >= 0) running -= mag[k - around];
            }
            Arrays.fill(outMag, 0);
            Arrays.fill(outBin, 0);
            for (int k = 0; k <= HALF; k++) {
                int to = Math.round(k * pitch);
                if (to > HALF) break;
                float detail = mag[k] / envelope[k];
                if (detail >= outMag[to]) {
                    outMag[to] = detail;
                    outBin[to] = bin[k] * pitch;
                }
            }
            for (int k = 0; k <= HALF; k++) {
                float at = k / formant;
                int a = (int) at;
                float shape = a >= HALF ? 0 : envelope[a] + (envelope[a + 1] - envelope[a]) * (at - a);
                float m = outMag[k] * shape;
                sumPhase[k] += (float) (2 * Math.PI * outBin[k] / overlap);
                sumPhase[k] -= (float) (2 * Math.PI * Math.round(sumPhase[k] / (2 * Math.PI)));
                re[k] = (float) (m * Math.cos(sumPhase[k]));
                im[k] = (float) (m * Math.sin(sumPhase[k]));
            }
        }
    }
}
