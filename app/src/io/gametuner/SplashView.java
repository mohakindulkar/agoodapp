package io.gametuner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Random;

/**
 * Intro screen shown when the app is opened: pixel field, decoding "STAGE Z-Tune" wordmark,
 * credit and a 1v1 invite. Tap to skip. Removes itself when done.
 */
final class SplashView extends FrameLayout {
    private final Ui u;
    private final PixelField field;
    private Runnable onDone;
    private boolean finished;

    SplashView(Context c, Ui ui) {
        super(c);
        u = ui;
        setBackgroundColor(u.surface);
        setClickable(true);

        field = new PixelField(c);
        addView(field, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = u.column();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(col, clp);

        final TextView stage = word("STAGE", 64, u.onSurface);
        final TextView ztune = word("Z-Tune", 46, u.primary);
        col.addView(stage);
        col.addView(ztune);

        final View bar = new View(c);
        bar.setBackground(u.round(u.primary, 100));
        bar.setPivotX(0);
        bar.setScaleX(0f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(u.dp(180), u.dp(5));
        blp.topMargin = u.dp(22);
        blp.bottomMargin = u.dp(30);
        col.addView(bar, blp);

        final TextView by = u.chip("made by Griff", u.primaryContainer, u.onPrimaryContainer);
        by.setTextSize(15);
        by.setPadding(u.dp(18), u.dp(8), u.dp(18), u.dp(8));
        col.addView(by, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView love = u.text("show some love: 1v1 me, snipers only, in CODM 🎯", 15, u.onSurfaceVariant, false);
        love.setGravity(Gravity.CENTER);
        love.setPadding(u.dp(32), u.dp(14), u.dp(32), 0);
        col.addView(love);

        final TextView skip = u.text("tap to skip", 12, Ui.alpha(u.onSurfaceVariant, 0.6f), false);
        LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        slp.bottomMargin = u.dp(36);
        addView(skip, slp);

        // --- choreography
        Fonts.scramble(stage, "STAGE", 700, 150);
        Fonts.scramble(ztune, "Z-Tune", 750, 420);
        ztune.setScaleX(0.85f); ztune.setScaleY(0.85f);
        ztune.animate().scaleX(1f).scaleY(1f).setStartDelay(1000).setDuration(520)
                .setInterpolator(new OvershootInterpolator(2.2f)).start();
        bar.animate().scaleX(1f).setStartDelay(600).setDuration(1300).setInterpolator(Ui.EMPHASIZED).start();
        pop(by, 1150);
        pop(love, 1350);
        skip.setAlpha(0f);
        skip.animate().alpha(1f).setStartDelay(900).setDuration(400).start();

        setOnClickListener(new OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        postDelayed(new Runnable() { public void run() { finish(); } }, 3400);
    }

    private TextView word(String s, float sp, int color) {
        TextView t = new TextView(getContext());
        t.setTypeface(Fonts.pixel(getContext()));
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setText(s);
        t.setShadowLayer(u.dp(14), 0, 0, Ui.alpha(color, 0.45f));
        return t;
    }

    private void pop(View v, long delay) {
        v.setAlpha(0f);
        v.setTranslationY(u.dp(16));
        v.setScaleX(0.9f); v.setScaleY(0.9f);
        v.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setStartDelay(delay).setDuration(560)
                .setInterpolator(new OvershootInterpolator(1.4f)).start();
    }

    void setOnDone(Runnable r) { onDone = r; }

    private void finish() {
        if (finished) return;
        finished = true;
        animate().alpha(0f).scaleX(1.08f).scaleY(1.08f).setDuration(420).setInterpolator(Ui.EMPHASIZED)
                .withEndAction(new Runnable() {
                    public void run() {
                        field.stop();
                        ViewGroup p = (ViewGroup) getParent();
                        if (p != null) p.removeView(SplashView.this);
                    }
                }).start();
        if (onDone != null) onDone.run();
    }

    /** Twinkling pixel grid with a soft glow, drawn in the accent color. */
    private final class PixelField extends View {
        private final Paint p = new Paint();
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random(7);
        private float[] phase, speed;
        private int cols, rows;
        private float t;
        private final ValueAnimator clock;

        PixelField(Context c) {
            super(c);
            clock = ValueAnimator.ofFloat(0f, 1f);
            clock.setDuration(1000);
            clock.setRepeatCount(ValueAnimator.INFINITE);
            clock.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) { t += 0.016f; invalidate(); }
            });
            clock.start();
        }

        void stop() { clock.cancel(); }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            int cell = u.dp(14);
            cols = w / cell + 1;
            rows = h / cell + 1;
            phase = new float[cols * rows];
            speed = new float[cols * rows];
            for (int i = 0; i < phase.length; i++) {
                phase[i] = rnd.nextFloat() * 6.28f;
                speed[i] = rnd.nextFloat() < 0.12f ? 1.5f + rnd.nextFloat() * 3f : 0f;
            }
            glow.setShader(new RadialGradient(w / 2f, h * 0.42f, Math.max(w, h) * 0.55f,
                    Ui.alpha(u.primary, 0.22f), 0x00000000, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), glow);
            if (phase == null) return;
            int cell = u.dp(14), sz = u.dp(3);
            float reveal = Math.min(1f, t / 1.2f);   // field fades in from the centre
            float cx = getWidth() / 2f, cy = getHeight() * 0.42f;
            float maxD = (float) Math.hypot(cx, cy);
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < cols; x++) {
                    int i = y * cols + x;
                    if (speed[i] == 0f) continue;
                    float px = x * cell, py = y * cell;
                    float d = (float) Math.hypot(px - cx, py - cy) / maxD;
                    if (d > reveal) continue;
                    float a = 0.5f + 0.5f * (float) Math.sin(phase[i] + t * speed[i]);
                    p.setColor(Ui.alpha(u.primary, a * 0.35f * (1f - d * 0.6f)));
                    c.drawRect(px, py, px + sz, py + sz, p);
                }
            }
        }
    }
}
