package io.gametuner;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import rikka.shizuku.Shizuku;

/**
 * Home: compact header + four tabs (Play / Tweaks / Clean / More) behind a floating
 * Material 3 Expressive navigation bar, so each screen fits without much scrolling.
 */
public class MainActivity extends Activity implements Boost.Log {
    private static final int[] TAB_ICONS = {IconView.PLAY, IconView.TUNE, IconView.CLEAN, IconView.MORE};
    private static final String[] TAB_NAMES = {"Play", "Tweaks", "Clean", "More"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private Ui u;

    private FrameLayout content;
    private final View[] pages = new View[4];
    private final View[] indicators = new View[4];
    private final IconView[] navIcons = new IconView[4];
    private final TextView[] navLabels = new TextView[4];
    private int tab;
    private LinearLayout nav;

    private TextView wordStage, wordZ, status, ramStat, scaleStat, wideStat, lastAction;
    private TextView memBig, memSub, keptN, blockedN, logView;
    private GradientDrawable statusDot;
    private ValueAnimator breathe;
    private ObjectAnimator dotPulse;
    private boolean firstStats = true, logEmpty = true;
    private final List<View> entrance = new ArrayList<View>();

    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
                public void onRequestPermissionResult(int code, int result) { refreshStatus(); }
            };
    private final Shizuku.OnBinderReceivedListener binderListener =
            new Shizuku.OnBinderReceivedListener() {
                public void onBinderReceived() { refreshStatus(); }
            };

    // ======================= lifecycle =======================

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        u = new Ui(this);
        u.window(this);
        Shizuku.addRequestPermissionResultListener(permListener);
        Shizuku.addBinderReceivedListenerSticky(binderListener);
        tab = b == null ? 0 : b.getInt("tab", 0);
        build(b == null);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener);
        Shizuku.removeBinderReceivedListener(binderListener);
        super.onDestroy();
    }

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
        if (ramOpened && memSub != null) {
            ramOpened = false;
            long d = Boost.lastFreed;
            if (d != Long.MIN_VALUE) {
                memSub.setText(d > 0 ? "+" + Boost.gb(d) + " freed just now" : "already clean");
                log(d > 0 ? "Freed " + Boost.gb(d) + " of RAM" : "RAM was already clean");
            }
        }
        bg(new Runnable() { public void run() { ZWidget.refresh(MainActivity.this); } });
    }

    @Override
    public void onBackPressed() {
        if (sheetClose != null) sheetClose.run();
        else if (tab != 0) select(0);
        else super.onBackPressed();
    }

    // ======================= layout =======================

    private void build(boolean coldStart) {
        FrameLayout frame = new FrameLayout(this);
        setContentView(frame);

        LinearLayout column = u.column();
        frame.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- header: wordmark left, Shizuku chip right
        LinearLayout head = u.row();
        head.setPadding(u.dp(22), u.dp(26), u.dp(16), u.dp(6));
        LinearLayout words = u.row();
        words.setGravity(Gravity.BOTTOM);
        wordStage = u.display("STAGE", 30, u.onSurface);
        wordZ = u.display("Z-Tune", 22, u.primary);
        wordZ.setPadding(u.dp(8), 0, 0, u.dp(2));
        words.addView(wordStage);
        words.addView(wordZ);
        head.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(statusChip());
        column.addView(head);
        later(head);

        content = new FrameLayout(this);
        column.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        pages[0] = page(buildPlay());
        pages[1] = page(buildTweaks());
        pages[2] = page(buildClean());
        pages[3] = page(buildMore());
        for (int i = 0; i < 4; i++) {
            content.addView(pages[i]);
            pages[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
        }

        // ---- floating navigation bar
        nav = buildNav();
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(80), Gravity.BOTTOM);
        nlp.setMargins(u.dp(16), 0, u.dp(16), u.dp(16));
        frame.addView(nav, nlp);
        paintNav(false);

        nav.setVisibility(View.INVISIBLE);   // slides in after the intro
        if (coldStart) {
            SplashView splash = new SplashView(this, u);
            splash.setElevation(u.dp(40));
            splash.setOnDone(new Runnable() { public void run() { runEntrance(); } });
            frame.addView(splash);
        } else {
            runEntrance();
        }
    }

    /** Wraps a tab's content in a scroll view (only scrolls on small screens). */
    private View page(LinearLayout body) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setClipToPadding(false);
        body.setPadding(u.dp(16), 0, u.dp(16), u.dp(108));   // room for the floating nav
        sv.addView(body);
        return sv;
    }

    private void later(View v) {
        Ui.hide(v);
        entrance.add(v);
    }

    private void runEntrance() {
        for (int i = 0; i < entrance.size(); i++) u.enter(entrance.get(i), i);
        ViewGroup body = (ViewGroup) ((ScrollView) pages[tab]).getChildAt(0);
        for (int i = 0; i < body.getChildCount(); i++) u.enter(body.getChildAt(i), i + 1);
        nav.setTranslationY(u.dp(140));
        nav.setVisibility(View.VISIBLE);
        nav.animate().translationY(0).setStartDelay(350).setDuration(700).setInterpolator(Ui.EMPHASIZED).start();
        Fonts.scramble(wordStage, "STAGE", 600, 80);
        Fonts.scramble(wordZ, "Z-Tune", 650, 260);
    }

    private View statusChip() {
        LinearLayout st = u.row();
        st.setPadding(u.dp(12), u.dp(8), u.dp(14), u.dp(8));
        st.setBackground(u.ripple(u.surfaceContainerHigh, 100, u.onSurface));
        View dot = new View(this);
        statusDot = u.round(u.outline, 100);
        dot.setBackground(statusDot);
        st.addView(dot, new LinearLayout.LayoutParams(u.dp(9), u.dp(9)));
        status = u.text("Shizuku", 12.5f, u.onSurface, true);
        status.setPadding(u.dp(8), 0, 0, 0);
        st.addView(status);
        st.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { connect(); } });
        Ui.press(st);
        dotPulse = ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.3f);
        dotPulse.setDuration(900);
        dotPulse.setRepeatMode(ValueAnimator.REVERSE);
        dotPulse.setRepeatCount(ValueAnimator.INFINITE);
        return st;
    }

    // ----------------------- Play -----------------------

    private LinearLayout buildPlay() {
        LinearLayout body = u.column();

        LinearLayout hero = u.card(body, null);
        hero.setBackground(u.round(u.primaryContainer, 36));
        hero.setPadding(u.dp(20), u.dp(20), u.dp(20), u.dp(18));
        hero.setClipChildren(false);
        hero.addView(u.text("Ready to drop in", 24, u.onPrimaryContainer, true));

        LinearLayout stats = u.row();
        stats.setPadding(0, u.dp(14), 0, 0);
        ramStat = stat(stats, "RAM free");
        scaleStat = stat(stats, "Render");
        wideStat = stat(stats, "Wide");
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
        FrameLayout playWrap = new FrameLayout(this);
        playWrap.setClipChildren(false);
        final View halo = new View(this);
        halo.setBackground(u.round(Ui.alpha(u.primary, 0.35f), 100));
        playWrap.addView(halo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(64)));
        playWrap.addView(play, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(64)));
        breathe = ValueAnimator.ofFloat(0f, 1f);
        breathe.setDuration(2200);
        breathe.setRepeatMode(ValueAnimator.RESTART);
        breathe.setRepeatCount(ValueAnimator.INFINITE);
        breathe.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        halo.setAlpha(0f);
        breathe.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                // expands evenly around the button and fades out, like a sonar ping
                halo.setScaleX(1f + 0.05f * f);
                halo.setScaleY(1f + 0.28f * f);
                halo.setAlpha(0.6f * (1f - f));
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = u.dp(16);
        hero.addView(playWrap, plp);

        lastAction = u.text("Cleans RAM, applies your tweaks, opens the game", 12.5f, Ui.alpha(u.onPrimaryContainer, 0.75f), false);
        lastAction.setGravity(Gravity.CENTER);
        lastAction.setPadding(0, u.dp(10), 0, 0);
        hero.addView(lastAction);

        // quick toggles
        TextView qt = sectionLabel("QUICK TOGGLES");
        body.addView(qt);
        View fps = u.toggleTile(IconView.GAUGE, "FPS counter", prefs.fps(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.fps(on); }
        });
        View wide = u.toggleTile(IconView.WIDE, "Wide screen", prefs.wide(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.wide(on); refreshStats(); }
        });
        View clean = u.toggleTile(IconView.CLOSE_APPS, "Close apps", prefs.clean(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.clean(on); }
        });
        View edge = u.toggleTile(IconView.EDGE, "Edge touch fix", prefs.edgeFix(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.edgeFix(on); }
        });
        body.addView(u.grid(2, 10, fps, wide, clean, edge));
        return body;
    }

    private TextView sectionLabel(String s) {
        TextView t = u.text(s, 12.5f, u.primary, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(u.dp(6), u.dp(18), 0, u.dp(10));
        return t;
    }

    private TextView stat(LinearLayout parent, String label) {
        LinearLayout c = u.column();
        c.setBackground(u.round(Ui.alpha(u.onPrimaryContainer, 0.10f), 20));
        c.setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10));
        TextView v = u.text("–", 18, u.onPrimaryContainer, true);
        c.addView(v);
        c.addView(u.text(label, 11.5f, Ui.alpha(u.onPrimaryContainer, 0.75f), false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = u.dp(8);
        parent.addView(c, lp);
        return v;
    }

    // ----------------------- Tweaks -----------------------

    private LinearLayout buildTweaks() {
        LinearLayout body = u.column();

        LinearLayout render = u.card(body, "RENDER");
        u.sliderRow(render, "Resolution", 30, 100, 5, prefs.scale(), new M3Slider.Format() {
            public String format(int v) { return v >= 100 ? "Native" : v + "%"; }
        }, new M3Slider.Listener() {
            public void onChange(int v, boolean user) { prefs.scale(v); refreshStats(); }
        });
        u.note(render, "Android Game Mode downscale. Applied when the game starts.");

        LinearLayout wide = u.card(body, "WIDE SCREEN");
        u.sliderRow(wide, "Stretch amount", 3, 25, 1, prefs.stretch(), new M3Slider.Format() {
            public String format(int v) { return "+" + v + "%"; }
        }, new M3Slider.Listener() {
            public void onChange(int v, boolean user) { prefs.stretch(v); refreshStats(); }
        });
        u.switchRow(wide, "Flip edge touch side", "Only if edge taps land on the wrong side",
                prefs.edgeFlip(), new M3Switch.Listener() {
                    public void onChange(boolean on) { prefs.edgeFlip(on); }
                });
        u.note(wide, "Turn wide and the edge fix on or off from the Play tab. In game: ⇔ toggles the stretch, ▴ docks the overlay.");

        LinearLayout net = u.card(body, "NETWORK");
        u.switchRow(net, "Low-ping mode", "Mobile data & Wi-Fi: other apps can't download in the background while you play (Data Saver). Wi-Fi also gets low-latency mode. All put back after.",
                prefs.lowPing(), new M3Switch.Listener() {
                    public void onChange(boolean on) { prefs.lowPing(on); }
                });

        buildMonster(body);
        return body;
    }

    // ----------------------- Clean -----------------------

    private LinearLayout buildClean() {
        LinearLayout body = u.column();

        // memory hero
        LinearLayout mem = u.card(body, "MEMORY");
        LinearLayout mrow = u.row();
        LinearLayout mt = u.column();
        memBig = u.text("–", 34, u.onSurface, true);
        memSub = u.text("free right now", 12.5f, u.onSurfaceVariant, false);
        mt.addView(memBig);
        mt.addView(memSub);
        mrow.addView(mt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView free = u.button(null, "Free up", Ui.FILLED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                Boost.lastFreed = Long.MIN_VALUE;
                ramOpened = true;
                open(RamActivity.class);
            }
        });
        mrow.addView(free, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, u.dp(52)));
        mem.addView(mrow);

        // app lists
        LinearLayout apps = u.card(body, "APP LISTS");
        LinearLayout counts = u.row();
        keptN = count(counts, "kept", u.primaryContainer, u.onPrimaryContainer);
        blockedN = count(counts, "blocked", u.tertiaryContainer, u.onTertiaryContainer);
        apps.addView(counts);
        u.note(apps, "Kept apps are never closed. Blocked apps stay closed while you play. All others close once.");
        u.button(apps, "Manage apps", Ui.TONAL, new View.OnClickListener() {
            public void onClick(View v) { open(AppsActivity.class); }
        });

        // storage
        LinearLayout storage = u.card(body, "STORAGE");
        LinearLayout srow = u.row();
        TextView sl = u.text("App cache cleaner", 16, u.onSurface, false);
        srow.addView(sl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView openCache = u.button(null, "Open", Ui.TONAL, new View.OnClickListener() {
            public void onClick(View v) { open(CacheActivity.class); }
        });
        srow.addView(openCache, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, u.dp(48)));
        storage.addView(srow);

        LinearLayout logCard = u.card(body, "ACTIVITY");
        ScrollView ls = new ScrollView(this);
        ls.setVerticalScrollBarEnabled(false);
        logView = u.text("Nothing yet.", 12, u.onSurfaceVariant, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        ls.addView(logView);
        logCard.addView(ls, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(96)));
        return body;
    }

    private TextView count(LinearLayout parent, String label, int bg, int fg) {
        LinearLayout c = u.column();
        c.setBackground(u.round(bg, 24));
        c.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(12));
        TextView n = u.text("0", 28, fg, true);
        c.addView(n);
        c.addView(u.text(label, 12.5f, Ui.alpha(fg, 0.8f), false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = u.dp(10);
        parent.addView(c, lp);
        return n;
    }

    // ----------------------- More -----------------------

    private LinearLayout buildMore() {
        LinearLayout body = u.column();

        LinearLayout set = u.card(body, "SETTINGS");
        u.switchRow(set, "Haptic feedback", null, prefs.haptics(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.haptics(on); recreateSoon(); }
        });
        u.switchRow(set, "Material You colors", "Off = Expressive palette", prefs.dynamicColor(), new M3Switch.Listener() {
            public void onChange(boolean on) { prefs.dynamicColor(on); recreateSoon(); }
        });
        updateBtn = u.button(set, "Checking for updates…", Ui.FILLED, null);
        updateBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onUpdateTap(); }
        });
        checkUpdate();

        LinearLayout tools = u.card(body, "TOOLS");
        TextView restore = u.button(null, "Restore screen", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                stopService(new Intent(MainActivity.this, GameService.class));
                bg(new Runnable() { public void run() {
                    Boost.killStretchHelpers();
                    Boost.restoreSize(MainActivity.this, MainActivity.this);
                    Boost.unblockApps(MainActivity.this);
                    Boost.netRestore(MainActivity.this);
                    MonsterMode.restore(MainActivity.this);
                } });
            }
        });
        TextView apply = u.button(null, "Apply downscale", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() { Boost.applyScale(MainActivity.this, MainActivity.this); } });
            }
        });
        TextView remove = u.button(null, "Remove downscale", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() { Boost.resetScale(MainActivity.this, MainActivity.this); } });
            }
        });
        TextView diag = u.button(null, "Device check", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) {
                android.widget.Toast.makeText(MainActivity.this, "Checking this phone…", android.widget.Toast.LENGTH_SHORT).show();
                bg(new Runnable() { public void run() {
                    final String r = DeviceCheck.run(MainActivity.this);
                    ui.post(new Runnable() { public void run() { showReport(r); } });
                } });
            }
        });
        for (TextView t : new TextView[]{restore, apply, remove, diag}) {
            t.setTextSize(13.5f);
            t.setPadding(u.dp(8), 0, u.dp(8), 0);
            t.setMinHeight(u.dp(48));
        }
        tools.addView(u.grid(2, 8, restore, apply, remove, diag));

        EditText pkg = new EditText(this);
        pkg.setSingleLine(true);
        pkg.setText(prefs.game());
        pkg.setTextColor(u.onSurface);
        pkg.setTextSize(13.5f);
        pkg.setTypeface(Fonts.cal(this));
        pkg.setBackground(u.round(u.surfaceContainerHigh, 16));
        pkg.setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(12));
        pkg.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { prefs.game(e.toString()); }
        });
        LinearLayout prow = u.row();
        prow.setPadding(0, u.dp(12), 0, 0);
        prow.addView(u.text("Game", 13, u.onSurfaceVariant, false));
        LinearLayout.LayoutParams pkl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pkl.leftMargin = u.dp(12);
        prow.addView(pkg, pkl);
        tools.addView(prow);

        // ---- Sniper 1v1
        LinearLayout duel = u.card(body, null);
        duel.setBackground(u.round(u.tertiaryContainer, 28));
        LinearLayout drow = u.row();
        LinearLayout dt = u.column();
        dt.addView(u.text("Sniper 1v1", 18, u.onTertiaryContainer, true));
        dt.addView(u.text("Think you can outsnipe Griff? Add me in CODM", 12.5f, Ui.alpha(u.onTertiaryContainer, 0.8f), false));
        drow.addView(dt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView go = u.button(null, "Challenge", Ui.FILLED, new View.OnClickListener() {
            public void onClick(View v) { showDuelSheet(); }
        });
        go.setBackground(u.ripple(u.onTertiaryContainer, 100, u.tertiaryContainer));
        go.setTextColor(u.tertiaryContainer);
        drow.addView(go, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, u.dp(48)));
        duel.addView(drow);
        return body;
    }

    // ----------------------- Sniper 1v1 sheet -----------------------

    private void showDuelSheet() {
        final FrameLayout frame = (FrameLayout) nav.getParent();
        final View scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setAlpha(0f);
        scrim.setElevation(u.dp(30));
        frame.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout sheet = u.column();
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(u.surfaceContainerHigh);
        float r = u.dp(32);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setElevation(u.dp(31));
        sheet.setPadding(u.dp(24), u.dp(12), u.dp(24), u.dp(32));
        sheet.setClickable(true);
        View handle = new View(this);
        handle.setBackground(u.round(u.outline, 100));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(u.dp(36), u.dp(4));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = u.dp(18);
        sheet.addView(handle, hl);

        TextView h = u.display("SNIPER 1v1", 26, u.tertiary);
        sheet.addView(h);
        TextView sub = u.text("Snipers only. Add me in CODM and send a room invite.", 14, u.onSurfaceVariant, false);
        sub.setPadding(0, u.dp(6), 0, u.dp(16));
        sheet.addView(sub);

        if (!Credits.IGN.isEmpty()) sheet.addView(infoRow("In-game name", Credits.IGN));
        sheet.addView(infoRow("UID", Credits.UID.isEmpty() ? "Coming soon" : Credits.UID));

        TextView how = u.text("In CODM: Social → Add friends → search by UID → paste.", 12.5f, u.onSurfaceVariant, false);
        how.setPadding(0, u.dp(12), 0, u.dp(4));
        sheet.addView(how);

        TextView copy = u.button(null, "Copy UID", Ui.TONAL, new View.OnClickListener() {
            public void onClick(View v) {
                if (Credits.UID.isEmpty()) { ((TextView) v).setText("UID not added yet"); return; }
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("CODM UID", Credits.UID));
                ((TextView) v).setText("Copied ✓");
            }
        });
        TextView open = u.button(null, "Open CODM", Ui.FILLED, new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage(prefs.game());
                if (i != null) startActivity(i);
            }
        });
        LinearLayout btns = u.grid(2, 10, copy, open);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = u.dp(10);
        sheet.addView(btns, bl);

        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        frame.addView(sheet, sl);
        sheet.setTranslationY(u.dp(500));
        sheet.animate().translationY(0).setDuration(480).setInterpolator(Ui.EMPHASIZED).start();
        scrim.animate().alpha(1f).setDuration(300).start();
        final Runnable close = new Runnable() {
            public void run() {
                sheet.animate().translationY(sheet.getHeight() + u.dp(40)).setDuration(300).setInterpolator(Ui.EMPHASIZED)
                        .withEndAction(new Runnable() { public void run() { frame.removeView(sheet); } }).start();
                scrim.animate().alpha(0f).setDuration(300)
                        .withEndAction(new Runnable() { public void run() { frame.removeView(scrim); } }).start();
                sheetClose = null;
            }
        };
        sheetClose = close;
        scrim.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { close.run(); } });
    }

    private Runnable sheetClose;

    private View infoRow(String label, String value) {
        LinearLayout r = u.row();
        r.setBackground(u.round(u.surfaceContainerHighest, 18));
        r.setPadding(u.dp(16), u.dp(14), u.dp(16), u.dp(14));
        r.addView(u.text(label, 13, u.onSurfaceVariant, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(u.text(value, 16, u.onSurface, true));
        LinearLayout wrap = u.column();
        wrap.setPadding(0, u.dp(4), 0, u.dp(4));
        wrap.addView(r);
        return wrap;
    }

    // ======================= navigation =======================

    private LinearLayout buildNav() {
        LinearLayout bar = u.row();
        bar.setBackground(u.round(u.surfaceContainerHigh, 100));
        bar.setElevation(u.dp(8));
        bar.setPadding(u.dp(6), 0, u.dp(6), 0);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = u.column();
            item.setGravity(Gravity.CENTER);
            FrameLayout iconBox = new FrameLayout(this);
            View ind = new View(this);
            ind.setBackground(u.round(u.secondaryContainer, 100));
            indicators[i] = ind;
            iconBox.addView(ind, new FrameLayout.LayoutParams(u.dp(64), u.dp(34), Gravity.CENTER));
            IconView ic = new IconView(this, TAB_ICONS[i], u.onSurfaceVariant);
            navIcons[i] = ic;
            iconBox.addView(ic, new FrameLayout.LayoutParams(u.dp(26), u.dp(26), Gravity.CENTER));
            item.addView(iconBox, new LinearLayout.LayoutParams(u.dp(64), u.dp(34)));
            TextView label = u.text(TAB_NAMES[i], 12.5f, u.onSurfaceVariant, false);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, u.dp(4), 0, 0);
            navLabels[i] = label;
            item.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { select(idx); }
            });
            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    private void paintNav(boolean animate) {
        for (int i = 0; i < 4; i++) {
            boolean on = i == tab;
            navIcons[i].setColor(on ? u.onSecondaryContainer : u.onSurfaceVariant);
            navLabels[i].setTextColor(on ? u.onSurface : u.onSurfaceVariant);
            View ind = indicators[i];
            if (animate) {
                ind.animate().cancel();
                if (on) {
                    ind.setScaleX(0.4f); ind.setAlpha(0f);
                    ind.animate().scaleX(1f).alpha(1f).setDuration(420).setInterpolator(Ui.SPRING).start();
                } else {
                    ind.animate().scaleX(0.4f).alpha(0f).setDuration(180).start();
                }
            } else {
                ind.setScaleX(on ? 1f : 0.4f);
                ind.setAlpha(on ? 1f : 0f);
            }
        }
    }

    private void select(int next) {
        if (next == tab) return;
        u.buzz(nav, android.view.HapticFeedbackConstants.CLOCK_TICK);
        final View out = pages[tab], in = pages[next];
        float dir = next > tab ? 1 : -1;
        tab = next;
        paintNav(true);
        out.animate().cancel();
        out.animate().alpha(0f).translationX(-dir * u.dp(28)).setDuration(160).setInterpolator(Ui.EMPHASIZED)
                .withEndAction(new Runnable() {
                    public void run() { out.setVisibility(View.GONE); out.setTranslationX(0); out.setAlpha(1f); }
                }).start();
        in.setVisibility(View.VISIBLE);
        in.setAlpha(0f);
        in.setTranslationX(dir * u.dp(36));
        in.animate().alpha(1f).translationX(0).setStartDelay(90).setDuration(420).setInterpolator(Ui.EMPHASIZED).start();
        // cards inside cascade in slightly
        ViewGroup body = (ViewGroup) ((ScrollView) in).getChildAt(0);
        for (int i = 0; i < body.getChildCount(); i++) {
            View c = body.getChildAt(i);
            c.setTranslationY(u.dp(14));
            c.animate().translationY(0).setStartDelay(90 + 45L * i).setDuration(460).setInterpolator(Ui.EMPHASIZED).start();
        }
        if (next == 2) refreshStats();
    }

    // ----------------------- Monster mode (learned) -----------------------

    private int monsterStep;   // 0 idle, 1 waiting for ON, 2 waiting for OFF
    private java.util.Map<String, String> snapOff1, snapOn;

    private void buildMonster(LinearLayout body) {
        final LinearLayout card = u.card(body, "MONSTER MODE");
        final String learned = prefs.monsterKeys();
        if (!learned.isEmpty()) {
            u.switchRow(card, "Turn on with PLAY", "Your phone's own performance mode, switched off again after", prefs.monster(),
                    new M3Switch.Listener() { public void onChange(boolean on) { prefs.monster(on); } });
            u.note(card, "Learned: " + MonsterMode.describe(learned));
        } else {
            u.note(card, "iQOO Monster mode (or any phone's performance mode) isn't a public setting, so Z-Tune learns it from you once: you turn it on and off, Z-Tune watches which setting changes.");
        }
        final TextView step = u.text("", 13.5f, u.onSurface, false);
        step.setPadding(u.dp(4), u.dp(8), u.dp(4), u.dp(4));
        step.setVisibility(View.GONE);
        card.addView(step);
        final TextView btn = u.button(card, learned.isEmpty() ? "Teach Z-Tune" : "Teach again", Ui.TONAL, null);
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                btn.setEnabled(false);
                step.setVisibility(View.VISIBLE);
                step.setText("Reading settings…");
                bg(new Runnable() { public void run() {
                    final java.util.Map<String, String> snap = MonsterMode.snapshot();
                    ui.post(new Runnable() { public void run() {
                        btn.setEnabled(true);
                        if (monsterStep == 0) {
                            snapOff1 = snap;
                            monsterStep = 1;
                            step.setText("1 / 2 · Make sure Monster mode is OFF now (it was read as off). Then open Game Space / Ultra Game Mode, turn Monster mode ON, come back and tap below.");
                            btn.setText("I turned it ON");
                        } else if (monsterStep == 1) {
                            snapOn = snap;
                            monsterStep = 2;
                            step.setText("2 / 2 · Now turn Monster mode OFF again, come back and tap below.");
                            btn.setText("I turned it OFF");
                        } else {
                            monsterStep = 0;
                            String res = MonsterMode.learn(snapOff1, snapOn, snap);
                            if (res.isEmpty()) {
                                step.setText("No setting changed with Monster mode, so it's controlled somewhere Z-Tune can't reach. Nothing was saved.");
                                btn.setText("Try again");
                            } else {
                                prefs.monsterKeys(res);
                                prefs.monster(true);
                                log("Monster mode learned: " + MonsterMode.describe(res).replace('\n', ' '));
                                recreateSoon();
                            }
                        }
                    } });
                } });
            }
        });
    }

    // ----------------------- updates -----------------------

    private TextView updateBtn;
    private String[] latest;      // {code, name} once checked
    private boolean updating;

    private void setUpdateBtn(String text, boolean enabled) {
        updateBtn.setText(text);
        updateBtn.setEnabled(enabled);
        updateBtn.animate().alpha(enabled ? 1f : 0.42f).setDuration(200).start();
    }

    private void checkUpdate() {
        setUpdateBtn("Checking for updates…", false);
        bg(new Runnable() { public void run() {
            final String[] l = Updater.latest();
            final int cur = Updater.current(MainActivity.this);
            ui.post(new Runnable() { public void run() {
                latest = l;
                if (updateBtn == null) return;
                String me = "?";
                try { me = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable ignored) { }
                if (l == null) setUpdateBtn("Couldn't check for updates · tap to retry", true);
                else if (Integer.parseInt(l[0]) > cur) setUpdateBtn("Install update · v" + l[1], true);
                else setUpdateBtn("Up to date · v" + me, false);
            } });
        } });
    }

    private void onUpdateTap() {
        if (updating) return;
        if (latest == null || Integer.parseInt(latest[0]) <= Updater.current(this)) { checkUpdate(); return; }
        if (!ensure()) return;
        updating = true;
        setUpdateBtn("Downloading…", false);
        bg(new Runnable() { public void run() {
            final String err = Updater.install(MainActivity.this, new Updater.Progress() {
                public void on(final int pct) {
                    ui.post(new Runnable() { public void run() {
                        updateBtn.setText(pct >= 100 ? "Installing… Z-Tune will reopen" : pct < 0 ? "Downloading…" : "Downloading " + pct + "%");
                    } });
                }
            });
            ui.post(new Runnable() { public void run() {
                updating = false;
                if (err == null) { updateBtn.setText("Installed · reopening…"); return; }
                log(err);
                setUpdateBtn(err + " · tap to retry", true);
            } });
        } });
    }

    private boolean ramOpened;

    private void open(Class<?> cls) {
        startActivity(new Intent(this, cls));
        overridePendingTransition(R.anim.zt_in, R.anim.zt_out);
    }

    // ======================= state =======================

    private void refreshStats() {
        final long ramBytes = Boost.freeRam(this);
        ui.post(new Runnable() {
            public void run() {
                if (ramStat == null) return;
                if (firstStats) {
                    firstStats = false;
                    ValueAnimator a = ValueAnimator.ofFloat(0f, ramBytes / 1073741824f);
                    a.setDuration(1100);
                    a.setStartDelay(1500);
                    a.setInterpolator(Ui.EMPHASIZED);
                    a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        public void onAnimationUpdate(ValueAnimator va) {
                            ramStat.setText(String.format(Locale.US, "%.1f GB", (Float) va.getAnimatedValue()));
                        }
                    });
                    a.start();
                } else {
                    ramStat.setText(Boost.gb(ramBytes));
                }
                memBig.setText(Boost.gb(ramBytes));
                scaleStat.setText(prefs.scale() >= 100 ? "Native" : prefs.scale() + "%");
                wideStat.setText(prefs.wide() ? "+" + prefs.stretch() + "%" : "Off");
                keptN.setText(String.valueOf(prefs.whitelist().size()));
                blockedN.setText(String.valueOf(prefs.blacklist().size()));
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
                    status.setText("Connected");
                    statusDot.setColor(0xFF7CFFA0);
                    dotPulse.cancel();
                    bg(new Runnable() { public void run() {
                        Boost.selfGrant(MainActivity.this);
                        if (!GameService.isRunning()) {
                            Boost.killStretchHelpers();
                            Boost.healSize(MainActivity.this, MainActivity.this);
                            Boost.unblockApps(MainActivity.this);
                            Boost.netRestore(MainActivity.this);
                            MonsterMode.restore(MainActivity.this);
                        }
                    } });
                } else if (Sh.binderAlive()) {
                    status.setText("Tap to connect");
                    statusDot.setColor(0xFFFFD36E);
                    if (!dotPulse.isStarted()) dotPulse.start();
                } else {
                    status.setText("Shizuku off");
                    statusDot.setColor(u.error);
                    if (!dotPulse.isStarted()) dotPulse.start();
                }
            }
        });
    }

    private void boostAndLaunch() {
        if (!ensure()) return;
        lastAction.setText("Boosting…");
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
        long f = Boost.lastFreed;
        lastAction.setText(f > 0 ? "Last boost freed " + Boost.gb(f) + " RAM" : "Launched");
    }

    private void bg(Runnable r) { new Thread(r).start(); }

    private void showReport(final String r) {
        TextView tv = new TextView(this);
        tv.setText(r);
        tv.setTextIsSelectable(true);
        tv.setTextSize(11.5f);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setPadding(u.dp(20), u.dp(12), u.dp(20), u.dp(12));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Device check")
                .setView(sv)
                .setPositiveButton("Copy", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Z-Tune check", r));
                        android.widget.Toast.makeText(MainActivity.this, "Copied", android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void recreateSoon() {
        ui.postDelayed(new Runnable() { public void run() { recreate(); } }, 380);
    }

    @Override
    public void log(final String s) {
        ui.post(new Runnable() {
            public void run() {
                if (logView == null) return;
                if (logEmpty) { logView.setText(""); logEmpty = false; }
                logView.append(s + "\n");
                if (lastAction != null && s.length() < 90 && tab == 0) lastAction.setText(s);
            }
        });
    }
}
