package io.gametuner;

import android.content.Context;
import android.graphics.Typeface;

/** Bundled fonts, used only to draw the home-screen widget. */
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

}
