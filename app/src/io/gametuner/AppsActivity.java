package io.gametuner;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Per-app choice: Keep (never closed), Close (closed once, default), Block (kept closed all session). */
public class AppsActivity extends Activity {
    private static final int KEEP = 0, CLOSE = 1, BLOCK = 2;
    private static final String[] NAMES = {"Keep", "Close", "Block"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui u;
    private Prefs prefs;
    private Set<String> keep, block;
    private final List<App> all = new ArrayList<App>();
    private final List<App> shown = new ArrayList<App>();
    private Adapter adapter;
    private TextView counts;

    private static final class App {
        String pkg, label;
        Drawable icon;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = new Ui(this);
        u.window(this);
        prefs = new Prefs(this);
        keep = prefs.whitelist();
        block = prefs.blacklist();

        LinearLayout root = u.column();
        root.setPadding(u.dp(16), u.dp(24), u.dp(16), 0);

        TextView title = u.text("Manage apps", 32, u.onSurface, true);
        title.setPadding(u.dp(4), 0, 0, u.dp(4));
        root.addView(title);
        counts = u.text("", 13, u.onSurfaceVariant, false);
        counts.setPadding(u.dp(4), 0, 0, u.dp(10));
        root.addView(counts);

        LinearLayout legend = u.column();
        legend.setBackground(u.round(u.surfaceContainer, 20));
        legend.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(12));
        legend.addView(u.text("Keep: never closed\nClose: closed once before playing (default)\n"
                + "Block: closed, and kept closed for the whole session", 12.5f, u.onSurfaceVariant, false));
        root.addView(legend);

        EditText search = new EditText(this);
        search.setHint("Search apps");
        search.setHintTextColor(u.onSurfaceVariant);
        search.setTextColor(u.onSurface);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setBackground(u.round(u.surfaceContainerHigh, 100));
        search.setPadding(u.dp(20), u.dp(14), u.dp(20), u.dp(14));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = u.dp(12);
        slp.bottomMargin = u.dp(8);
        root.addView(search, slp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { filter(e.toString()); }
        });

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        updateCounts();
        load();
    }

    private void load() {
        counts.setText("Loading apps…");
        new Thread(new Runnable() {
            public void run() {
                PackageManager pm = getPackageManager();
                String game = prefs.game();
                final List<App> apps = new ArrayList<App>();
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                    if (ai.packageName.equals(getPackageName()) || ai.packageName.equals(game)
                            || ai.packageName.equals("moe.shizuku.privileged.api")) continue;
                    App a = new App();
                    a.pkg = ai.packageName;
                    a.label = String.valueOf(ai.loadLabel(pm));
                    a.icon = ai.loadIcon(pm);
                    apps.add(a);
                }
                Collections.sort(apps, new Comparator<App>() {
                    public int compare(App x, App y) { return x.label.compareToIgnoreCase(y.label); }
                });
                ui.post(new Runnable() {
                    public void run() {
                        all.clear();
                        all.addAll(apps);
                        filter("");
                        updateCounts();
                    }
                });
            }
        }).start();
    }

    private void filter(String q) {
        q = q.toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for (App a : all) {
            if (q.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(q) || a.pkg.contains(q)) shown.add(a);
        }
        adapter.notifyDataSetChanged();
    }

    private int stateOf(String pkg) {
        return keep.contains(pkg) ? KEEP : block.contains(pkg) ? BLOCK : CLOSE;
    }

    private void setState(String pkg, int s) {
        keep.remove(pkg);
        block.remove(pkg);
        if (s == KEEP) keep.add(pkg);
        if (s == BLOCK) block.add(pkg);
        prefs.whitelist(keep);
        prefs.blacklist(block);
        updateCounts();
    }

    private void updateCounts() {
        counts.setText(keep.size() + " kept · " + block.size() + " blocked · the rest close once");
    }

    // ---------------- list ----------------

    private final class Holder {
        ImageView icon;
        TextView label, pkg;
        TextView[] seg = new TextView[3];
        GradientDrawable[] segBg = new GradientDrawable[3];
        App app;
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            final Holder h;
            if (v == null) {
                h = new Holder();
                LinearLayout row = u.row();
                row.setPadding(u.dp(12), u.dp(10), u.dp(10), u.dp(10));
                row.setBackground(u.round(u.surfaceContainer, 20));
                h.icon = new ImageView(AppsActivity.this);
                row.addView(h.icon, new LinearLayout.LayoutParams(u.dp(40), u.dp(40)));
                LinearLayout t = u.column();
                t.setPadding(u.dp(12), 0, u.dp(8), 0);
                h.label = u.text("", 15, u.onSurface, false);
                h.label.setSingleLine(true);
                h.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.pkg = u.text("", 11, u.onSurfaceVariant, false);
                h.pkg.setSingleLine(true);
                h.pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.addView(h.label);
                t.addView(h.pkg);
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout seg = u.row();
                for (int k = 0; k < 3; k++) {
                    final int state = k;
                    TextView s = u.text(NAMES[k], 12.5f, u.onSurface, true);
                    s.setGravity(Gravity.CENTER);
                    GradientDrawable g = new GradientDrawable();
                    float big = u.dp(100), small = u.dp(6);
                    float l = k == 0 ? big : small, r = k == 2 ? big : small;
                    g.setCornerRadii(new float[]{l, l, r, r, r, r, l, l});
                    s.setBackground(g);
                    h.seg[k] = s;
                    h.segBg[k] = g;
                    s.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View view) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            int before = stateOf(h.app.pkg);
                            setState(h.app.pkg, state);
                            paint(h, before, true);
                            view.setScaleX(0.88f); view.setScaleY(0.88f);
                            view.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(Ui.SPRING).start();
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(54), u.dp(36));
                    if (k > 0) lp.leftMargin = u.dp(2);
                    seg.addView(s, lp);
                }
                row.addView(seg);

                LinearLayout wrap = u.column();
                wrap.setPadding(0, u.dp(3), 0, u.dp(3));
                wrap.addView(row);
                v = wrap;
                v.setTag(h);
            } else {
                h = (Holder) v.getTag();
            }
            h.app = shown.get(i);
            h.icon.setImageDrawable(h.app.icon);
            h.label.setText(h.app.label);
            h.pkg.setText(h.app.pkg);
            paint(h, -1, false);
            return v;
        }
    }

    private void paint(Holder h, int before, boolean animate) {
        int s = stateOf(h.app.pkg);
        for (int k = 0; k < 3; k++) {
            int bg, fg;
            if (k != s) { bg = u.surfaceContainerHighest; fg = u.onSurfaceVariant; }
            else if (k == BLOCK) { bg = u.tertiaryContainer; fg = u.onTertiaryContainer; }
            else if (k == KEEP) { bg = u.primary; fg = u.onPrimary; }
            else { bg = u.secondaryContainer; fg = u.onSecondaryContainer; }
            h.seg[k].setTextColor(fg);
            h.seg[k].setText((k == s ? "✓ " : "") + NAMES[k]);
            h.seg[k].setTextSize(k == s ? 11.5f : 12.5f);
            if (animate && (k == s || k == before)) {
                int from = k == before ? currentColor(h.segBg[k], u.surfaceContainerHighest) : u.surfaceContainerHighest;
                Ui.animateColor(h.seg[k], h.segBg[k], from, bg, 220);
            } else {
                h.segBg[k].setColor(bg);
            }
            h.seg[k].setTag(bg);
        }
    }

    private static int currentColor(GradientDrawable g, int fallback) {
        android.content.res.ColorStateList c = g.getColor();
        return c == null ? fallback : c.getDefaultColor();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.zt_back_in, R.anim.zt_back_out);
    }
}
