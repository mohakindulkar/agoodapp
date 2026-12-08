package io.gametuner;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A small hand-made Material 3 (Expressive-style) kit: Material You colors from the system
 * palette (Android 12+), dark scheme, rounded cards, pill buttons with springy press, and
 * entrance animations. No libraries needed.
 */
final class Ui {
    final Context c;
    final int primary, onPrimary, primaryContainer, onPrimaryContainer;
    final int secondaryContainer, onSecondaryContainer, tertiary, tertiaryContainer, onTertiaryContainer;
    final int surface, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest;
    final int onSurface, onSurfaceVariant, outline, error;
    final boolean haptics;

    static final Interpolator EMPHASIZED = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    static final Interpolator SPRING = new OvershootInterpolator(1.6f);

    Ui(Context c) {
        this.c = c;
        Prefs prefs = new Prefs(c);
        haptics = prefs.haptics();
        if (Build.VERSION.SDK_INT >= 31 && prefs.dynamicColor()) {
            primary = col(android.R.color.system_accent1_200);
            onPrimary = col(android.R.color.system_accent1_800);
            primaryContainer = col(android.R.color.system_accent1_700);
            onPrimaryContainer = col(android.R.color.system_accent1_100);
            secondaryContainer = col(android.R.color.system_accent2_700);
            onSecondaryContainer = col(android.R.color.system_accent2_100);
            tertiary = col(android.R.color.system_accent3_200);
            tertiaryContainer = col(android.R.color.system_accent3_700);
            onTertiaryContainer = col(android.R.color.system_accent3_100);
            surface = col(android.R.color.system_neutral1_900);
            surfaceContainer = blend(col(android.R.color.system_neutral1_900), col(android.R.color.system_neutral1_800), 0.45f);
            surfaceContainerHigh = col(android.R.color.system_neutral1_800);
            surfaceContainerHighest = blend(col(android.R.color.system_neutral1_800), col(android.R.color.system_neutral1_700), 0.4f);
            onSurface = col(android.R.color.system_neutral1_100);
            onSurfaceVariant = col(android.R.color.system_neutral2_200);
            outline = col(android.R.color.system_neutral2_400);
        } else {
            // Material 3 Expressive baseline (dark)
            primary = 0xFFD0BCFF; onPrimary = 0xFF381E72; primaryContainer = 0xFF4F378B; onPrimaryContainer = 0xFFEADDFF;
            secondaryContainer = 0xFF4A4458; onSecondaryContainer = 0xFFE8DEF8;
            tertiary = 0xFFEFB8C8; tertiaryContainer = 0xFF633B48; onTertiaryContainer = 0xFFFFD8E4;
            surface = 0xFF141218; surfaceContainer = 0xFF211F26; surfaceContainerHigh = 0xFF2B2930;
            surfaceContainerHighest = 0xFF36343B; onSurface = 0xFFE6E0E9; onSurfaceVariant = 0xFFCAC4D0; outline = 0xFF938F99;
        }
        error = 0xFFFFB4AB;
    }

    private int col(int id) { return c.getColor(id); }

    static int blend(int a, int b, float t) {
        return Color.rgb(
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    static int alpha(int color, float a) {
        return (color & 0x00FFFFFF) | ((int) (a * 255) << 24);
    }

    int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    void window(Activity a) {
        Window w = a.getWindow();
        w.setStatusBarColor(surface);
        w.setNavigationBarColor(surface);
        w.getDecorView().setBackgroundColor(surface);
    }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    Drawable ripple(int bg, float radiusDp, int rippleOn) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(rippleOn, 0.16f)), round(bg, radiusDp), round(Color.WHITE, radiusDp));
    }

    /** Haptic feedback, only if enabled in settings. */
    void buzz(View v, int type) {
        if (haptics) v.performHapticFeedback(type);
    }

    // ---------------- text ----------------

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.cal(c));   // Cal Sans everywhere (it is a single, already-heavy weight)
        if (!bold) t.setLetterSpacing(0.01f);
        return t;
    }

    /** Pixeloid Sans wordmark text. */
    TextView display(String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.pixel(c));
        t.setIncludeFontPadding(false);
        t.setShadowLayer(dp(12), 0, 0, alpha(color, 0.35f));
        return t;
    }

    // ---------------- containers ----------------

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Rounded card with a title. Add children to the returned layout. */
    LinearLayout card(ViewGroup parent, String title) {
        LinearLayout card = column();
        card.setBackground(round(surfaceContainer, 28));
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        if (title != null) {
            TextView t = text(title, 13, primary, true);
            t.setLetterSpacing(0.06f);
            t.setPadding(0, 0, 0, dp(8));
            card.addView(t);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(card, lp);
        return card;
    }

    TextView note(ViewGroup parent, String s) {
        TextView t = text(s, 12.5f, onSurfaceVariant, false);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, dp(4), 0, dp(4));
        parent.addView(t);
        return t;
    }

    // ---------------- buttons ----------------

    /** Springy press feedback, as in M3 Expressive. */
    static void press(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(110).setInterpolator(EMPHASIZED).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(SPRING).start();
                        break;
                }
                return false;
            }
        });
    }

    static final int FILLED = 0, TONAL = 1, OUTLINED = 2;

    TextView button(ViewGroup parent, String label, int style, final View.OnClickListener l) {
        TextView b = text(label, 15, onSurface, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(22), 0, dp(22), 0);
        int bg, fg;
        if (style == FILLED) { bg = primary; fg = onPrimary; }
        else if (style == TONAL) { bg = secondaryContainer; fg = onSecondaryContainer; }
        else { bg = Color.TRANSPARENT; fg = primary; }
        b.setTextColor(fg);
        b.setBackground(ripple(bg, 100, fg));
        if (style == OUTLINED) {
            GradientDrawable g = round(Color.TRANSPARENT, 100);
            g.setStroke(dp(1), outline);
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(fg, 0.16f)), g, round(Color.WHITE, 100)));
        }
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                buzz(v, HapticFeedbackConstants.VIRTUAL_KEY);
                l.onClick(v);
            }
        });
        press(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(8);
        if (parent != null) parent.addView(b, lp);
        return b;
    }

    /** A row with title, subtitle and an M3 switch; tapping anywhere toggles. */
    M3Switch switchRow(ViewGroup parent, String title, String sub, boolean on, M3Switch.Listener l) {
        LinearLayout r = row();
        r.setPadding(0, dp(8), 0, dp(8));
        LinearLayout texts = column();
        texts.addView(text(title, 16, onSurface, false));
        if (sub != null) texts.addView(text(sub, 12.5f, onSurfaceVariant, false));
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final M3Switch sw = new M3Switch(c, this);
        sw.setChecked(on, false);
        sw.setListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(36));
        lp.leftMargin = dp(12);
        r.addView(sw, lp);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { sw.toggle(); }
        });
        parent.addView(r);
        return sw;
    }

    /** Title + value label + expressive slider. */
    M3Slider sliderRow(ViewGroup parent, String title, int min, int max, int step, int value,
                       final M3Slider.Format fmt, final M3Slider.Listener l) {
        LinearLayout head = row();
        head.setPadding(0, dp(10), 0, 0);
        head.addView(text(title, 16, onSurface, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView val = text(fmt.format(value), 16, primary, true);
        head.addView(val);
        parent.addView(head);
        M3Slider s = new M3Slider(c, this, min, max, step, value);
        s.setListener(new M3Slider.Listener() {
            public void onChange(int v, boolean fromUser) {
                val.setText(fmt.format(v));
                if (l != null) l.onChange(v, fromUser);
            }
        });
        parent.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        return s;
    }

    /** Small rounded label chip. */
    TextView chip(String s, int bg, int fg) {
        TextView t = text(s, 12.5f, fg, true);
        t.setBackground(round(bg, 100));
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        return t;
    }

    /**
     * Expressive toggle tile: big rounded tile that morphs shape (round -> squarer) and fills
     * with the accent color when on.
     */
    View toggleTile(String icon, String title, boolean on, final M3Switch.Listener l) {
        final LinearLayout t = column();
        t.setPadding(dp(16), dp(14), dp(16), dp(14));
        final GradientDrawable g = new GradientDrawable();
        t.setBackground(g);
        final TextView ic = text(icon, 22, onSurface, false);
        ic.setTypeface(Typeface.DEFAULT_BOLD);
        final TextView ti = text(title, 15, onSurface, false);
        ti.setPadding(0, dp(10), 0, 0);
        final TextView st = text("", 12, onSurfaceVariant, false);
        t.addView(ic);
        t.addView(ti);
        t.addView(st);
        final boolean[] state = {on};
        final Runnable paint = new Runnable() {
            public void run() {
                boolean o = state[0];
                ic.setTextColor(o ? onPrimaryContainer : onSurfaceVariant);
                ti.setTextColor(o ? onPrimaryContainer : onSurface);
                st.setTextColor(o ? alpha(onPrimaryContainer, 0.8f) : onSurfaceVariant);
                st.setText(o ? "On" : "Off");
            }
        };
        g.setColor(on ? primaryContainer : surfaceContainerHigh);
        g.setCornerRadius(dp(on ? 16 : 28));
        paint.run();
        t.setClickable(true);
        press(t);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                state[0] = !state[0];
                final boolean o = state[0];
                buzz(v, HapticFeedbackConstants.CLOCK_TICK);
                ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
                a.setDuration(420);
                a.setInterpolator(SPRING);
                final int from = o ? surfaceContainerHigh : primaryContainer, to = o ? primaryContainer : surfaceContainerHigh;
                final float r0 = dp(o ? 28 : 16), r1 = dp(o ? 16 : 28);
                a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator va) {
                        float f = (Float) va.getAnimatedValue();
                        g.setColor(blend(from, to, Math.max(0f, Math.min(1f, f))));
                        g.setCornerRadius(r0 + (r1 - r0) * f);
                    }
                });
                a.start();
                paint.run();
                l.onChange(o);
            }
        });
        return t;
    }

    /** Lays views out in rows of {@code perRow} equal-width cells. */
    LinearLayout grid(int perRow, float gapDp, View... cells) {
        LinearLayout col = column();
        LinearLayout row = null;
        for (int i = 0; i < cells.length; i++) {
            if (i % perRow == 0) {
                row = row();
                row.setGravity(Gravity.TOP);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rp.topMargin = dp(gapDp);
                col.addView(row, rp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % perRow > 0) lp.leftMargin = dp(gapDp);
            row.addView(cells[i], lp);
        }
        return col;
    }

    // ---------------- motion ----------------

    /** Staggered entrance: slide up + fade with the emphasized curve. */
    void enter(View v, int index) {
        v.setAlpha(0f);
        v.setTranslationY(dp(36));
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setStartDelay(70L * index).setDuration(620)
                .setInterpolator(EMPHASIZED).start();
    }

    /** Hides a view until enter() is called later. */
    static void hide(View v) { v.setAlpha(0f); }

    static void animateColor(final View v, final GradientDrawable g, int from, int to, long ms) {
        ValueAnimator a = ValueAnimator.ofArgb(from, to);
        a.setDuration(ms);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) { g.setColor((Integer) va.getAnimatedValue()); v.invalidate(); }
        });
        a.start();
    }
}
