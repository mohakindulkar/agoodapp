package io.gametuner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * M3 Expressive slider: thick rounded track split by a gap around a tall bar handle that
 * thins out while dragging, stop dots, haptic tick on each step.
 */
final class M3Slider extends View {
    interface Listener { void onChange(int value, boolean fromUser); }
    interface Format { String format(int value); }

    private final Ui ui;
    private final int min, max, step;
    private int value;
    private float pos;          // animated fraction 0..1
    private float handleW;      // animated handle width
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private Listener listener;
    private ValueAnimator posAnim;

    M3Slider(Context c, Ui ui, int min, int max, int step, int value) {
        super(c);
        this.ui = ui;
        this.min = min; this.max = max; this.step = step;
        this.value = clamp(value);
        this.pos = frac(this.value);
        this.handleW = ui.dp(4);
    }

    void setListener(Listener l) { listener = l; }

    private int clamp(int v) {
        v = Math.max(min, Math.min(max, v));
        return min + Math.round((v - min) / (float) step) * step;
    }

    private float frac(int v) { return (v - min) / (float) (max - min); }

    private float trackLeft() { return ui.dp(10); }
    private float trackRight() { return getWidth() - ui.dp(10); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                animHandle(ui.dp(2));
                // fall through
            case MotionEvent.ACTION_MOVE: {
                float f = (e.getX() - trackLeft()) / (trackRight() - trackLeft());
                int v = clamp(Math.round(min + f * (max - min)));
                if (v != value) {
                    value = v;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    if (listener != null) listener.onChange(value, true);
                }
                animPos(frac(value), e.getActionMasked() == MotionEvent.ACTION_DOWN ? 220 : 70);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animHandle(ui.dp(4));
                return true;
        }
        return true;
    }

    private void animPos(float to, long ms) {
        if (posAnim != null) posAnim.cancel();
        posAnim = ValueAnimator.ofFloat(pos, to);
        posAnim.setDuration(ms);
        posAnim.setInterpolator(Ui.EMPHASIZED);
        posAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) { pos = (Float) a.getAnimatedValue(); invalidate(); }
        });
        posAnim.start();
    }

    private void animHandle(float to) {
        ValueAnimator a = ValueAnimator.ofFloat(handleW, to);
        a.setDuration(160);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) { handleW = (Float) va.getAnimatedValue(); invalidate(); }
        });
        a.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float l = trackLeft(), rr = trackRight();
        float cy = getHeight() / 2f;
        float th = ui.dp(16);           // track height
        float gap = ui.dp(6);
        float x = l + (rr - l) * pos;
        float big = th / 2f, small = ui.dp(3);

        p.setStyle(Paint.Style.FILL);
        // active part
        if (x - gap > l) {
            p.setColor(ui.primary);
            r.set(l, cy - th / 2, x - gap, cy + th / 2);
            drawRound(c, r, big, small);
        }
        // inactive part
        if (x + gap < rr) {
            p.setColor(ui.secondaryContainer);
            r.set(x + gap, cy - th / 2, rr, cy + th / 2);
            drawRound(c, r, small, big);
        }
        // stop dot at the end
        p.setColor(ui.primary);
        if (rr - x > gap + ui.dp(8)) c.drawCircle(rr - ui.dp(8), cy, ui.dp(2), p);

        // handle
        float hh = ui.dp(44);
        p.setColor(ui.primary);
        r.set(x - handleW / 2, cy - hh / 2, x + handleW / 2, cy + hh / 2);
        c.drawRoundRect(r, handleW / 2, handleW / 2, p);
    }

    /** Rounded rect with different left/right corner radii. */
    private void drawRound(Canvas c, RectF b, float leftR, float rightR) {
        android.graphics.Path path = new android.graphics.Path();
        path.addRoundRect(b, new float[]{leftR, leftR, rightR, rightR, rightR, rightR, leftR, leftR},
                android.graphics.Path.Direction.CW);
        c.drawPath(path, p);
    }
}
