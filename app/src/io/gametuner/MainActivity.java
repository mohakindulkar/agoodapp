package io.gametuner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity implements Boost.Log {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private LinearLayout root;
    private TextView status, logView;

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
        Shizuku.addRequestPermissionResultListener(permListener);
        Shizuku.addBinderReceivedListenerSticky(binderListener);
        build();
    }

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
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView header(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(17);
        t.setTextColor(0xFF4FC3F7);
        t.setPadding(0, dp(18), 0, dp(4));
        root.addView(t);
        return t;
    }

    private TextView note(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12);
        t.setTextColor(Color.GRAY);
        root.addView(t);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setAllCaps(false);
        btn.setOnClickListener(l);
        root.addView(btn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return btn;
    }

    private void build() {
        ScrollView sv = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        sv.addView(root);
        setContentView(sv);

        TextView title = new TextView(this);
        title.setText("STAGE ZTUNE");
        title.setTextSize(26);
        root.addView(title);

        status = new TextView(this);
        status.setPadding(0, dp(6), 0, dp(6));
        root.addView(status);
        button("Connect Shizuku", new View.OnClickListener() {
            public void onClick(View v) {
                if (!Sh.binderAlive()) { log("Start Shizuku first."); return; }
                if (Sh.ready()) { log("Already connected."); return; }
                Shizuku.requestPermission(7);
            }
        });

        // --- Game
        header("Game");
        final EditText pkg = new EditText(this);
        pkg.setSingleLine(true);
        pkg.setText(prefs.game());
        pkg.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { prefs.game(e.toString()); }
        });
        root.addView(pkg);
        note("CODM Global = " + Prefs.DEFAULT_GAME);

        // --- Downscale
        header("Render resolution");
        final TextView scaleLbl = new TextView(this);
        root.addView(scaleLbl);
        SeekBar scale = new SeekBar(this);
        scale.setMax(14); // 30..100 step 5
        scale.setProgress((prefs.scale() - 30) / 5);
        scaleLbl.setText(scaleText(prefs.scale()));
        scale.setOnSeekBarChangeListener(new SeekAdapter() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                prefs.scale(30 + p * 5);
                scaleLbl.setText(scaleText(prefs.scale()));
            }
        });
        root.addView(scale);
        note("Uses Android's Game Mode downscale (same as TMPAD). Applied when the game starts.");

        // --- Cleaner
        header("Close background apps");
        CheckBox clean = new CheckBox(this);
        clean.setText("Close running apps before launching");
        clean.setChecked(prefs.clean());
        clean.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton c, boolean v) { prefs.clean(v); }
        });
        root.addView(clean);
        button("Edit whitelist (apps to keep)", new View.OnClickListener() {
            public void onClick(View v) { editWhitelist(); }
        });
        note("Shizuku, your keyboard, launcher and the game are always kept.");

        // --- Cache
        header("Storage");
        button("App cache cleaner", new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, CacheActivity.class)); }
        });

        // --- FPS
        header("FPS meter");
        CheckBox fps = new CheckBox(this);
        fps.setText("Show FPS overlay while playing (drag it to move)");
        fps.setChecked(prefs.fps());
        fps.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton c, boolean v) { prefs.fps(v); }
        });
        root.addView(fps);

        // --- Wide
        header("Wide (stretched) game");
        CheckBox wide = new CheckBox(this);
        wide.setText("Stretch the game sideways while it is on screen");
        wide.setChecked(prefs.wide());
        wide.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton c, boolean v) { prefs.wide(v); }
        });
        root.addView(wide);
        final TextView stLbl = new TextView(this);
        stLbl.setText("Stretch amount: " + prefs.stretch() + "%");
        root.addView(stLbl);
        SeekBar st = new SeekBar(this);
        st.setMax(22); // 3..25
        st.setProgress(Math.min(22, Math.max(0, prefs.stretch() - 3)));
        st.setOnSeekBarChangeListener(new SeekAdapter() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                prefs.stretch(p + 3);
                stLbl.setText("Stretch amount: " + prefs.stretch() + "%");
            }
        });
        root.addView(st);
        note("Only active while the game is on screen. Go home or switch apps and the normal screen comes back, so "
                + "gestures work there. In game, edge back-swipes don't work while stretched, so use the ◀ BACK "
                + "chip on the overlay or tap WIDE to turn the stretch off for a moment. "
                + "If the screen ever stays odd, tap 'Restore screen' or run 'wm size reset' in aShell.");

        // --- Actions
        header("Go");
        Button go = button("BOOST & LAUNCH", new View.OnClickListener() {
            public void onClick(View v) { boostAndLaunch(); }
        });
        go.setTextSize(18);
        button("Apply downscale only", new View.OnClickListener() {
            public void onClick(View v) { bg(new Runnable() { public void run() { Boost.applyScale(MainActivity.this, MainActivity.this); } }); }
        });
        button("Close background apps now", new View.OnClickListener() {
            public void onClick(View v) { bg(new Runnable() { public void run() { Boost.cleanApps(MainActivity.this, MainActivity.this); } }); }
        });
        button("Reset game settings (remove downscale)", new View.OnClickListener() {
            public void onClick(View v) { bg(new Runnable() { public void run() { Boost.resetScale(MainActivity.this, MainActivity.this); } }); }
        });
        button("Restore screen (undo stretch)", new View.OnClickListener() {
            public void onClick(View v) {
                stopService(new Intent(MainActivity.this, GameService.class));
                bg(new Runnable() { public void run() { Boost.restoreSize(MainActivity.this, MainActivity.this); } });
            }
        });
        button("FPS diagnostics", new View.OnClickListener() {
            public void onClick(View v) {
                String d = prefs.fpsDiag();
                log(d.isEmpty() ? "No FPS problem recorded yet. If the overlay shows FPS --, wait about 10 s in game, "
                        + "then come back here." : d);
            }
        });
        button("Show current game-mode config", new View.OnClickListener() {
            public void onClick(View v) {
                bg(new Runnable() { public void run() {
                    log(Sh.run("cmd game list-configs " + Sh.q(prefs.game())));
                    log(Sh.run("wm size"));
                } });
            }
        });

        header("Log");
        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setTextIsSelectable(true);
        root.addView(logView);
    }

    private static String scaleText(int s) {
        return s >= 100 ? "Downscale: off (100%)" : "Render scale: " + s + "%";
    }

    private void refreshStatus() {
        ui.post(new Runnable() {
            public void run() {
                if (status == null) return;
                if (Sh.ready()) { status.setText("Shizuku: connected ✓"); status.setTextColor(0xFF66BB6A); }
                else if (Sh.binderAlive()) { status.setText("Shizuku: running, tap Connect to allow"); status.setTextColor(0xFFFFCA28); }
                else { status.setText("Shizuku: not running, start it first"); status.setTextColor(0xFFEF5350); }
            }
        });
    }

    private void boostAndLaunch() {
        if (!Sh.ready()) { log("Shizuku is not connected."); return; }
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

    private void editWhitelist() {
        bg(new Runnable() {
            public void run() {
                final PackageManager pm = getPackageManager();
                final List<ApplicationInfo> apps = new ArrayList<ApplicationInfo>();
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && !ai.packageName.equals(getPackageName()))
                        apps.add(ai);
                }
                final List<String> labels = new ArrayList<String>();
                Collections.sort(apps, new Comparator<ApplicationInfo>() {
                    public int compare(ApplicationInfo a, ApplicationInfo b) {
                        return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(String.valueOf(b.loadLabel(pm)));
                    }
                });
                for (ApplicationInfo ai : apps) labels.add(ai.loadLabel(pm) + "\n" + ai.packageName);
                ui.post(new Runnable() {
                    public void run() {
                        final Set<String> wl = prefs.whitelist();
                        final boolean[] checked = new boolean[apps.size()];
                        for (int i = 0; i < apps.size(); i++) checked[i] = wl.contains(apps.get(i).packageName);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("Keep these apps running")
                                .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                                        new DialogInterface.OnMultiChoiceClickListener() {
                                            public void onClick(DialogInterface d, int w, boolean c) {
                                                if (c) wl.add(apps.get(w).packageName); else wl.remove(apps.get(w).packageName);
                                            }
                                        })
                                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d, int w) { prefs.whitelist(wl); log("Whitelist: " + wl.size() + " apps"); }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                });
            }
        });
    }

    private void bg(Runnable r) { new Thread(r).start(); }

    @Override
    public void log(final String s) {
        ui.post(new Runnable() {
            public void run() { if (logView != null) logView.append(s + "\n"); }
        });
    }

    private abstract static class SeekAdapter implements SeekBar.OnSeekBarChangeListener {
        public void onStartTrackingTouch(SeekBar s) {}
        public void onStopTrackingTouch(SeekBar s) {}
    }
}
