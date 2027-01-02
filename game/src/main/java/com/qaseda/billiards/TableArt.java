package com.qaseda.billiards;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import com.qaseda.engine.Match;

import java.util.Random;

/** Everything that never moves, in the game's 1870 x 841 design units. */
final class TableArt {
    static final float W = 1870, H = 841;
    /** The cloth between the cushions. */
    static final float LEFT = 360, TOP = 203, RIGHT = 1513, SCALE = (RIGHT - LEFT) / (float) Match.WIDTH;
    static final float BOTTOM = TOP + (float) Match.HEIGHT * SCALE;
    static final float[][] POCKETS = {{349, 192, 35}, {936.5f, 182, 31}, {1524, 192, 35},
            {349, BOTTOM + 11, 35}, {936.5f, BOTTOM + 21, 31}, {1524, BOTTOM + 11, 35}};
    private static final float OX = 293, OY = 138, OR = 1580, OB = Math.min(BOTTOM + 65, H - 3);

    private TableArt() {
    }

    /** Draws at full screen resolution, background included. */
    static Bitmap draw(int w, int h, float scale, float dx, float dy) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(w / 2f, h * 0.45f, w * 0.62f, 0xFF232C4C, 0xFF0B0F1F, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        c.translate(dx, dy);
        c.scale(scale, scale);
        ballReturn(c, p);
        frame(c, p);
        cloth(c, p);
        cushions(c, p);
        pockets(c, p);
        return out;
    }

    private static void frame(Canvas c, Paint p) {
        p.setShader(null);
        p.setMaskFilter(new BlurMaskFilter(26, BlurMaskFilter.Blur.NORMAL));
        p.setColor(0xB0000000);
        c.drawRoundRect(OX, OY + 12, OR, OB + 14, 34, 34, p);
        p.setMaskFilter(null);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(0, OY, 0, OB, new int[] {0xFF8C3E29, 0xFF6B2A1C, 0xFF59210F},
                new float[] {0, 0.5f, 1}, Shader.TileMode.CLAMP));
        c.drawRoundRect(OX, OY, OR, OB, 34, 34, p);
        p.setShader(null);
        // Wood grain, along each rail.
        c.save();
        Path clip = new Path();
        clip.addRoundRect(OX, OY, OR, OB, 34, 34, Path.Direction.CW);
        c.clipPath(clip);
        Random random = new Random(3);
        p.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 260; i++) {
            p.setStrokeWidth(0.6f + 1.2f * random.nextFloat());
            p.setColor((random.nextBoolean() ? 0x00FFB27A : 0x00200800) | (10 + random.nextInt(26)) << 24);
            boolean flat = i < 170;
            float at = random.nextFloat() * 56, from = random.nextFloat(), length = 0.1f + 0.35f * random.nextFloat();
            Path line = new Path();
            if (flat) {
                float y = random.nextBoolean() ? OY + at : OB - at, x = OX + from * (OR - OX);
                line.moveTo(x, y);
                line.cubicTo(x + 90, y + 2.5f, x + 180, y - 2.5f, x + length * 1200, y + 1);
            } else {
                float x = random.nextBoolean() ? OX + at : OR - at, y = OY + from * (OB - OY);
                line.moveTo(x, y);
                line.cubicTo(x + 2.5f, y + 60, x - 2.5f, y + 120, x + 1, y + length * 600);
            }
            c.drawPath(line, p);
        }
        c.restore();
        p.setStrokeWidth(2.5f);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(0, OY, 0, OB, 0x80FFC9A0, 0x50100400, Shader.TileMode.CLAMP));
        c.drawRoundRect(OX + 2, OY + 2, OR - 2, OB - 2, 32, 32, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        // Sights.
        p.setColor(0xFFF2E6D0);
        for (int i = 1; i < 8; i++) {
            if (i == 4) continue;
            float x = LEFT + (RIGHT - LEFT) * i / 8;
            diamond(c, p, x, OY + 26);
            diamond(c, p, x, OB - 26);
        }
        for (int i = 1; i < 4; i++) {
            float y = TOP + (BOTTOM - TOP) * i / 4;
            diamond(c, p, OX + 27, y);
            diamond(c, p, OR - 27, y);
        }
    }

    private static void diamond(Canvas c, Paint p, float x, float y) {
        Path d = new Path();
        d.moveTo(x, y - 7);
        d.lineTo(x + 7, y);
        d.lineTo(x, y + 7);
        d.lineTo(x - 7, y);
        d.close();
        c.drawPath(d, p);
    }

    private static void cloth(Canvas c, Paint p) {
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(936, 430, 760, new int[] {0xFF2AA2DF, 0xFF1A82C4, 0xFF0E5C98},
                new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP));
        c.drawRoundRect(LEFT - 16, TOP - 16, RIGHT + 16, BOTTOM + 16, 8, 8, p);
        p.setShader(null);
        // A faint weave keeps the large flat area from looking like plastic.
        Random random = new Random(5);
        for (int i = 0; i < 9000; i++) {
            p.setColor((random.nextBoolean() ? 0x00FFFFFF : 0) | (4 + random.nextInt(9)) << 24);
            float x = LEFT + random.nextFloat() * (RIGHT - LEFT), y = TOP + random.nextFloat() * (BOTTOM - TOP);
            c.drawRect(x, y, x + 1 + 3 * random.nextFloat(), y + 1, p);
        }
        p.setColor(0x30FFFFFF);
        float kitchen = LEFT + (RIGHT - LEFT) / 4;
        c.drawRect(kitchen - 0.8f, TOP, kitchen + 0.8f, BOTTOM, p);
        c.drawCircle(LEFT + (RIGHT - LEFT) * 0.72f, (TOP + BOTTOM) / 2, 4, p);
    }

    private static void cushions(Canvas c, Paint p) {
        float in = 15, mid = (LEFT + RIGHT) / 2;
        float[][] shapes = {
                {LEFT + 22, TOP - in, LEFT + 38, TOP, mid - 38, TOP, mid - 30, TOP - in},
                {mid + 30, TOP - in, mid + 38, TOP, RIGHT - 38, TOP, RIGHT - 22, TOP - in},
                {LEFT + 22, BOTTOM + in, LEFT + 38, BOTTOM, mid - 38, BOTTOM, mid - 30, BOTTOM + in},
                {mid + 30, BOTTOM + in, mid + 38, BOTTOM, RIGHT - 38, BOTTOM, RIGHT - 22, BOTTOM + in},
                {LEFT - in, TOP + 22, LEFT, TOP + 38, LEFT, BOTTOM - 38, LEFT - in, BOTTOM - 22},
                {RIGHT + in, TOP + 22, RIGHT, TOP + 38, RIGHT, BOTTOM - 38, RIGHT + in, BOTTOM - 22}};
        for (int pass = 0; pass < 2; pass++) {
            for (float[] s : shapes) {
                Path path = new Path();
                path.moveTo(s[0], s[1]);
                for (int i = 2; i < 8; i += 2) path.lineTo(s[i], s[i + 1]);
                path.close();
                if (pass == 0) {
                    p.setMaskFilter(new BlurMaskFilter(9, BlurMaskFilter.Blur.NORMAL));
                    p.setColor(0x90002038);
                    c.save();
                    c.translate(2, 7);
                    c.drawPath(path, p);
                    c.restore();
                    p.setMaskFilter(null);
                    continue;
                }
                p.setColor(0xFF000000);
                p.setShader(new LinearGradient(0, TOP - in, 0, BOTTOM + in, 0xFF49B8F0, 0xFF2389C9, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
                p.setShader(null);
                p.setColor(0x66D8F3FF);
                p.setStrokeWidth(1.6f);
                c.drawLine(s[2], s[3], s[4], s[5], p);
            }
        }
    }

    private static void pockets(Canvas c, Paint p) {
        for (float[] k : POCKETS) {
            p.setColor(0xFF000000);
            p.setShader(new LinearGradient(0, k[1] - k[2], 0, k[1] + k[2], 0xFF3A2A22, 0xFF8D8078, Shader.TileMode.CLAMP));
            c.drawCircle(k[0], k[1], k[2] + 3.5f, p);
            p.setColor(0xFF000000);
            p.setShader(new RadialGradient(k[0], k[1] + 6, k[2], new int[] {0xFF000000, 0xFF050505, 0xFF1B1B1D},
                    new float[] {0, 0.75f, 1}, Shader.TileMode.CLAMP));
            c.drawCircle(k[0], k[1], k[2], p);
        }
        p.setShader(null);
    }

    private static void ballReturn(Canvas c, Paint p) {
        Path path = new Path();
        path.moveTo(OR - 20, 262);
        path.lineTo(1644, 262);
        path.quadTo(1666, 262, 1666, 284);
        path.lineTo(1666, 752);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFF7B8296);
        p.setStrokeWidth(44);
        c.drawPath(path, p);
        p.setColor(0xFF141A2E);
        p.setStrokeWidth(36);
        c.drawPath(path, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }
}
