package io.gametuner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * M3 Expressive wavy circular progress indicator. Indeterminate: a wavy arc spins and
 * breathes. Determinate: the wavy arc grows to the progress value.
 */
final class RingView extends View {
    private final Ui u;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float progress = 0f, shown = 0f, phase, spin;
    private boolean indeterminate, waving;
    private final ValueAnimator clock;

    RingView(Context c, Ui u) {
        super(c);
        this.u = u;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(u.secondaryContainer);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setStrokeJoin(Paint.Join.ROUND);
        arc.setColor(u.primary);
        clock = ValueAnimator.ofFloat(0f, 1f);
        clock.setDuration(1000);
        clock.setRepeatCount(ValueAnimator.INFINITE);
        clock.setInterpolator(new LinearInterpolator());
        clock.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) {
                phase += 0.12f;
                if (indeterminate) spin = (spin + 4.5f) % 360f;
                shown += (progress - shown) * 0.15f;
                if (!waving && !indeterminate && Math.abs(progress - shown) < 0.002f) {
                    shown = progress;
                    clock.cancel();
                }
                invalidate();
            }
        });
    }

    /** Spinning wavy arc. */
    void spin() {
        indeterminate = true;
        waving = true;
        if (!clock.isStarted()) clock.start();
    }

    /** Wavy arc filling to {@code p} (0..1). */
    void progress(float p) {
        if (indeterminate) { indeterminate = false; spin = 0; shown = 0; }
        progress = Math.max(0f, Math.min(1f, p));
        waving = true;
        if (!clock.isStarted()) clock.start();
    }

    /** Flat (non-wavy) ring that glides to {@code p}, then stops animating. */
    void value(float p) {
        indeterminate = false;
        waving = false;
        progress = Math.max(0f, Math.min(1f, p));
        if (!clock.isStarted()) clock.start();
    }

    /** Settles into a flat full or empty ring and stops animating. */
    void rest(boolean full) {
        indeterminate = false;
        waving = false;
        progress = full ? 1f : 0f;
        shown = progress;
        spin = 0;
        clock.cancel();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        clock.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float sw = u.dp(5);
        track.setStrokeWidth(sw);
        arc.setStrokeWidth(sw);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float amp = waving ? u.dp(2.2f) : 0f;
        float r = Math.min(cx, cy) - sw - u.dp(2.5f);

        float start, sweep;
        if (indeterminate) {
            float breathe = 0.5f + 0.5f * (float) Math.sin(phase * 0.35f);
            sweep = 60 + 200 * breathe;
            start = spin - 90;
        } else {
            start = -90;
            sweep = 360 * shown;
        }
        // track: the rest of the circle, with a small gap either side of the arc
        float gap = sweep > 0 && sweep < 359 ? 14 : 0;
        if (sweep < 359) {
            c.drawArc(cx - r, cy - r, cx + r, cy + r, start + sweep + gap, 360 - sweep - 2 * gap, false, track);
        }
        if (sweep <= 0.5f) return;
        path.reset();
        int steps = Math.max(8, (int) (sweep / 2));
        for (int i = 0; i <= steps; i++) {
            float a = (float) Math.toRadians(start + sweep * i / steps);
            float rr = r + amp * (float) Math.sin(a * 10 + phase);
            float x = cx + rr * (float) Math.cos(a), y = cy + rr * (float) Math.sin(a);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, arc);
    }
}
