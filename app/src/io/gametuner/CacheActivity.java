package io.gametuner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.DialogInterface;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.StatFs;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real cache cleaner. Sizes come from Android's StorageStatsManager (the same numbers as
 * Settings > Apps > Storage). Clearing uses "pm clear --cache-only" per app, or the system's
 * own "pm trim-caches" for everything. After clearing it scans again and reports the space
 * that was actually freed.
 */
public class CacheActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView summary;
    private TextView scanBtn, clearBtn, trimBtn;
    private boolean includeSystem = true;
    private final List<Item> items = new ArrayList<Item>();

    private static final class Item {
        String pkg, label;
        long cache;
        boolean system, checked;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = new Ui(this);
        u.window(this);
        LinearLayout root = u.column();
        root.setPadding(u.dp(16), u.dp(24), u.dp(16), u.dp(8));

        TextView title = u.text("Cache cleaner", 32, u.onSurface, true);
        title.setPadding(u.dp(4), 0, 0, u.dp(10));
        root.addView(title);

        LinearLayout top = u.column();
        top.setBackground(u.round(u.primaryContainer, 28));
        top.setPadding(u.dp(20), u.dp(18), u.dp(20), u.dp(18));
        summary = u.text("Scanning…", 15, u.onPrimaryContainer, true);
        top.addView(summary);
        LinearLayout row = u.row();
        scanBtn = btn(row, "Scan", Ui.OUTLINED);
        clearBtn = btn(row, "Clear selected", Ui.FILLED);
        top.addView(row);
        trimBtn = u.button(top, "Clear ALL (system trim)", Ui.TONAL, noop);
        root.addView(top);

        LinearLayout opts = u.column();
        opts.setPadding(u.dp(8), u.dp(4), u.dp(8), 0);
        u.switchRow(opts, "Include system apps", null, true, new M3Switch.Listener() {
            public void onChange(boolean on) { includeSystem = on; render(); }
        });
        u.note(opts, "Cache is temporary data apps rebuild when needed. Clearing it deletes no logins or app "
                + "data. It frees storage but won't speed up the phone, and apps refill it over time. The game is "
                + "unticked by default, because clearing its cache can cause stutter in the first match.");
        root.addView(opts);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        scanBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { scan(null); } });
        clearBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { clearSelected(); } });
        trimBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { confirmTrim(); } });
        scan(null);
    }

    private Ui u;
    private final View.OnClickListener noop = new View.OnClickListener() { public void onClick(View v) {} };

    private TextView btn(LinearLayout row, String s, int style) {
        TextView b = u.button(null, s, style, noop);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, u.dp(52), 1f);
        lp.topMargin = u.dp(12);
        if (row.getChildCount() > 0) lp.leftMargin = u.dp(8);
        row.addView(b, lp);
        return b;
    }

    private void busy(final boolean on, final String msg) {
        ui.post(new Runnable() {
            public void run() {
                scanBtn.setEnabled(!on); clearBtn.setEnabled(!on); trimBtn.setEnabled(!on);
                float a = on ? 0.5f : 1f;
                scanBtn.setAlpha(a); clearBtn.setAlpha(a); trimBtn.setAlpha(a);
                if (msg != null) summary.setText(msg);
            }
        });
    }

    private String fmt(long b) { return Formatter.formatShortFileSize(this, b); }

    private long freeBytes() {
        StatFs s = new StatFs(Environment.getDataDirectory().getPath());
        return s.getAvailableBytes();
    }

    // ---------------- scan ----------------

    /** Scans every app (or only {@code only}), then runs {@code after} on the UI thread. */
    private void scan(final Runnable after) {
        busy(true, "Scanning…");
        new Thread(new Runnable() {
            public void run() {
                if (Sh.ready()) Boost.selfGrant(CacheActivity.this);   // usage access for StorageStats
                final Map<String, Boolean> prevChecked = new HashMap<String, Boolean>();
                for (Item i : items) prevChecked.put(i.pkg, i.checked);
                PackageManager pm = getPackageManager();
                StorageStatsManager ssm = (StorageStatsManager) getSystemService(STORAGE_STATS_SERVICE);
                String game = new Prefs(CacheActivity.this).game();
                List<Item> found = new ArrayList<Item>();
                boolean denied = false;
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    try {
                        StorageStats st = ssm.queryStatsForPackage(ai.storageUuid, ai.packageName, Process.myUserHandle());
                        Item it = new Item();
                        it.pkg = ai.packageName;
                        it.label = String.valueOf(ai.loadLabel(pm));
                        it.cache = st.getCacheBytes();
                        it.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        Boolean was = prevChecked.get(it.pkg);
                        it.checked = was != null ? was : !it.pkg.equals(game);
                        found.add(it);
                    } catch (SecurityException e) {
                        denied = true;
                        break;
                    } catch (Throwable ignored) { }
                }
                Collections.sort(found, new Comparator<Item>() {
                    public int compare(Item a, Item b) { return Long.compare(b.cache, a.cache); }
                });
                final boolean noAccess = denied;
                final List<Item> result = found;
                ui.post(new Runnable() {
                    public void run() {
                        items.clear();
                        items.addAll(result);
                        busy(false, null);
                        if (noAccess) {
                            summary.setText("No usage access. Connect Shizuku in STAGE Z-Tune first (it grants it "
                                    + "automatically) or allow it in Settings > Usage access.");
                        }
                        render();
                        if (after != null) after.run();
                    }
                });
            }
        }).start();
    }

    private void render() {
        list.removeAllViews();
        long total = 0, selected = 0;
        int shown = 0;
        for (final Item it : items) {
            if (it.system && !includeSystem) continue;
            if (it.cache < 64 * 1024) continue;
            total += it.cache;
            if (it.checked) selected += it.cache;
            shown++;
            CheckBox cb = new CheckBox(this);
            cb.setText(fmt(it.cache) + "   " + it.label + (it.system ? "  · system" : ""));
            cb.setTextColor(u.onSurface);
            cb.setTextSize(14.5f);
            cb.setButtonTintList(android.content.res.ColorStateList.valueOf(u.primary));
            cb.setBackground(u.round(u.surfaceContainer, 18));
            cb.setPadding(u.dp(8), u.dp(12), u.dp(12), u.dp(12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = u.dp(6);
            cb.setLayoutParams(clp);
            cb.setChecked(it.checked);
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton c, boolean v) { it.checked = v; updateSummary(); }
            });
            list.addView(cb);
        }
        if (!items.isEmpty()) {
            summary.setText(shown + " apps with cache, total " + fmt(total) + ". Selected: " + fmt(selected)
                    + ". Free space: " + fmt(freeBytes()));
        }
    }

    private void updateSummary() {
        long total = 0, selected = 0;
        for (Item it : items) {
            if ((it.system && !includeSystem) || it.cache < 64 * 1024) continue;
            total += it.cache;
            if (it.checked) selected += it.cache;
        }
        summary.setText("Total " + fmt(total) + ". Selected: " + fmt(selected) + ". Free space: " + fmt(freeBytes()));
    }

    // ---------------- clear ----------------

    private void clearSelected() {
        if (!Sh.ready()) { summary.setText("Shizuku is not connected."); return; }
        final List<String> pkgs = new ArrayList<String>();
        long before = 0;
        for (Item it : items) {
            if ((it.system && !includeSystem) || it.cache < 64 * 1024 || !it.checked) continue;
            pkgs.add(it.pkg);
            before += it.cache;
        }
        if (pkgs.isEmpty()) { summary.setText("Nothing selected."); return; }
        final long cacheBefore = before;
        final long freeBefore = freeBytes();
        busy(true, "Clearing " + pkgs.size() + " apps…");
        new Thread(new Runnable() {
            public void run() {
                // Check the device supports per-app cache clearing (Android 14+).
                String probe = Sh.run("pm clear --cache-only " + Sh.q(pkgs.get(0)));
                if (!probe.contains("Success")) {
                    busy(false, "This phone's 'pm' doesn't support per-app cache clearing (" + probe
                            + "). Use 'Clear ALL' instead.");
                    return;
                }
                StringBuilder cmd = new StringBuilder();
                for (int i = 1; i < pkgs.size(); i++) {
                    cmd.append("pm clear --cache-only ").append(Sh.q(pkgs.get(i))).append(" >/dev/null 2>&1;");
                }
                if (cmd.length() > 0) Sh.run(cmd.toString());
                report(cacheBefore, freeBefore, pkgs);
            }
        }).start();
    }

    private void confirmTrim() {
        if (!Sh.ready()) { summary.setText("Shizuku is not connected."); return; }
        new AlertDialog.Builder(this)
                .setTitle("Clear ALL app caches?")
                .setMessage("Uses Android's own cache trim for every app, including the game. "
                        + "No app data or logins are deleted.")
                .setPositiveButton("Clear all", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { trimAll(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void trimAll() {
        long before = 0;
        for (Item it : items) before += it.cache;
        final long cacheBefore = before;
        final long freeBefore = freeBytes();
        busy(true, "Asking Android to trim all caches…");
        new Thread(new Runnable() {
            public void run() {
                String out = Sh.run("pm trim-caches 4096G");
                android.util.Log.i("STAGE-ZTUNE", "trim-caches: " + out);
                report(cacheBefore, freeBefore, null);
            }
        }).start();
    }

    /** Rescans and shows what was really freed. pkgs == null means all apps. */
    private void report(final long cacheBefore, final long freeBefore, final List<String> pkgs) {
        ui.post(new Runnable() {
            public void run() {
                scan(new Runnable() {
                    public void run() {
                        long after = 0;
                        for (Item it : items) {
                            if (pkgs == null || pkgs.contains(it.pkg)) after += it.cache;
                        }
                        long freed = Math.max(0, cacheBefore - after);
                        long gained = freeBytes() - freeBefore;
                        summary.setText("Done. App caches went from " + fmt(cacheBefore) + " to " + fmt(after)
                                + " (freed " + fmt(freed) + "). Free storage changed by "
                                + (gained >= 0 ? "+" : "") + fmt(gained) + ". Free now: " + fmt(freeBytes()));
                    }
                });
            }
        });
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.zt_back_in, R.anim.zt_back_out);
    }
}
