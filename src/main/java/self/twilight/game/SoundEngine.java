package self.twilight.game;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Small software audio mixer. All sounds (footsteps, block sounds, UI clicks,
 * wind loop and a quiet pad loop) are synthesized in code, then mixed in real
 * time and sent to the default output line. Volume sliders apply immediately.
 */
public class SoundEngine {
    public enum Category { MUSIC, BLOCKS, EFFECTS, AMBIENT, UI }

    private static final float SAMPLE_RATE = 44100f;
    private static final int BLOCK_SAMPLES = 1024;

    private final GameSettings settings;
    private SourceDataLine line;
    private volatile boolean running;
    private volatile boolean enabled;
    private Thread thread;

    private final List<Voice> voices = new ArrayList<>();
    private final Object lock = new Object();
    private final Random random = new Random();

    private float[] ambientLoop;
    private float[] musicLoop;
    private long ambientPos;
    private long musicPos;

    private float[] sBreak;
    private float[] sPlace;
    private float[] sLand;
    private float[] sClick;
    private float[][] sSteps;

    private static class Voice {
        final float[] buf;
        final Category category;
        final float gain;
        int pos;

        Voice(float[] buf, Category category, float gain) {
            this.buf = buf;
            this.category = category;
            this.gain = gain;
        }
    }

    public SoundEngine(GameSettings settings) {
        this.settings = settings;
        try {
            synthAll();
            openLine();
            running = true;
            enabled = true;
            thread = new Thread(this::mixLoop, "sound-mixer");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            enabled = false;
            running = false;
            System.err.println("Sound disabled: " + t);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    private void openLine() throws Exception {
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        if (!AudioSystem.isLineSupported(info)) {
            throw new IllegalStateException("no audio output line");
        }
        line = (SourceDataLine) AudioSystem.getLine(info);
        line.open(format, 8192);
        line.start();
    }

    public void close() {
        running = false;
        SourceDataLine l = line;
        if (l != null) {
            try {
                l.stop();
                l.flush();
                l.close();
            } catch (Throwable ignored) {
                // Already closed.
            }
        }
    }

    public void playBreak() {
        play(sBreak, Category.BLOCKS, 0.8f);
    }

    public void playPlace() {
        play(sPlace, Category.BLOCKS, 0.7f);
    }

    public void playStep() {
        if (sSteps == null) return;
        play(sSteps[random.nextInt(sSteps.length)], Category.EFFECTS, 0.5f);
    }

    public void playLand() {
        play(sLand, Category.EFFECTS, 0.75f);
    }

    public void playClick() {
        play(sClick, Category.UI, 0.4f);
    }

    private void play(float[] buf, Category category, float gain) {
        if (!enabled || !running || buf == null) return;
        synchronized (lock) {
            if (voices.size() >= 16) return;
            voices.add(new Voice(buf, category, gain));
        }
    }

    private void mixLoop() {
        byte[] out = new byte[BLOCK_SAMPLES * 2];
        while (running) {
            float master = settings.volMaster / 100f;
            float vMusic = settings.volMusic / 100f;
            float vBlocks = settings.volBlocks / 100f;
            float vEffects = settings.volEffects / 100f;
            float vAmbient = settings.volAmbient / 100f;
            float vUi = settings.volUi / 100f;
            synchronized (lock) {
                for (int i = 0; i < BLOCK_SAMPLES; i++) {
                    float s = 0f;
                    for (int v = 0; v < voices.size(); v++) {
                        Voice vo = voices.get(v);
                        s += vo.buf[vo.pos++] * vo.gain * switch (vo.category) {
                            case MUSIC -> vMusic;
                            case BLOCKS -> vBlocks;
                            case EFFECTS -> vEffects;
                            case AMBIENT -> vAmbient;
                            case UI -> vUi;
                        };
                        if (vo.pos >= vo.buf.length) {
                            voices.remove(v);
                            v--;
                        }
                    }
                    if (ambientLoop != null) {
                        s += ambientLoop[(int) ambientPos] * vAmbient;
                        if (++ambientPos >= ambientLoop.length) ambientPos = 0;
                    }
                    if (musicLoop != null) {
                        s += musicLoop[(int) musicPos] * vMusic;
                        if (++musicPos >= musicLoop.length) musicPos = 0;
                    }
                    s *= master;
                    if (s > 1f) s = 1f;
                    else if (s < -1f) s = -1f;
                    int val = (int) (s * 32767f);
                    out[i * 2] = (byte) (val & 0xFF);
                    out[i * 2 + 1] = (byte) ((val >> 8) & 0xFF);
                }
            }
            try {
                line.write(out, 0, out.length);
            } catch (Throwable t) {
                running = false;
            }
        }
    }

    // ---------------------------------------------------------------- synthesis

    private void synthAll() {
        sBreak = normalize(sum(normalize(noise(0.24f, 0.07f, 0.35f, 11), 0.9f),
                normalize(thump(0.24f, 120f, 55f, 0.06f), 0.7f)), 0.95f);
        sPlace = normalize(sum(normalize(noise(0.12f, 0.03f, 0.25f, 23), 0.5f),
                normalize(thump(0.12f, 170f, 75f, 0.035f), 0.9f)), 0.95f);
        sLand = normalize(sum(normalize(noise(0.16f, 0.045f, 0.18f, 31), 0.6f),
                normalize(thump(0.16f, 100f, 45f, 0.05f), 1f)), 0.95f);
        sSteps = new float[3][];
        for (int i = 0; i < 3; i++) {
            sSteps[i] = normalize(noise(0.09f, 0.028f, 0.2f, 41 + i), 0.8f);
        }
        sClick = normalize(thump(0.06f, 900f, 620f, 0.015f), 0.7f);
        ambientLoop = makeAmbient();
        musicLoop = makeMusic();
    }

    private static float[] noise(float seconds, float decay, float lowpass, long seed) {
        int n = Math.max(1, (int) (seconds * SAMPLE_RATE));
        float[] out = new float[n];
        Random rnd = new Random(seed);
        float lp = 0f;
        for (int i = 0; i < n; i++) {
            float t = i / SAMPLE_RATE;
            float white = rnd.nextFloat() * 2f - 1f;
            lp += lowpass * (white - lp);
            float env = (float) Math.exp(-t / decay) * Math.min(1f, t / 0.002f);
            out[i] = lp * env;
        }
        return out;
    }

    private static float[] thump(float seconds, float f0, float f1, float decay) {
        int n = Math.max(1, (int) (seconds * SAMPLE_RATE));
        float[] out = new float[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float t = i / SAMPLE_RATE;
            float f = f0 + (f1 - f0) * (t / seconds);
            phase += 2.0 * Math.PI * f / SAMPLE_RATE;
            float env = (float) Math.exp(-t / decay) * Math.min(1f, t / 0.002f);
            out[i] = (float) Math.sin(phase) * env;
        }
        return out;
    }

    private static float[] sum(float[] a, float[] b) {
        float[] out = new float[Math.max(a.length, b.length)];
        for (int i = 0; i < a.length; i++) out[i] += a[i];
        for (int i = 0; i < b.length; i++) out[i] += b[i];
        return out;
    }

    private static float[] normalize(float[] buf, float peak) {
        float max = 0f;
        for (float v : buf) max = Math.max(max, Math.abs(v));
        if (max < 1e-6f) return buf;
        float k = peak / max;
        for (int i = 0; i < buf.length; i++) buf[i] *= k;
        return buf;
    }

    /** Crossfades the extra tail into the start so the buffer loops without a click. */
    private static float[] loopify(float[] raw, int fade) {
        int len = raw.length - fade;
        float[] out = new float[len];
        System.arraycopy(raw, 0, out, 0, len);
        for (int i = 0; i < fade; i++) {
            float t = i / (float) fade;
            out[i] = raw[i] * t + raw[len + i] * (1f - t);
        }
        return out;
    }

    private static float[] makeAmbient() {
        int n = (int) (9f * SAMPLE_RATE);
        float[] raw = new float[n];
        Random rnd = new Random(77);
        float lp1 = 0f, lp2 = 0f;
        for (int i = 0; i < n; i++) {
            float t = i / SAMPLE_RATE;
            float white = rnd.nextFloat() * 2f - 1f;
            lp1 += 0.04f * (white - lp1);
            lp2 += 0.04f * (lp1 - lp2);
            float mod = 0.6f + 0.4f * (float) Math.sin(2 * Math.PI * t / 9.0);
            raw[i] = lp2 * mod;
        }
        return normalize(loopify(raw, (int) SAMPLE_RATE), 0.5f);
    }

    private static float[] makeMusic() {
        double[][] chords = {
                {220.00, 261.63, 329.63}, // A minor
                {174.61, 220.00, 261.63}, // F major
                {261.63, 329.63, 392.00}, // C major
                {196.00, 246.94, 293.66}, // G major
        };
        float dur = 5f;
        int per = (int) (dur * SAMPLE_RATE);
        float[] out = new float[per * chords.length];
        for (int c = 0; c < chords.length; c++) {
            for (int i = 0; i < per; i++) {
                float t = i / SAMPLE_RATE;
                float env = (float) Math.pow(Math.sin(Math.PI * t / dur), 1.5);
                float s = 0f;
                for (double f : chords[c]) {
                    s += (float) (Math.sin(2 * Math.PI * f * t) + 0.3 * Math.sin(2 * Math.PI * f * 2.0 * t));
                }
                out[c * per + i] = s * env * 0.1f;
            }
        }
        return normalize(out, 0.45f);
    }
}
