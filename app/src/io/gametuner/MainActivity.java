package io.gametuner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

/**
 * Lightweight home screen: stock Android widgets only (already loaded by the system, nothing
 * custom-drawn, no animations), three plain tabs. Closes itself once the game is launched so
 * none of it stays in memory while you play.
 */
public class MainActivity extends Activity implements Boost.Log {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private int accent, dim;

    private final TextView[] tabs = new TextView[3];
    private final View[] pages = new View[3];
    private int tab;

    private TextView status, stats, lastAction, memLine, appsLine, logView;
    private Button updateBtn;
    private boolean ramOpened;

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
        accent = themeColor(android.R.attr.colorAccent);
        dim = themeColor(android.R.attr.textColorSecondary);
        tab = b == null ? 0 : b.getInt("tab", 0);
        Shizuku.addRequestPermissionResultListener(permListener);
        Shizuku.addBinderReceivedListenerSticky(binderListener);
        build();
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("tab", tab); }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener);
        Shizuku.removeBinderReceivedListener(binderListener);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshStats();
        if (ramOpened) {
            ramOpened = false;
            long d = Boost.lastFreed;
            if (d != Long.MIN_VALUE) log(d > 0 ? "Freed " + Boost.gb(d) + " of RAM" : "RAM was already clean");
        }
        bg(new Runnable() { public void run() { ZWidget.refresh(MainActivity.this); } });
    }

    @Override
    public void onBackPressed() {
        if (tab != 0) select(0); else super.onBackPressed();
    }

    // ======================= layout helpers =======================

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int themeColor(int attr) {
        TypedArray a = obtainStyledAttributes(new int[]{attr});
        int c = a.getColor(0, 0xFF80CBC4);
        a.recycle();
        return c;
    }

    private TextView text(String s, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView note(LinearLayout parent, String s) {
        TextView t = text(s, 12.5f, false);
        t.setTextColor(dim);
        t.setPadding(0, dp(2), 0, dp(6));
        parent.addView(t);
        return t;
    }

    private void section(LinearLayout parent, String s) {
        TextView t = text(s, 12.5f, true);
        t.setTextColor(accent);
        t.setLetterSpacing(0.06f);
        t.setPadding(0, dp(18), 0, dp(4));
        parent.addView(t);
    }

    private Switch toggle(LinearLayout parent, String label, boolean on, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextSize(15);
        s.setChecked(on);
        s.setOnCheckedChangeListener(l);
        s.setPadding(0, dp(8), 0, dp(8));
        parent.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    interface IntFmt { String f(int v); }
    interface IntSet { void set(int v); }

    private void slider(LinearLayout parent, final String label, final int min, int max, final int step, int value,
                        final IntFmt fmt, final IntSet set) {
        final TextView t = text(label + "  ·  " + fmt.f(value), 15, false);
        t.setPadding(0, dp(10), 0, 0);
        parent.addView(t);
        SeekBar sb = new SeekBar(this);
        sb.setMax((max - min) / step);
        sb.setProgress((value - min) / step);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                int v = min + p * step;
                t.setText(label + "  ·  " + fmt.f(v));
                if (user) set.set(v);
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { refreshStats(); }
        });
        parent.addView(sb);
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    /** Two buttons side by side. */
    private void pair(LinearLayout parent, Button a, Button b) {
        LinearLayout row = new LinearLayout(this);
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (b != null) row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    // ======================= layout =======================

    private void build() {
        LinearLayout root = column();
        root.setPadding(dp(18), dp(22), dp(18), 0);
        setContentView(root);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("STAGE Z-Tune", 24, true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        status = text("Shizuku", 13, true);
        status.setPadding(dp(10), dp(8), 0, dp(8));
        status.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { connect(); } });
        head.addView(status);
        root.addView(head);

        LinearLayout tabRow = new LinearLayout(this);
        String[] names = {"Play", "Clean", "More"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = text(names[i], 15, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, dp(12));
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { select(idx); } });
            tabs[i] = t;
            tabRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(tabRow);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        pages[0] = page(buildPlay());
        pages[1] = page(buildClean());
        pages[2] = page(buildMore());
        for (View p : pages) content.addView(p);
        select(tab);
        if (tab != 2) checkUpdateLater = true;
    }

    private View page(LinearLayout body) {
        ScrollView sv = new ScrollView(this);
        body.setPadding(0, 0, 0, dp(24));
        sv.addView(body);
        return sv;
    }

    private boolean checkUpdateLater;

    private void select(int i) {
        tab = i;
        for (int k = 0; k < 3; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            tabs[k].setTextColor(k == i ? accent : dim);
        }
        if (i == 1) refreshStats();
        if (i == 2 && checkUpdateLater) { checkUpdateLater = false; checkUpdate(); }
    }

    // ----------------------- Play -----------------------

    private LinearLayout buildPlay() {
        LinearLayout body = column();
        stats = text("", 13, false);
        stats.setTextColor(dim);
        stats.setPadding(0, dp(4), 0, dp(10));
        body.addView(stats);

        Button play = button("▶  PLAY", new View.OnClickListener() {
            public void onClick(View v) { boostAndLaunch(); }
        });
        play.setTextSize(20);
        play.setTypeface(Typeface.DEFAULT_BOLD);
        play.setBackgroundTintList(ColorStateList.valueOf(accent));
        play.setTextColor(0xFF000000);
        body.addView(play, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        lastAction = text("Cleans RAM, applies your tweaks, opens the game", 12.5f, false);
        lastAction.setTextColor(dim);
        lastAction.setGravity(Gravity.CENTER);
        lastAction.setPadding(0, dp(6), 0, 0);
        body.addView(lastAction);

        section(body, "WHILE PLAYING");
        toggle(body, "FPS counter", prefs.fps(), new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { prefs.fps(on); }
        });
        toggle(body, "Wide screen", prefs.wide(), new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { prefs.wide(on); refreshStats(); }
        });
        toggle(body, "Edge touch fix (back swipes while wide)", prefs.edgeFix(), new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { prefs.edgeFix(on); }
        });
        toggle(body, "Close apps before playing", prefs.clean(), new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { prefs.clean(on); }
        });
        toggle(body, "Low-ping mode (Data Saver for other apps)", prefs.lowPing(), new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { prefs.lowPing(on); }
        });
        if (!prefs.monsterKeys().isEmpty()) {
            toggle(body, "Monster mode with PLAY", prefs.monster(), new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton b, boolean on) { prefs.monster(on); }
            });
        }

        section(body, "TUNING");
        slider(body, "Resolution", 30, 100, 5, prefs.scale(), new IntFmt() {
            public String f(int v) { return v >= 100 ? "Native" : v + "%"; }
        }, new IntSet() { public void set(int v) { prefs.scale(v); } });
        slider(body, "Stretch", 3, 25, 1, prefs.stretch(), new IntFmt() {
            public String f(int v) { return "+" + v + "%"; }
        }, new IntSet() { public void set(int v) { prefs.stretch(v); } });
        toggle(body, "Flip edge touch side (if edge taps land wrong)", prefs.edgeFlip(), new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { prefs.edgeFlip(on); }
        });
        note(body, "In game: ⇔ toggles the stretch, ▴ docks the overlay to just the FPS number.");
        return body;
    }

    // ----------------------- Clean -----------------------

    private LinearLayout buildClean() {
        LinearLayout body = column();
        section(body, "MEMORY");
        memLine = text("–", 22, true);
        body.addView(memLine);
        pair(body, button("Free up RAM", new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                Boost.lastFreed = Long.MIN_VALUE;
                ramOpened = true;
                startActivity(new Intent(MainActivity.this, RamActivity.class));
            }
        }), button("Cache cleaner", new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, CacheActivity.class)); }
        }));

        section(body, "APP LISTS");
        appsLine = note(body, "");
        pair(body, button("Manage apps", new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, AppsActivity.class)); }
        }), null);

        section(body, "ACTIVITY");
        logView = text("Nothing yet.", 12, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(dim);
        logView.setTextIsSelectable(true);
        body.addView(logView);
        return body;
    }

    // ----------------------- More -----------------------

    private LinearLayout buildMore() {
        LinearLayout body = column();
        section(body, "TOOLS");
        pair(body, button("Restore screen", new View.OnClickListener() {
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
        }), button("Device check", new View.OnClickListener() {
            public void onClick(View v) {
                Toast.makeText(MainActivity.this, "Checking this phone…", Toast.LENGTH_SHORT).show();
                bg(new Runnable() { public void run() {
                    final String r = DeviceCheck.run(MainActivity.this);
                    ui.post(new Runnable() { public void run() { showReport(r); } });
                } });
            }
        }));
        pair(body, button("Apply downscale", new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() { Boost.applyScale(MainActivity.this, MainActivity.this); } });
            }
        }), button("Remove downscale", new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                bg(new Runnable() { public void run() { Boost.resetScale(MainActivity.this, MainActivity.this); } });
            }
        }));

        section(body, "MONSTER MODE");
        buildMonster(body);

        section(body, "GAME");
        EditText pkg = new EditText(this);
        pkg.setSingleLine(true);
        pkg.setTextSize(14);
        pkg.setText(prefs.game());
        pkg.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { prefs.game(e.toString().trim()); }
        });
        body.addView(pkg);

        section(body, "UPDATES");
        updateBtn = button("Check for updates", new View.OnClickListener() {
            public void onClick(View v) { onUpdateTap(); }
        });
        body.addView(updateBtn);

        section(body, "SNIPER 1v1");
        note(body, "Think you can outsnipe Griff? CODM UID " + Credits.UID + " (Social → Add friends → search UID).");
        pair(body, button("Copy UID", new View.OnClickListener() {
            public void onClick(View v) {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("CODM UID", Credits.UID));
                ((Button) v).setText("Copied ✓");
            }
        }), button("Open CODM", new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage(prefs.game());
                if (i != null) startActivity(i);
            }
        }));
        String ver = "";
        try { ver = " · v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable ignored) { }
        TextView by = note(body, "made by Griff" + ver);
        by.setGravity(Gravity.CENTER);
        by.setPadding(0, dp(18), 0, 0);
        return body;
    }

    // ----------------------- Monster mode (learned) -----------------------

    private int monsterStep;   // 0 idle, 1 waiting for ON, 2 waiting for OFF
    private java.util.Map<String, String> snapOff1, snapOn;

    private void buildMonster(LinearLayout body) {
        final String learned = prefs.monsterKeys();
        final TextView step = note(body, learned.isEmpty()
                ? "Teach Z-Tune your phone's performance mode (iQOO Monster mode) once; PLAY then turns it on, closing the game turns it off."
                : "Learned: " + MonsterMode.describe(learned) + ". Toggle it on the Play tab.");
        final Button btn = button(learned.isEmpty() ? "Teach Z-Tune" : "Teach again", null);
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!ensure()) return;
                btn.setEnabled(false);
                step.setText("Reading settings…");
                bg(new Runnable() { public void run() {
                    final java.util.Map<String, String> snap = MonsterMode.snapshot();
                    ui.post(new Runnable() { public void run() {
                        btn.setEnabled(true);
                        if (monsterStep == 0) {
                            snapOff1 = snap;
                            monsterStep = 1;
                            step.setText("1 / 2 · Monster mode must be OFF now. Turn it ON in Game Space / Ultra Game Mode, come back, tap below.");
                            btn.setText("I turned it ON");
                        } else if (monsterStep == 1) {
                            snapOn = snap;
                            monsterStep = 2;
                            step.setText("2 / 2 · Now turn it OFF again, come back, tap below.");
                            btn.setText("I turned it OFF");
                        } else {
                            monsterStep = 0;
                            String res = MonsterMode.learn(snapOff1, snapOn, snap);
                            if (res.isEmpty()) {
                                step.setText("No setting changed with it, so Z-Tune can't reach it. Nothing saved.");
                                btn.setText("Try again");
                            } else {
                                prefs.monsterKeys(res);
                                prefs.monster(true);
                                log("Monster mode learned: " + MonsterMode.describe(res).replace('\n', ' '));
                                recreate();
                            }
                        }
                    } });
                } });
            }
        });
        pair(body, btn, null);
    }

    // ----------------------- updates -----------------------

    private String[] latest;
    private boolean updating;

    private void setUpdateBtn(String s, boolean enabled) {
        updateBtn.setText(s);
        updateBtn.setEnabled(enabled);
    }

    private void checkUpdate() {
        setUpdateBtn("Checking for updates…", false);
        bg(new Runnable() { public void run() {
            final String[] l = Updater.latest();
            final int cur = Updater.current(MainActivity.this);
            ui.post(new Runnable() { public void run() {
                latest = l;
                if (l == null) setUpdateBtn("Couldn't check · tap to retry", true);
                else if (Integer.parseInt(l[0]) > cur) setUpdateBtn("Install update · v" + l[1], true);
                else setUpdateBtn("Up to date", false);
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

    // ======================= state =======================

    private void refreshStats() {
        long ram = Boost.freeRam(this);
        stats.setText("RAM " + Boost.gb(ram) + " free  ·  Render " + (prefs.scale() >= 100 ? "native" : prefs.scale() + "%")
                + "  ·  Wide " + (prefs.wide() ? "+" + prefs.stretch() + "%" : "off"));
        memLine.setText(Boost.gb(ram) + " free");
        appsLine.setText(prefs.whitelist().size() + " kept (never closed) · " + prefs.blacklist().size()
                + " blocked (stay closed while you play) · all others close once");
    }

    private void connect() {
        if (!Sh.binderAlive()) { toast("Shizuku isn't running. Start it first."); return; }
        if (Sh.ready()) { toast("Shizuku already connected."); return; }
        Shizuku.requestPermission(7);
    }

    private boolean ensure() {
        if (Sh.ready()) return true;
        toast("Shizuku isn't connected. Tap the Shizuku status at the top.");
        return false;
    }

    private void refreshStatus() {
        ui.post(new Runnable() {
            public void run() {
                if (Sh.ready()) {
                    status.setText("● Connected");
                    status.setTextColor(0xFF7CFFA0);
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
                    status.setText("● Tap to connect");
                    status.setTextColor(0xFFFFD36E);
                } else {
                    status.setText("● Shizuku off");
                    status.setTextColor(0xFFFF6B6B);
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
        if (f > 0) toast("Freed " + Boost.gb(f) + " RAM");
        finish();   // nothing of the UI stays in memory during the match
    }

    private void bg(Runnable r) { new Thread(r).start(); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void showReport(final String r) {
        TextView tv = text(r, 11.5f, false);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(20), dp(12), dp(20), dp(12));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("Device check")
                .setView(sv)
                .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Z-Tune check", r));
                        toast("Copied");
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private int logLines;

    @Override
    public void log(final String s) {
        ui.post(new Runnable() {
            public void run() {
                if (logView == null) return;
                if (logLines == 0) logView.setText("");
                if (++logLines > 40) {   // keep the log small
                    CharSequence t = logView.getText();
                    int cut = t.toString().indexOf('\n');
                    if (cut >= 0) logView.setText(t.subSequence(cut + 1, t.length()));
                }
                logView.append(s + "\n");
                if (lastAction != null && s.length() < 90) lastAction.setText(s);
            }
        });
    }
}
