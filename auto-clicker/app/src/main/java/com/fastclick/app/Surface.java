package com.fastclick.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import java.util.Random;

/** Smoked-glass plate: continuous corners, faint film grain, and a hairline rim lit from above. */
final class Surface extends Drawable {
    private static Shader grain;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint film = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius, hair;
    private final int top, bottom;
    private final Path shape = new Path(), edge = new Path();

    Surface(int color, float radius, float hair) {
        this(color, radius, hair, 0x1AFFFFFF, 0x05FFFFFF);
    }

    Surface(int color, float radius, float hair, int rimTop, int rimBottom) {
        this.radius = radius;
        this.hair = hair;
        top = rimTop;
        bottom = rimBottom;
        fill.setColor(color);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(hair);
        film.setShader(grain());
    }

    private static Shader grain() {
        if (grain == null) {
            int n = 128;
            int[] px = new int[n * n];
            Random r = new Random(7);
            for (int i = 0; i < px.length; i++) px[i] = r.nextInt(7) << 24 | (r.nextBoolean() ? 0xFFFFFF : 0);
            grain = new BitmapShader(Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888),
                    Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }
        return grain;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        trace(shape, new RectF(b), radius);
        RectF in = new RectF(b);
        in.inset(hair / 2, hair / 2);
        trace(edge, in, radius - hair / 2);
        rim.setShader(new LinearGradient(0, b.top, 0, b.bottom, top, bottom, Shader.TileMode.CLAMP));
    }

    /** Rounded rectangle whose curvature eases in gradually; pills keep true half circles. */
    private static void trace(Path p, RectF b, float r) {
        p.reset();
        float half = Math.min(b.width(), b.height()) / 2, e = r * 1.28f, c = r * 0.354f;
        if (e > half) {
            p.addRoundRect(b, Math.min(r, half), Math.min(r, half), Path.Direction.CW);
            return;
        }
        p.moveTo(b.left + e, b.top);
        p.lineTo(b.right - e, b.top);
        p.cubicTo(b.right - c, b.top, b.right, b.top + c, b.right, b.top + e);
        p.lineTo(b.right, b.bottom - e);
        p.cubicTo(b.right, b.bottom - c, b.right - c, b.bottom, b.right - e, b.bottom);
        p.lineTo(b.left + e, b.bottom);
        p.cubicTo(b.left + c, b.bottom, b.left, b.bottom - c, b.left, b.bottom - e);
        p.lineTo(b.left, b.top + e);
        p.cubicTo(b.left, b.top + c, b.left + c, b.top, b.left + e, b.top);
        p.close();
    }

    @Override
    public void draw(Canvas c) {
        c.drawPath(shape, fill);
        c.drawPath(shape, film);
        c.drawPath(edge, rim);
    }

    @Override
    public void getOutline(Outline o) {
        o.setRoundRect(getBounds(), Math.min(radius, Math.min(getBounds().width(), getBounds().height()) / 2f));
    }

    @Override public void setAlpha(int a) {}

    @Override public void setColorFilter(ColorFilter f) {}

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
