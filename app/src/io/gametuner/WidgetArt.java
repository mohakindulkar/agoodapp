package io.gametuner;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Draws the home-screen widget as bitmaps, so it can use the Pixeloid / Cal Sans fonts and
 * Material You colors (widgets can't load custom fonts themselves).
 */
final class WidgetArt {
    static final int IDLE = 0, WORKING = 1, DONE = 2;

    private WidgetArt() {}

    /** The stylized PLAY pill. w/h in pixels. */
    static Bitmap play(Context c, Ui u, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = h / 2f;
        RectF all = new RectF(0, 0, w, h);

        // body: accent gradient pill
        p.setShader(new LinearGradient(0, 0, w, h, u.primary, Ui.blend(u.primary, u.tertiary, 0.55f), Shader.TileMode.CLAMP));
        cv.drawRoundRect(all, r, r, p);
        p.setShader(null);

        // pixel trail on the right side (matches the intro screen)
        float cell = h / 9f;
        int cols = (int) (w * 0.38f / cell);
        java.util.Random rnd = new java.util.Random(11);
        cv.save();
        Path clip = new Path();
        clip.addRoundRect(all, r, r, Path.Direction.CW);
        cv.clipPath(clip);
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < 9; y++) {
                float chance = (x + 1f) / cols * 0.55f;
                if (rnd.nextFloat() > chance) continue;
                float px = w - (x + 1) * cell, py = y * cell;
                p.setColor(Ui.alpha(u.onPrimary, 0.06f + 0.10f * rnd.nextFloat()));
                cv.drawRect(px + cell * 0.18f, py + cell * 0.18f, px + cell * 0.82f, py + cell * 0.82f, p);
            }
        }
        cv.restore();

        // play disc
        float pad = h * 0.14f, d = h - 2 * pad;
        float cx = pad + d / 2f, cy = h / 2f;
        p.setColor(u.onPrimary);
        cv.drawCircle(cx, cy, d / 2f, p);
        Path tri = new Path();
        float t = d * 0.2f;
        tri.moveTo(cx - t * 0.75f, cy - t);
        tri.lineTo(cx + t * 1.1f, cy);
        tri.lineTo(cx - t * 0.75f, cy + t);
        tri.close();
        p.setColor(u.primary);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(t * 0.35f);
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        cv.drawPath(tri, p);
        p.setStyle(Paint.Style.FILL);

        // text: PLAY (pixel font) + STAGE Z-Tune (Cal Sans)
        float tx = pad + d + h * 0.22f;
        p.setColor(u.onPrimary);
        p.setTypeface(Fonts.pixel(c));
        p.setTextSize(h * 0.40f);
        cv.drawText("PLAY", tx, cy + h * 0.06f, p);
        p.setTypeface(Fonts.cal(c));
        p.setTextSize(h * 0.15f);
        p.setColor(Ui.alpha(u.onPrimary, 0.75f));
        cv.drawText("STAGE Z-Tune  ·  boost & launch", tx, cy + h * 0.30f, p);
        return b;
    }

    /** The round clean button. state: IDLE / WORKING (progress 0..1) / DONE. */
    static Bitmap clean(Context c, Ui u, int size, int state, float progress, String label) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = size / 2f, cy = size / 2f, r = size / 2f;

        p.setColor(state == DONE ? u.tertiaryContainer : u.secondaryContainer);
        cv.drawCircle(cx, cy, r, p);
        int fg = state == DONE ? u.onTertiaryContainer : u.onSecondaryContainer;

        if (state == WORKING) {
            float sw = size * 0.06f, rr = r - sw * 1.6f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(sw);
            p.setColor(Ui.alpha(fg, 0.2f));
            cv.drawCircle(cx, cy, rr, p);
            // wavy progress arc
            p.setColor(u.primary);
            Path wave = new Path();
            float sweep = 360 * Math.max(0.04f, progress);
            int steps = (int) Math.max(8, sweep / 3);
            for (int i = 0; i <= steps; i++) {
                double a = Math.toRadians(-90 + sweep * i / steps);
                float rad = rr + sw * 0.45f * (float) Math.sin(a * 10);
                float x = cx + rad * (float) Math.cos(a), y = cy + rad * (float) Math.sin(a);
                if (i == 0) wave.moveTo(x, y); else wave.lineTo(x, y);
            }
            cv.drawPath(wave, p);
            p.setStyle(Paint.Style.FILL);
        }

        // icon
        float iy = cy - size * 0.08f, s = size * 0.16f;
        p.setColor(fg);
        if (state == DONE) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(size * 0.055f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            Path tick = new Path();
            tick.moveTo(cx - s, iy);
            tick.lineTo(cx - s * 0.3f, iy + s * 0.7f);
            tick.lineTo(cx + s, iy - s * 0.65f);
            cv.drawPath(tick, p);
            p.setStyle(Paint.Style.FILL);
        } else {
            sparkle(cv, p, cx - s * 0.2f, iy, s);
            sparkle(cv, p, cx + s * 0.95f, iy - s * 0.85f, s * 0.42f);
        }

        // label (RAM / result)
        p.setTypeface(Fonts.cal(c));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size * 0.15f);
        p.setColor(fg);
        cv.drawText(label, cx, cy + size * 0.30f, p);
        return b;
    }

    private static void sparkle(Canvas cv, Paint p, float cx, float cy, float rad) {
        Path s = new Path();
        float k = rad * 0.28f;
        s.moveTo(cx, cy - rad);
        s.quadTo(cx + k, cy - k, cx + rad, cy);
        s.quadTo(cx + k, cy + k, cx, cy + rad);
        s.quadTo(cx - k, cy + k, cx - rad, cy);
        s.quadTo(cx - k, cy - k, cx, cy - rad);
        s.close();
        cv.drawPath(s, p);
    }
}
