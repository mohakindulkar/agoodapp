package io.gametuner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.TextView;

import java.util.Random;

/** Bundled fonts + the pixel "decode" text animation. */
final class Fonts {
    private static Typeface pixel, cal;

    private Fonts() {}

    /** Pixeloid Sans, used only for the "STAGE Z-Tune" wordmark. */
    static Typeface pixel(Context c) {
        if (pixel == null) pixel = load(c, "fonts/PixeloidSans.ttf");
        return pixel;
    }

    /** Cal Sans, used for everything else. */
    static Typeface cal(Context c) {
        if (cal == null) cal = load(c, "fonts/CalSans-Regular.ttf");
        return cal;
    }

    private static Typeface load(Context c, String path) {
        try {
            return Typeface.createFromAsset(c.getApplicationContext().getAssets(), path);
        } catch (Throwable t) {
            return Typeface.DEFAULT_BOLD;
        }
    }

    private static final String NOISE = "#$%&@*+=<>/?01ZXT789ABCDEF";

    /**
     * Pixel "decode": characters flicker through random glyphs and lock in left to right.
     */
    static ValueAnimator scramble(final TextView tv, final String target, long durationMs, long delayMs) {
        final Random rnd = new Random();
        final char[] out = new char[target.length()];
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(durationMs);
        a.setStartDelay(delayMs);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            int lastFrame = -1;
            public void onAnimationUpdate(ValueAnimator va) {
                float f = (Float) va.getAnimatedValue();
                int frame = (int) (va.getCurrentPlayTime() / 45);   // ~22 glyph swaps per second
                if (frame == lastFrame && f < 1f) return;
                lastFrame = frame;
                int n = target.length();
                for (int i = 0; i < n; i++) {
                    char ch = target.charAt(i);
                    float lockAt = 0.25f + 0.7f * i / Math.max(1, n - 1);
                    if (ch == ' ' || ch == '\n' || f >= lockAt) out[i] = ch;
                    else if (f < lockAt - 0.45f) out[i] = ' ';
                    else out[i] = NOISE.charAt(rnd.nextInt(NOISE.length()));
                }
                tv.setText(new String(out));
            }
        });
        tv.setText("");
        a.start();
        return a;
    }
}
