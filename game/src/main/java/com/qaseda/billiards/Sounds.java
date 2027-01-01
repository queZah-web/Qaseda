package com.qaseda.billiards;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/** Short effects, synthesised on first use so the game ships no recordings. */
final class Sounds {
    static final int BALL = 0, RAIL = 1, POCKET = 2, CUE = 3, TAP = 4;
    private static final int RATE = 44100;
    private final SoundPool pool = new SoundPool.Builder().setMaxStreams(10).setAudioAttributes(
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
    private final int[] ids = new int[5];
    boolean on = true;

    Sounds(Context context) {
        for (int i = 0; i < ids.length; i++) {
            File f = new File(context.getCacheDir(), "sound" + i + ".wav");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(wav(make(i)));
            } catch (IOException e) {
                continue; // No room for the file: that effect just stays silent.
            }
            ids[i] = pool.load(f.getPath(), 1);
        }
    }

    static float[] make(int kind) {
        double[] seconds = {0.06, 0.13, 0.42, 0.09, 0.03};
        float[] out = new float[(int) (RATE * seconds[kind])];
        Random random = new Random(kind);
        double low = 0;
        for (int i = 0; i < out.length; i++) {
            double t = (double) i / RATE, noise = random.nextDouble() * 2 - 1, v;
            low += 0.08 * (noise - low);
            switch (kind) {
                case BALL:
                    v = 0.5 * wave(2450, t, 110) + 0.35 * wave(4130, t, 150) + 0.25 * wave(6900, t, 260) + 0.15 * noise * Math.exp(-t * 900);
                    break;
                case RAIL:
                    v = 0.75 * wave(115, t, 34) + 0.3 * wave(210, t, 50) + 0.9 * low * Math.exp(-t * 60);
                    break;
                case POCKET:
                    v = 0.6 * wave(92, t, 16) + 1.3 * low * Math.exp(-t * 14)
                            + (t > 0.11 ? 0.28 * wave(1500, t - 0.11, 70) : 0) + (t > 0.2 ? 0.16 * wave(1350, t - 0.2, 70) : 0);
                    break;
                case CUE:
                    v = 0.55 * wave(820, t, 80) + 0.35 * wave(1640, t, 130) + 0.3 * wave(240, t, 50) + 0.2 * noise * Math.exp(-t * 500);
                    break;
                default:
                    v = 0.4 * wave(1200, t, 160);
            }
            // Fade in over a few samples, so nothing starts with a crack.
            out[i] = (float) Math.max(-1, Math.min(1, v * Math.min(1, i / 20.0)));
        }
        return out;
    }

    private static double wave(double hz, double t, double decay) {
        return Math.sin(2 * Math.PI * hz * t) * Math.exp(-decay * t);
    }

    static byte[] wav(float[] s) {
        ByteBuffer b = ByteBuffer.allocate(44 + 2 * s.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + 2 * s.length).put("WAVEfmt ".getBytes()).putInt(16);
        b.putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(2 * RATE).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes()).putInt(2 * s.length);
        for (float v : s) b.putShort((short) (v * 32000));
        return b.array();
    }

    void play(int kind, double volume) {
        float v = (float) Math.max(0, Math.min(1, volume));
        if (on && ids[kind] != 0 && v > 0.01f) pool.play(ids[kind], v, v, 1, 0, 0.96f + 0.08f * (float) Math.random());
    }

    void release() {
        pool.release();
    }
}
