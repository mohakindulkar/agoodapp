package io.gametuner;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity implements Boost.Log {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private Ui u;
    private LinearLayout root;
    private TextView status, ramStat, scaleStat, wideStat, appsSub, logView;
    private GradientDrawable statusDot;
    private final java.util.List<View> entrance = new java.util.ArrayList<View>();
    private TextView wordStage, wordZ;
    private android.animation.ValueAnimator breathe;
    private boolean firstStats = true;

    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
                public void onRequestPermissionResult(int code, int result) { refreshStatus(); }
            };
    private final Shizuku.OnBinderReceivedListener binderListener =
            new Shizuku.OnBinderReceivedListener() {
                public void onBinderReceived() { refreshStatus(); }
            };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        u = new Ui(this);
        u.window(this);
        Shizuku.addRequestPermissionResultListener(permListener);
        Shizuku.addBinderReceivedListenerSticky(binderListener);
        build(b == null);
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener);
        Shizuku.removeBinderReceivedListener(binderListener);
        super.onDestroy();
    }

    private android.animation.Animator dotPulse;

    @Override
    protected void onPause() {
        if (breathe != null) breathe.pause();
        if (dotPulse != null) dotPulse.pause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (breathe != null) { if (breathe.isStarted()) breathe.resume(); else breathe.start(); }
        if (dotPulse != null && dotPulse.isPaused()) dotPulse.resume();
        refreshStatus();
        refreshStats();
        if (appsSub != null) appsSub.setText(appsSummary());
    }

    private LinearLayout card(String title) {
        LinearLayout c = u.card(root, title);
        later(c);
        return c;
    }

    private void later(View v) {
        Ui.hide(v);
        entrance.add(v);
    }

    /** Header decode + staggered cards. Runs after the intro, or right away on recreate. */
    private void runEntrance() {
        for (int i = 0; i < entrance.size(); i++) u.enter(entrance.get(i), i);
        Fonts.scramble(wordStage, "STAGE", 600, 80);
        Fonts.scramble(wordZ, "Z-Tune", 650, 260);
    }

    private void startActivityAnimated(Class<?> cls) {
        startActivity(new Intent(this, cls));
        overridePendingTransition(R.anim.zt_in, R.anim.zt_out);
    }

    private void build(boolean coldStart) {
        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.setVerticalScrollBarEnabled(false);
        root = u.column();
        root.setPadding(u.dp(16), u.dp(28), u.dp(16), u.dp(40));
        sv.addView(root);
        final android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.addView(sv);
        setContentView(frame);

        // ---- Header (Pixeloid Sans wordmark)
        LinearLayout head = u.column();
        head.setPadding(u.dp(8), u.dp(8), 0, u.dp(14));
        wordStage = u.display("STAGE", 50, u.onSurface);
        wordZ = u.display("Z-Tune", 36, u.primary);
        wordZ.setPadding(0, u.dp(4), 0, 0);
        head.addView(wordStage);
        head.addView(wordZ);
        root.addView(head);
        later(head);

        LinearLayout st = u.row();
        st.setPadding(u.dp(14), u.dp(8), u.dp(16), u.dp(8));
        st.setBackground(u.ripple(u.surfaceContainerHigh, 100, u.onSurface));
        View dot = new View(this);
        statusDot = u.round(u.outline, 100);
        dot.setBackground(statusDot);
        st.addView(dot, new LinearLayout.LayoutParams(u.dp(10), u.dp(10)));
        status = u.text("Shizuku", 13.5f, u.onSurface, true);
        status.setPadding(u.dp(10), 0, 0, 0);
        st.addView(status);
        st.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { connect(); }
        });
        Ui.press(st);
        android.animation.ObjectAnimator pulse = android.animation.ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.35f);
        pulse.setDuration(900);
        pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        dotPulse = pulse;
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = u.dp(4);
        root.addView(st, stlp);
        later(st);

        // ---- Hero
        LinearLayout hero = u.card(root, null);
        hero.setBackground(u.round(u.primaryContainer, 36));
        hero.setPadding(u.dp(22), u.dp(22), u.dp(22), u.dp(22));
        later(hero);
        hero.addView(u.text("Ready to drop in", 24, u.onPrimaryContainer, true));
        TextView sub = u.text("Clean RAM, apply your tweaks and launch the game", 13.5f, Ui.alpha(u.onPrimaryContainer, 0.8f), false);
        sub.setPadding(0, u.dp(4), 0, u.dp(14));
        hero.addView(sub);

        LinearLayout stats = u.row();
        ramStat = stat(stats, "RAM free", "–");
        scaleStat = stat(stats, "Render", "–");
        wideStat = stat(stats, "Wide", "–");
        hero.addView(stats);

        TextView play = u.text("▶   PLAY", 20, u.onPrimary, true);
        play.setGravity(Gravity.CENTER);
        play.setLetterSpacing(0.08f);
        play.setBackground(u.ripple(u.primary, 100, u.onPrimary));
        play.setClickable(true);
        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                u.buzz(v, android.view.HapticFeedbackConstants.CONFIRM);
                boostAndLaunch();
            }
        });
        Ui.press(play);
        // Breathing glow behind PLAY (paused while the app isn't visible).
        android.widget.FrameLayout playWrap = new android.widget.FrameLayout(this);
        playWrap.setClipChildren(false);
        hero.setClipChildren(false);
        final View halo = new View(this);
        halo.setBackground(u.round(Ui.alpha(u.primary, 0.35f), 100));
        playWrap.addView(halo, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(68)));
        playWrap.addView(play, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(68)));
        breathe = android.animation.ValueAnimator.ofFloat(0f, 1f);
        breathe.setDuration(1600);
        breathe.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        breathe.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        breathe.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        breathe.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(android.animation.ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                halo.setScaleX(1f + 0.035f * f);
                halo.setScaleY(1f + 0.16f * f);
                halo.setAlpha(0.9f - 0.7f * f);
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = u.dp(18);
        hero.addView(playWrap, plp);

        // ---- Performance
        LinearLayout perf = card("PERFORMANCE");
        u.sliderRow(perf, "Render resolution", 30, 100, 5, prefs.scale(), new M3Slider.Format() {
            public String format(int v) { return v >= 100 ? "Native" : v + "%"; }
        }, new M3Slider.Listener() {
            public void onChange(int v, boolean user) { prefs.scale(v); refreshStats(); }
        });
        u.note(perf, "Android Game Mode downscale (same as TMPAD). Applied each time the game starts.");
        u.switchRow(perf, "FPS counter", "Small number in the corner while playing", prefs.fps(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.fps(on); }
        });

        // ---- Wide
        LinearLayout wide = card("WIDE SCREEN");
        u.switchRow(wide, "Stretch the game", "Only while the game is on screen", prefs.wide(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.wide(on); refreshStats(); }
        });
        u.sliderRow(wide, "Stretch amount", 3, 25, 1, prefs.stretch(), new M3Slider.Format() {
            public String format(int v) { return v + "%"; }
        }, new M3Slider.Listener() {
            public void onChange(int v, boolean user) { prefs.stretch(v); refreshStats(); }
        });
        u.switchRow(wide, "Edge touch fix", "Makes back swipes and buttons at the far edges work while stretched",
                prefs.edgeFix(), new M3Switch.Listener() {
                    public void onChange(boolean on) { prefs.edgeFix(on); }
                });
        u.switchRow(wide, "Flip edge touch side", "Only if edge taps land on the opposite side",
                prefs.edgeFlip(), new M3Switch.Listener() {
                    public void onChange(boolean on) { prefs.edgeFlip(on); }
                });
        u.note(wide, "In game the overlay has ⇔ to turn the stretch on or off and ‹ for back.");

        // ---- Apps & memory
        LinearLayout apps = card("APPS & MEMORY");
        u.switchRow(apps, "Close apps before playing", "Everything except your Keep list", prefs.clean(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.clean(on); }
        });
        LinearLayout manage = u.row();
        manage.setPadding(u.dp(16), u.dp(12), u.dp(12), u.dp(12));
        manage.setBackground(u.ripple(u.surfaceContainerHigh, 20, u.onSurface));
        LinearLayout mt = u.column();
        mt.addView(u.text("Manage apps", 16, u.onSurface, false));
        appsSub = u.text(appsSummary(), 12.5f, u.onSurfaceVariant, false);
        mt.addView(appsSub);
        manage.addView(mt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        manage.addView(u.text("›", 26, u.onSurfaceVariant, false));
        manage.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivityAnimated(AppsActivity.class); }
        });
        Ui.press(manage);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = u.dp(6);
        apps.addView(manage, mlp);
        u.button(apps, "Free up RAM now", Ui.TONAL, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() {
                    Boost.cleanApps(MainActivity.this, MainActivity.this);
                    refreshStats();
                } });
            }
        });

        // ---- Storage
        LinearLayout storage = card("STORAGE");
        u.note(storage, "See every app's cache size and clear it. The space freed is measured.");
        u.button(storage, "Open cache cleaner", Ui.TONAL, new View.OnClickListener() {
            public void onClick(View v) { startActivityAnimated(CacheActivity.class); }
        });

        // ---- Settings
        LinearLayout set = card("SETTINGS");
        u.switchRow(set, "Haptic feedback", "Vibrate on buttons, switches and slider steps", prefs.haptics(),
                new M3Switch.Listener() {
                    public void onChange(boolean on) { prefs.haptics(on); recreateSoon(); }
                });
        u.switchRow(set, "Material You colors", "On: colors from your wallpaper. Off: Material 3 Expressive palette",
                prefs.dynamicColor(), new M3Switch.Listener() {
                    public void onChange(boolean on) { prefs.dynamicColor(on); recreateSoon(); }
                });

        // ---- Tools
        LinearLayout tools = card("TOOLS");
        u.button(tools, "Restore screen", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                stopService(new Intent(MainActivity.this, GameService.class));
                bg(new Runnable() { public void run() {
                    Boost.restoreSize(MainActivity.this, MainActivity.this);
                    Boost.unblockApps(MainActivity.this);
                } });
            }
        });
        u.button(tools, "Apply downscale only", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() { Boost.applyScale(MainActivity.this, MainActivity.this); } });
            }
        });
        u.button(tools, "Remove downscale", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() { Boost.resetScale(MainActivity.this, MainActivity.this); } });
            }
        });
        u.button(tools, "FPS diagnostics", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                String d = prefs.fpsDiag();
                log(d.isEmpty() ? "No FPS problem recorded." : d);
            }
        });
        TextView pkgLbl = u.text("Game package", 13, u.onSurfaceVariant, false);
        pkgLbl.setPadding(u.dp(4), u.dp(16), 0, u.dp(6));
        tools.addView(pkgLbl);
        EditText pkg = new EditText(this);
        pkg.setSingleLine(true);
        pkg.setText(prefs.game());
        pkg.setTextColor(u.onSurface);
        pkg.setTextSize(14);
        pkg.setBackground(u.round(u.surfaceContainerHigh, 16));
        pkg.setPadding(u.dp(16), u.dp(14), u.dp(16), u.dp(14));
        pkg.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { prefs.game(e.toString()); }
        });
        tools.addView(pkg);

        // ---- Log
        LinearLayout logCard = card("ACTIVITY");
        logView = u.text("", 12, u.onSurfaceVariant, false);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logView.setText("Nothing yet.");
        logCard.addView(logView);

        if (coldStart) {
            SplashView splash = new SplashView(this, u);
            splash.setOnDone(new Runnable() { public void run() { runEntrance(); } });
            frame.addView(splash);
        } else {
            runEntrance();
        }
    }

    private TextView stat(LinearLayout parent, String label, String value) {
        LinearLayout c = u.column();
        c.setBackground(u.round(Ui.alpha(u.onPrimaryContainer, 0.10f), 20));
        c.setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10));
        TextView v = u.text(value, 18, u.onPrimaryContainer, true);
        c.addView(v);
        c.addView(u.text(label, 11.5f, Ui.alpha(u.onPrimaryContainer, 0.75f), false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = u.dp(8);
        parent.addView(c, lp);
        return v;
    }

    private String appsSummary() {
        int k = prefs.whitelist().size(), b = prefs.blacklist().size();
        return k + " kept · " + b + " blocked during play · rest closed once";
    }

    private void refreshStats() {
        final long ramBytes = Boost.freeRam(this);
        final String ram = Boost.gb(ramBytes);
        ui.post(new Runnable() {
            public void run() {
                if (ramStat == null) return;
                if (firstStats) {
                    firstStats = false;
                    android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, ramBytes / 1073741824f);
                    a.setDuration(1100);
                    a.setStartDelay(1500);
                    a.setInterpolator(Ui.EMPHASIZED);
                    a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                        public void onAnimationUpdate(android.animation.ValueAnimator va) {
                            ramStat.setText(String.format(java.util.Locale.US, "%.1f GB", (Float) va.getAnimatedValue()));
                        }
                    });
                    a.start();
                } else {
                    ramStat.setText(ram);
                }
                scaleStat.setText(prefs.scale() >= 100 ? "Native" : prefs.scale() + "%");
                wideStat.setText(prefs.wide() ? "+" + prefs.stretch() + "%" : "Off");
            }
        });
    }

    private void connect() {
        if (!Sh.binderAlive()) { log("Shizuku isn't running. Start it first."); return; }
        if (Sh.ready()) { log("Shizuku already connected."); return; }
        Shizuku.requestPermission(7);
    }

    private boolean ensure() {
        if (Sh.ready()) return true;
        log("Shizuku isn't connected. Tap the Shizuku chip at the top.");
        return false;
    }

    private void refreshStatus() {
        ui.post(new Runnable() {
            public void run() {
                if (status == null) return;
                if (Sh.ready()) {
                    status.setText("Shizuku connected");
                    statusDot.setColor(0xFF7CFFA0);
                    if (dotPulse != null) dotPulse.cancel();
                    bg(new Runnable() { public void run() {
                        Boost.selfGrant(MainActivity.this);
                        // Undo blocks left over if a session ended without cleaning up.
                        if (!GameService.isRunning()) Boost.unblockApps(MainActivity.this);
                    } });
                } else if (Sh.binderAlive()) {
                    status.setText("Tap to connect Shizuku");
                    statusDot.setColor(0xFFFFD36E);
                    if (dotPulse != null && !dotPulse.isStarted()) dotPulse.start();
                } else {
                    status.setText("Shizuku not running");
                    statusDot.setColor(u.error);
                    if (dotPulse != null && !dotPulse.isStarted()) dotPulse.start();
                }
            }
        });
    }

    private void boostAndLaunch() {
        if (!ensure()) return;
        bg(new Runnable() {
            public void run() {
                if (!Boost.prepare(MainActivity.this, MainActivity.this)) return;
                ui.post(new Runnable() { public void run() { launchGame(); } });
            }
        });
    }

    private void launchGame() {
        Intent i = getPackageManager().getLaunchIntentForPackage(prefs.game());
        if (i == null) { log("Game not installed: " + prefs.game()); return; }
        GameService.start(this);
        startActivity(i);
        log("Launched.");
    }

    private void bg(Runnable r) { new Thread(r).start(); }

    /** Rebuild the screen with the new settings once the switch animation has played. */
    private void recreateSoon() {
        ui.postDelayed(new Runnable() { public void run() { recreate(); } }, 380);
    }

    private boolean logEmpty = true;

    @Override
    public void log(final String s) {
        ui.post(new Runnable() {
            public void run() {
                if (logView == null) return;
                if (logEmpty) { logView.setText(""); logEmpty = false; }
                logView.append(s + "\n");
            }
        });
    }
}
