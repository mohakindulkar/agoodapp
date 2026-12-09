package io.gametuner;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.DialogInterface;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.StatFs;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real cache cleaner. Sizes come from StorageStatsManager (same numbers as Settings > Apps).
 * Clears per app with "pm clear --cache-only", or everything with the system's own
 * "pm trim-caches", then measures again and shows what was actually freed.
 */
public class CacheActivity extends Activity {
    private static final long MIN = 64 * 1024;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui u;
    private RingView ring;
    private TextView big, caption, selectedLine, clearBtn, rescanBtn, allBtn, sysChip;
    private LinearLayout list;
    private boolean includeSystem = true, busy;
    private final List<Item> items = new ArrayList<Item>();

    private static final class Item {
        String pkg, label;
        Drawable icon;
        long cache;
        boolean system, checked;
        View row;
        TextView size;
        CheckDot dot;
    }

    // ======================= layout =======================

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = new Ui(this);
        u.window(this);

        LinearLayout root = u.column();
        root.setPadding(u.dp(16), u.dp(28), u.dp(16), 0);
        setContentView(root);

        TextView title = u.text("Cache cleaner", 30, u.onSurface, true);
        title.setPadding(u.dp(6), 0, 0, u.dp(12));
        root.addView(title);

        // ---- summary card: wavy ring + numbers
        LinearLayout card = u.row();
        card.setBackground(u.round(u.primaryContainer, 32));
        card.setPadding(u.dp(18), u.dp(18), u.dp(20), u.dp(18));
        FrameLayout ringBox = new FrameLayout(this);
        ring = new RingView(this, u);
        ringBox.addView(ring, new FrameLayout.LayoutParams(u.dp(84), u.dp(84)));
        IconView mid = new IconView(this, IconView.CLEAN, u.onPrimaryContainer);
        ringBox.addView(mid, new FrameLayout.LayoutParams(u.dp(30), u.dp(30), Gravity.CENTER));
        card.addView(ringBox, new LinearLayout.LayoutParams(u.dp(84), u.dp(84)));
        LinearLayout nums = u.column();
        nums.setPadding(u.dp(18), 0, 0, 0);
        big = u.text("–", 34, u.onPrimaryContainer, true);
        caption = u.text("Scanning…", 13, Ui.alpha(u.onPrimaryContainer, 0.8f), false);
        selectedLine = u.text("", 13, u.onPrimaryContainer, false);
        selectedLine.setPadding(0, u.dp(4), 0, 0);
        nums.addView(big);
        nums.addView(caption);
        nums.addView(selectedLine);
        card.addView(nums, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(card);

        // ---- actions: one primary, two secondary (all the same height, nothing clipped)
        clearBtn = u.button(null, "Clear selected", Ui.FILLED, new View.OnClickListener() {
            public void onClick(View v) { clearSelected(); }
        });
        LinearLayout.LayoutParams cbl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(56));
        cbl.topMargin = u.dp(14);
        root.addView(clearBtn, cbl);

        rescanBtn = u.button(null, "Rescan", Ui.TONAL, new View.OnClickListener() {
            public void onClick(View v) { scan(); }
        });
        allBtn = u.button(null, "Clear all apps", Ui.OUTLINED, new View.OnClickListener() {
            public void onClick(View v) { confirmTrim(); }
        });
        for (TextView t : new TextView[]{rescanBtn, allBtn}) t.setMinHeight(u.dp(48));
        LinearLayout two = u.grid(2, 10, rescanBtn, allBtn);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = u.dp(10);
        root.addView(two, tl);

        // ---- filter chips
        LinearLayout chips = u.row();
        chips.setPadding(0, u.dp(14), 0, u.dp(6));
        sysChip = chip(chips, "✓ System apps", new View.OnClickListener() {
            public void onClick(View v) {
                includeSystem = !includeSystem;
                paintSysChip();
                render(true);
            }
        });
        paintSysChip();
        chip(chips, "Select all", new View.OnClickListener() {
            public void onClick(View v) { selectAll(true); }
        });
        chip(chips, "None", new View.OnClickListener() {
            public void onClick(View v) { selectAll(false); }
        });
        root.addView(chips);

        TextView info = u.text("Never deletes logins or app data. The game is unticked by default.", 12, u.onSurfaceVariant, false);
        info.setPadding(u.dp(6), 0, 0, u.dp(6));
        root.addView(info);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        list = u.column();
        list.setPadding(0, 0, 0, u.dp(24));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        u.enter(card, 0);
        u.enter(clearBtn, 1);
        u.enter(two, 2);
        u.enter(chips, 3);
        scan();
    }

    private TextView chip(LinearLayout parent, String s, View.OnClickListener l) {
        TextView t = u.text(s, 13, u.onSurfaceVariant, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(u.dp(14), u.dp(8), u.dp(14), u.dp(8));
        android.graphics.drawable.GradientDrawable g = u.round(0, 10);
        g.setStroke(u.dp(1), u.outline);
        t.setBackground(g);
        t.setOnClickListener(l);
        Ui.press(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 0) lp.leftMargin = u.dp(8);
        parent.addView(t, lp);
        return t;
    }

    private void paintSysChip() {
        android.graphics.drawable.GradientDrawable g = u.round(includeSystem ? u.secondaryContainer : 0, 10);
        if (!includeSystem) g.setStroke(u.dp(1), u.outline);
        sysChip.setBackground(g);
        sysChip.setText(includeSystem ? "✓ System apps" : "System apps");
        sysChip.setTextColor(includeSystem ? u.onSecondaryContainer : u.onSurfaceVariant);
    }

    private void setBusy(boolean b) {
        busy = b;
        for (TextView t : new TextView[]{clearBtn, rescanBtn, allBtn}) {
            t.setEnabled(!b);
            t.animate().alpha(b ? 0.45f : 1f).setDuration(200).start();
        }
    }

    private String fmt(long b) { return Formatter.formatShortFileSize(this, Math.max(0, b)); }

    private long freeBytes() { return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes(); }

    private boolean visible(Item it) { return it.cache >= MIN && (includeSystem || !it.system); }

    // ======================= scan =======================

    private void scan() {
        if (busy) return;
        setBusy(true);
        ring.spin();
        caption.setText("Scanning…");
        selectedLine.setText("");
        new Thread(new Runnable() {
            public void run() {
                if (Sh.ready()) Boost.selfGrant(CacheActivity.this);
                final Map<String, Boolean> prev = new HashMap<String, Boolean>();
                for (Item i : items) prev.put(i.pkg, i.checked);
                PackageManager pm = getPackageManager();
                StorageStatsManager ssm = (StorageStatsManager) getSystemService(STORAGE_STATS_SERVICE);
                String game = new Prefs(CacheActivity.this).game();
                List<ApplicationInfo> apps = pm.getInstalledApplications(0);
                final List<Item> found = new ArrayList<Item>();
                long total = 0;
                boolean denied = false;
                for (int n = 0; n < apps.size(); n++) {
                    ApplicationInfo ai = apps.get(n);
                    try {
                        StorageStats st = ssm.queryStatsForPackage(ai.storageUuid, ai.packageName, Process.myUserHandle());
                        Item it = new Item();
                        it.pkg = ai.packageName;
                        it.cache = st.getCacheBytes();
                        it.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        if (it.cache >= MIN) {
                            it.label = String.valueOf(ai.loadLabel(pm));
                            it.icon = ai.loadIcon(pm);
                            total += it.cache;
                        }
                        Boolean was = prev.get(it.pkg);
                        it.checked = was != null ? was : !it.pkg.equals(game);
                        found.add(it);
                    } catch (SecurityException e) {
                        denied = true;
                        break;
                    } catch (Throwable ignored) { }
                    if (n % 6 == 0) {
                        final int done = n + 1, all = apps.size();
                        final long t = total;
                        ui.post(new Runnable() { public void run() {
                            big.setText(fmt(t));
                            caption.setText("Scanning " + done + " of " + all + " apps");
                        } });
                    }
                }
                Collections.sort(found, new Comparator<Item>() {
                    public int compare(Item a, Item b) { return Long.compare(b.cache, a.cache); }
                });
                final boolean noAccess = denied;
                ui.post(new Runnable() {
                    public void run() {
                        items.clear();
                        items.addAll(found);
                        setBusy(false);
                        if (noAccess) {
                            ring.rest(false);
                            big.setText("No access");
                            caption.setText("Connect Shizuku in STAGE Z-Tune first");
                            return;
                        }
                        render(true);
                    }
                });
            }
        }).start();
    }

    // ======================= list =======================

    private void render(boolean cascade) {
        list.removeAllViews();
        int shown = 0;
        for (final Item it : items) {
            if (!visible(it)) { it.row = null; continue; }
            View row = buildRow(it);
            list.addView(row);
            if (cascade && shown < 14) u.enter(row, shown);
            shown++;
        }
        updateSummary(false);
    }

    private View buildRow(final Item it) {
        LinearLayout row = u.row();
        row.setPadding(u.dp(12), u.dp(10), u.dp(14), u.dp(10));
        row.setBackground(u.ripple(u.surfaceContainer, 20, u.onSurface));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(it.icon);
        row.addView(icon, new LinearLayout.LayoutParams(u.dp(36), u.dp(36)));
        LinearLayout texts = u.column();
        texts.setPadding(u.dp(12), 0, u.dp(8), 0);
        TextView name = u.text(it.label == null ? it.pkg : it.label, 15, u.onSurface, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        if (it.system) texts.addView(u.text("System", 11.5f, u.onSurfaceVariant, false));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        it.size = u.text(fmt(it.cache), 14, u.primary, true);
        it.size.setPadding(0, 0, u.dp(12), 0);
        row.addView(it.size);
        it.dot = new CheckDot(this, u);
        it.dot.set(it.checked, false);
        row.addView(it.dot, new LinearLayout.LayoutParams(u.dp(26), u.dp(26)));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (busy) return;
                it.checked = !it.checked;
                it.dot.set(it.checked, true);
                u.buzz(v, android.view.HapticFeedbackConstants.CLOCK_TICK);
                updateSummary(true);
            }
        });
        LinearLayout wrap = u.column();
        wrap.setPadding(0, u.dp(3), 0, u.dp(3));
        wrap.addView(row);
        it.row = wrap;
        return wrap;
    }

    private void selectAll(boolean on) {
        if (busy) return;
        for (Item it : items) {
            if (!visible(it)) continue;
            it.checked = on;
            if (it.dot != null) it.dot.set(on, true);
        }
        updateSummary(true);
    }

    private long lastSel = -1;

    private void updateSummary(boolean animate) {
        long total = 0, sel = 0;
        int apps = 0;
        for (Item it : items) {
            if (!visible(it)) continue;
            total += it.cache;
            apps++;
            if (it.checked) sel += it.cache;
        }
        big.setText(fmt(total));
        caption.setText("cache in " + apps + " apps · " + fmt(freeBytes()) + " free");
        if (animate && lastSel >= 0) countBytes(selectedLine, lastSel, sel, "Selected ", 350);
        else selectedLine.setText("Selected " + fmt(sel));
        lastSel = sel;
        clearBtn.setText(sel > 0 ? "Clear selected · " + fmt(sel) : "Clear selected");
        ring.value(total > 0 ? sel / (float) total : 0f);
    }

    private void countBytes(final TextView tv, long from, long to, final String prefix, long ms) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(ms);
        a.setInterpolator(Ui.EMPHASIZED);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) { tv.setText(prefix + fmt((long) (float) (Float) va.getAnimatedValue())); }
        });
        a.start();
    }

    // ======================= clear =======================

    private void clearSelected() {
        if (busy) return;
        if (!Sh.ready()) { caption.setText("Shizuku is not connected"); return; }
        final List<Item> todo = new ArrayList<Item>();
        for (Item it : items) if (visible(it) && it.checked) todo.add(it);
        if (todo.isEmpty()) { caption.setText("Nothing selected"); return; }
        setBusy(true);
        ring.progress(0f);
        final long before = totalVisible(), freeBefore = freeBytes();
        caption.setText("Clearing 0 of " + todo.size());
        new Thread(new Runnable() {
            public void run() {
                StringBuilder cmd = new StringBuilder();
                for (Item it : todo) {
                    cmd.append("r=$(timeout 8 pm clear --cache-only ").append(Sh.q(it.pkg)).append(" 2>&1); echo \"D ")
                       .append(it.pkg).append(" $r\";");
                }
                boolean unsupported = false;
                try {
                    java.lang.Process p = Sh.spawn(cmd.toString());
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line;
                    int done = 0;
                    while ((line = r.readLine()) != null) {
                        if (!line.startsWith("D ")) continue;
                        done++;
                        if (done == 1 && !line.contains("Success")) { unsupported = true; p.destroy(); break; }
                        String pkg = line.substring(2).split(" ")[0];
                        final Item it = find(pkg);
                        final int d = done;
                        ui.post(new Runnable() { public void run() {
                            ring.progress(d / (float) todo.size());
                            caption.setText("Clearing " + d + " of " + todo.size());
                            if (it != null && it.size != null) countBytes(it.size, it.cache, 0, "", 420);
                        } });
                    }
                    p.waitFor();
                } catch (Throwable t) {
                    unsupported = true;
                }
                if (unsupported) {
                    ui.post(new Runnable() { public void run() {
                        setBusy(false);
                        updateSummary(false);
                        caption.setText("This phone can't clear one app at a time. Use 'Clear all apps'.");
                    } });
                    return;
                }
                remeasure(todo, before, freeBefore);
            }
        }).start();
    }

    private void confirmTrim() {
        if (busy) return;
        if (!Sh.ready()) { caption.setText("Shizuku is not connected"); return; }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Clear every app's cache?")
                .setMessage("Uses Android's own cache trim for all apps, including the game. No logins or app data are deleted.")
                .setPositiveButton("Clear all", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { trimAll(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void trimAll() {
        setBusy(true);
        ring.spin();
        caption.setText("Asking Android to trim all caches…");
        final long before = totalVisible(), freeBefore = freeBytes();
        new Thread(new Runnable() {
            public void run() {
                Sh.run("timeout 30 pm trim-caches 4096G", 35_000);
                remeasure(new ArrayList<Item>(items), before, freeBefore);
            }
        }).start();
    }

    /** Measures again, then animates rows down and removes the ones that are now empty. */
    private void remeasure(final List<Item> which, final long before, final long freeBefore) {
        StorageStatsManager ssm = (StorageStatsManager) getSystemService(STORAGE_STATS_SERVICE);
        PackageManager pm = getPackageManager();
        final Map<Item, Long> after = new HashMap<Item, Long>();
        for (Item it : which) {
            try {
                ApplicationInfo ai = pm.getApplicationInfo(it.pkg, 0);
                after.put(it, ssm.queryStatsForPackage(ai.storageUuid, it.pkg, Process.myUserHandle()).getCacheBytes());
            } catch (Throwable ignored) { }
        }
        ui.post(new Runnable() {
            public void run() {
                int i = 0;
                for (Map.Entry<Item, Long> e : after.entrySet()) {
                    final Item it = e.getKey();
                    long nv = e.getValue();
                    boolean wasVisible = visible(it);
                    long old = it.cache;
                    it.cache = nv;
                    if (it.row == null || !wasVisible) continue;
                    if (it.size != null) countBytes(it.size, old, nv, "", 500);
                    if (nv < MIN) collapse(it.row, 120L + 30L * Math.min(i++, 15));
                }
                long now = totalVisible();
                countBytes(big, before, now, "", 900);
                long freed = Math.max(0, before - now), gained = freeBytes() - freeBefore;
                ring.value(1f);
                caption.setText("Freed " + fmt(freed) + " · storage " + (gained >= 0 ? "+" : "−") + fmt(Math.abs(gained)));
                setBusy(false);
                lastSel = -1;
                long sel = 0;
                for (Item it : items) if (visible(it) && it.checked) sel += it.cache;
                selectedLine.setText("Selected " + fmt(sel));
                clearBtn.setText(sel > 0 ? "Clear selected · " + fmt(sel) : "Clear selected");
            }
        });
    }

    private void collapse(final View v, long delay) {
        final int h = v.getHeight();
        ValueAnimator a = ValueAnimator.ofFloat(1f, 0f);
        a.setStartDelay(delay);
        a.setDuration(420);
        a.setInterpolator(Ui.EMPHASIZED);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) {
                float f = (Float) va.getAnimatedValue();
                v.setAlpha(f);
                v.setTranslationX((1f - f) * u.dp(40));
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                lp.height = Math.max(1, (int) (h * f));
                v.setLayoutParams(lp);
            }
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            public void onAnimationEnd(android.animation.Animator an) {
                ViewGroup p = (ViewGroup) v.getParent();
                if (p != null) p.removeView(v);
            }
        });
        a.start();
    }

    private Item find(String pkg) {
        for (Item it : items) if (it.pkg.equals(pkg)) return it;
        return null;
    }

    private long totalVisible() {
        long t = 0;
        for (Item it : items) if (visible(it)) t += it.cache;
        return t;
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.zt_back_in, R.anim.zt_back_out);
    }

    // ======================= check dot =======================

    /** Round M3-style check: outline when off, filled with a tick when on, springs on change. */
    static final class CheckDot extends View {
        private final Ui u;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path();
        private float f;

        CheckDot(android.content.Context c, Ui u) {
            super(c);
            this.u = u;
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void set(boolean on, boolean animate) {
            if (!animate) { f = on ? 1 : 0; invalidate(); return; }
            ValueAnimator a = ValueAnimator.ofFloat(f, on ? 1 : 0);
            a.setDuration(320);
            a.setInterpolator(Ui.SPRING);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator va) { f = (Float) va.getAnimatedValue(); invalidate(); }
            });
            a.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - u.dp(2);
            float t = Math.max(0, Math.min(1, f));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(u.dp(2));
            p.setColor(Ui.alpha(u.outline, 1 - t));
            c.drawCircle(cx, cy, r, p);
            if (f <= 0.01f) return;
            p.setStyle(Paint.Style.FILL);
            p.setColor(u.primary);
            c.drawCircle(cx, cy, r * Math.max(0, f), p);
            float s = r * 0.5f;
            tick.reset();
            tick.moveTo(cx - s, cy + s * 0.05f);
            tick.lineTo(cx - s * 0.25f, cy + s * 0.75f);
            tick.lineTo(cx + s, cy - s * 0.6f);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(Ui.alpha(u.onPrimary, t));
            c.drawPath(tick, p);
        }
    }
}
