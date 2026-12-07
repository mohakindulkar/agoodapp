package io.gametuner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/** Material 3 switch: outlined track when off, filled with a check-thumb when on, springy thumb. */
final class M3Switch extends View {
    interface Listener { void onChange(boolean on); }

    private final Ui ui;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path check = new Path();
    private boolean checked, pressed;
    private float f;        // 0 = off, 1 = on (animated, may overshoot)
    private float grow;     // 0..1 pressed growth
    private Listener listener;
    private ValueAnimator anim;

    M3Switch(Context c, Ui ui) {
        super(c);
        this.ui = ui;
        setClickable(true);
    }

    void setListener(Listener l) { listener = l; }
    boolean isChecked() { return checked; }

    void toggle() {
        setChecked(!checked, true);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (listener != null) listener.onChange(checked);
    }

    void setChecked(boolean on, boolean animate) {
        checked = on;
        if (anim != null) anim.cancel();
        if (!animate) { f = on ? 1 : 0; invalidate(); return; }
        anim = ValueAnimator.ofFloat(f, on ? 1 : 0);
        anim.setDuration(340);
        anim.setInterpolator(new OvershootInterpolator(1.4f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) { f = (Float) a.getAnimatedValue(); invalidate(); }
        });
        anim.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: setPressedGrow(true); return true;
            case MotionEvent.ACTION_UP:
                setPressedGrow(false);
                if (e.getX() >= 0 && e.getX() <= getWidth() && e.getY() >= 0 && e.getY() <= getHeight()) toggle();
                return true;
            case MotionEvent.ACTION_CANCEL: setPressedGrow(false); return true;
        }
        return true;
    }

    private void setPressedGrow(boolean on) {
        pressed = on;
        ValueAnimator a = ValueAnimator.ofFloat(grow, on ? 1 : 0);
        a.setDuration(150);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) { grow = (Float) va.getAnimatedValue(); invalidate(); }
        });
        a.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = ui.dp(52), h = ui.dp(32);
        float left = (getWidth() - w) / 2f, top = (getHeight() - h) / 2f;
        float t = Math.max(0, Math.min(1, f));
        r.set(left, top, left + w, top + h);

        // track
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.blend(ui.surfaceContainerHighest, ui.primary, t));
        c.drawRoundRect(r, h / 2, h / 2, p);
        if (t < 1) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(ui.dp(2));
            p.setColor(Ui.alpha(ui.outline, 1 - t));
            r.inset(ui.dp(1), ui.dp(1));
            c.drawRoundRect(r, h / 2, h / 2, p);
        }

        // thumb: 16dp off, 24dp on, 28dp pressed
        float d = ui.dp(16) + (ui.dp(24) - ui.dp(16)) * t + ui.dp(4) * grow;
        float pad = ui.dp(4) + (h - ui.dp(8) - ui.dp(24)) / 2f;
        float minX = left + h / 2f, maxX = left + w - h / 2f;
        float cx = minX + (maxX - minX) * f;
        float cy = top + h / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.blend(ui.outline, ui.onPrimary, t));
        c.drawCircle(cx, cy, d / 2f, p);

        // check mark fades in
        if (t > 0.3f) {
            float s = ui.dp(5.5f);
            check.reset();
            check.moveTo(cx - s, cy);
            check.lineTo(cx - s * 0.3f, cy + s * 0.7f);
            check.lineTo(cx + s, cy - s * 0.65f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(ui.dp(2));
            p.setColor(Ui.alpha(ui.primary, (t - 0.3f) / 0.7f));
            c.drawPath(check, p);
        }
    }
}
