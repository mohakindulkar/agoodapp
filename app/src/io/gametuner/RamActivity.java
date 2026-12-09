package io.gametuner;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * "Free up" RAM: first shows which apps are holding memory, then closes them one by one,
 * each row getting zapped out (CRT-style collapse + sparks) the moment its app is really stopped.
 */
public class RamActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui u;
    private RingView ring;
    private TextView big, caption, sub, doneBtn;
    private LinearLayout list;
    private ScrollView scroll;
    private final List<Item> items = new ArrayList<Item>();
    private long shownFree;

    private static final class Item {
        String pkg, label;
        Drawable icon;
        long bytes;
        FrameLayout wrap;
        View row;
        ZapFx fx;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = new Ui(this);
        u.window(this);

        LinearLayout root = u.column();
        root.setPadding(u.dp(16), u.dp(28), u.dp(16), u.dp(16));
        setContentView(root);

        TextView title = u.text("Free up RAM", 30, u.onSurface, true);
        title.setPadding(u.dp(6), 0, 0, u.dp(12));
        root.addView(title);

        LinearLayout card = u.row();
        card.setBackground(u.round(u.primaryContainer, 32));
        card.setPadding(u.dp(18), u.dp(18), u.dp(20), u.dp(18));
        FrameLayout ringBox = new FrameLayout(this);
        ring = new RingView(this, u);
        ringBox.addView(ring, new FrameLayout.LayoutParams(u.dp(84), u.dp(84)));
        ringBox.addView(new IconView(this, IconView.GAUGE, u.onPrimaryContainer),
                new FrameLayout.LayoutParams(u.dp(30), u.dp(30), Gravity.CENTER));
        card.addView(ringBox, new LinearLayout.LayoutParams(u.dp(84), u.dp(84)));
        LinearLayout nums = u.column();
        nums.setPadding(u.dp(18), 0, 0, 0);
        big = u.text("–", 34, u.onPrimaryContainer, true);
        caption = u.text("free RAM", 13, Ui.alpha(u.onPrimaryContainer, 0.8f), false);
        sub = u.text("Finding apps in memory…", 13, u.onPrimaryContainer, false);
        sub.setPadding(0, u.dp(4), 0, 0);
        nums.addView(big);
        nums.addView(caption);
        nums.addView(sub);
        card.addView(nums, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(card);

        TextView info = u.text("Kept apps, the game, your keyboard and launcher are never closed.", 12, u.onSurfaceVariant, false);
        info.setPadding(u.dp(6), u.dp(12), 0, u.dp(6));
        root.addView(info);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        list = u.column();
        list.setPadding(0, 0, 0, u.dp(12));
        list.setClipChildren(false);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        doneBtn = u.button(null, "Done", Ui.FILLED, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        doneBtn.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u.dp(56));
        dl.topMargin = u.dp(10);
        root.addView(doneBtn, dl);

        u.enter(card, 0);
        u.enter(info, 1);
        scan();
    }

    private void scan() {
        ring.spin();
        shownFree = Boost.freeRam(this);
        big.setText(Boost.gb(shownFree));
        if (!Sh.ready()) { sub.setText("Shizuku is not connected"); ring.rest(false); showDone(); return; }
        new Thread(new Runnable() {
            public void run() {
                List<Boost.RamApp> apps = Boost.ramTargets(RamActivity.this);
                PackageManager pm = getPackageManager();
                final List<Item> found = new ArrayList<Item>();
                long total = 0;
                for (Boost.RamApp a : apps) {
                    Item it = new Item();
                    it.pkg = a.pkg;
                    it.bytes = a.bytes;
                    try {
                        ApplicationInfo ai = pm.getApplicationInfo(a.pkg, 0);
                        it.label = String.valueOf(ai.loadLabel(pm));
                        it.icon = ai.loadIcon(pm);
                    } catch (Throwable t) { it.label = a.pkg; }
                    total += a.bytes;
                    found.add(it);
                }
                final long t = total;
                ui.post(new Runnable() { public void run() { showList(found, t); } });
            }
        }, "zt-ram-scan").start();
    }

    private void showList(List<Item> found, long total) {
        items.clear();
        items.addAll(found);
        if (items.isEmpty()) {
            sub.setText("No apps to close. Clearing cached memory…");
            ring.progress(0f);
            finishUp(0);
            return;
        }
        ring.value(0f);
        sub.setText(items.size() + " apps holding " + Boost.gb(total));
        for (int i = 0; i < items.size(); i++) {
            View w = buildRow(items.get(i));
            list.addView(w);
            if (i < 14) u.enter(w, i);
        }
        // let the user see the list, then start zapping
        ui.postDelayed(new Runnable() { public void run() { zapAll(); } }, 900 + Math.min(items.size(), 14) * 45L);
    }

    private View buildRow(Item it) {
        LinearLayout row = u.row();
        row.setPadding(u.dp(12), u.dp(10), u.dp(16), u.dp(10));
        row.setBackground(u.round(u.surfaceContainer, 20));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(it.icon);
        row.addView(icon, new LinearLayout.LayoutParams(u.dp(36), u.dp(36)));
        TextView name = u.text(it.label, 15, u.onSurface, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(u.dp(12), 0, u.dp(8), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(u.text(mb(it.bytes), 14, u.primary, true));

        FrameLayout wrap = new FrameLayout(this);
        wrap.setClipChildren(false);
        wrap.setPadding(0, u.dp(3), 0, u.dp(3));
        wrap.addView(row);
        ZapFx fx = new ZapFx(this, u.primary, u.tertiary);
        wrap.addView(fx, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        it.wrap = wrap;
        it.row = row;
        it.fx = fx;
        return wrap;
    }

    private static String mb(long b) {
        double m = b / 1048576.0;
        return m >= 1000 ? String.format(java.util.Locale.US, "%.1f GB", m / 1024) : Math.round(m) + " MB";
    }

    // ---------------- zapping ----------------

    private void zapAll() {
        final long before = Boost.freeRam(this);
        final int n = items.size();
        final long gap = Math.max(110, Math.min(300, 4500 / n));   // whole run stays short even with many apps
        new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < n; i++) {
                    final Item it = items.get(i);
                    long t0 = System.currentTimeMillis();
                    Boost.stopApp(it.pkg);
                    final long free = Boost.freeRam(RamActivity.this);
                    final int done = i + 1;
                    ui.post(new Runnable() { public void run() {
                        zap(it);
                        ring.progress(done / (float) n);
                        sub.setText("Closing " + done + " of " + n);
                        countFree(free);
                    } });
                    long wait = gap - (System.currentTimeMillis() - t0);
                    if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException ignored) { }
                }
                ui.post(new Runnable() { public void run() { finishUp(before); } });
            }
        }, "zt-ram-zap").start();
    }

    private void zap(final Item it) {
        // keep the row being zapped in view
        int y = it.wrap.getTop() - scroll.getScrollY();
        if (y > scroll.getHeight() - u.dp(80) || y < 0) scroll.smoothScrollTo(0, Math.max(0, it.wrap.getTop() - u.dp(24)));
        u.buzz(it.row, android.view.HapticFeedbackConstants.CLOCK_TICK);

        final View row = it.row;
        row.setPivotY(row.getHeight() / 2f);
        row.setPivotX(row.getWidth() / 2f);
        // 1) flash + squash to a bright line (CRT off)
        row.setBackground(u.round(u.primary, 20));
        row.animate().scaleY(0.07f).scaleX(1.03f).setDuration(120).setInterpolator(new AccelerateInterpolator())
                .withEndAction(new Runnable() { public void run() {
                    // 2) line snaps to a point and vanishes, sparks fly out
                    it.fx.burst();
                    row.animate().scaleX(0f).alpha(0f).setDuration(150).setInterpolator(new AccelerateInterpolator())
                            .withEndAction(new Runnable() { public void run() { collapse(it.wrap); } }).start();
                } }).start();
    }

    private void collapse(final View wrap) {
        final int h = wrap.getHeight();
        ValueAnimator a = ValueAnimator.ofInt(h, 0);
        a.setDuration(260);
        a.setInterpolator(Ui.EMPHASIZED);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) {
                ViewGroup.LayoutParams lp = wrap.getLayoutParams();
                lp.height = (Integer) va.getAnimatedValue();
                wrap.setLayoutParams(lp);
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { wrap.setVisibility(View.GONE); }
        });
        a.setStartDelay(220);   // let the sparks finish first
        a.start();
    }

    private ValueAnimator freeAnim;

    private void countFree(long to) {
        if (freeAnim != null) freeAnim.cancel();
        freeAnim = ValueAnimator.ofFloat(shownFree, to);
        freeAnim.setDuration(380);
        freeAnim.setInterpolator(Ui.EMPHASIZED);
        freeAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) {
                shownFree = (long) (float) (Float) va.getAnimatedValue();
                big.setText(Boost.gb(shownFree));
            }
        });
        freeAnim.start();
    }

    private void finishUp(final long before) {
        new Thread(new Runnable() {
            public void run() {
                long b = before > 0 ? before : Boost.freeRam(RamActivity.this);
                Boost.killCached();
                try { Thread.sleep(1200); } catch (InterruptedException ignored) { }
                final long after = Boost.freeRam(RamActivity.this);
                final long gained = after - b;
                Boost.lastFreed = gained;
                ui.post(new Runnable() { public void run() {
                    countFree(after);
                    ring.rest(true);
                    caption.setText("free RAM · was " + Boost.gb(b));
                    sub.setText(gained > 0 ? "+" + Boost.gb(gained) + " freed" : "Memory was already clean");
                    showDone();
                } });
                ZWidget.refresh(RamActivity.this);
            }
        }, "zt-ram-finish").start();
    }

    private void showDone() {
        doneBtn.setVisibility(View.VISIBLE);
        doneBtn.setAlpha(0f);
        doneBtn.setTranslationY(u.dp(16));
        doneBtn.animate().alpha(1f).translationY(0).setDuration(320).setInterpolator(Ui.EMPHASIZED).start();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.zt_back_in, R.anim.zt_back_out);
    }

    // ---------------- sparks ----------------

    /** Draws the zap: a bright core flash and sparks flying out from the row's centre. */
    static final class ZapFx extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int c1, c2;
        private final float[] ang = new float[18], spd = new float[18], size = new float[18];
        private float t = -1;

        ZapFx(Context c, int c1, int c2) {
            super(c);
            this.c1 = c1;
            this.c2 = c2;
            setWillNotDraw(false);
        }

        void burst() {
            Random r = new Random();
            float d = getResources().getDisplayMetrics().density;
            for (int i = 0; i < ang.length; i++) {
                ang[i] = (float) (r.nextFloat() * Math.PI * 2);
                spd[i] = (40 + r.nextFloat() * 110) * d;
                size[i] = (1.5f + r.nextFloat() * 2.2f) * d;
            }
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(420);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator va) { t = (Float) va.getAnimatedValue(); invalidate(); }
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator an) { t = -1; invalidate(); }
            });
            a.start();
        }

        @Override
        protected void onDraw(Canvas cv) {
            if (t < 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float d = getResources().getDisplayMetrics().density;
            float ease = 1 - (1 - t) * (1 - t);
            // core flash: a short bright line that shrinks to a point
            if (t < 0.35f) {
                float k = 1 - t / 0.35f;
                p.setColor(c1);
                p.setAlpha((int) (255 * k));
                p.setStrokeWidth(3 * d);
                p.setStrokeCap(Paint.Cap.ROUND);
                float half = getWidth() * 0.18f * k;
                cv.drawLine(cx - half, cy, cx + half, cy, p);
                p.setAlpha((int) (90 * k));
                cv.drawCircle(cx, cy, 14 * d * k, p);
            }
            // sparks: wide sideways spread, slightly flattened vertically
            for (int i = 0; i < ang.length; i++) {
                float dist = spd[i] * ease;
                float x = cx + (float) Math.cos(ang[i]) * dist * 1.6f;
                float y = cy + (float) Math.sin(ang[i]) * dist * 0.45f;
                p.setColor(i % 3 == 0 ? c2 : c1);
                p.setAlpha((int) (255 * (1 - t)));
                cv.drawCircle(x, y, size[i] * (1 - t * 0.6f), p);
            }
        }
    }
}
