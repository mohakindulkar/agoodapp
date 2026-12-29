package io.gametuner;

import android.app.PendingIntent;
import android.app.usage.StorageStatsManager;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.text.format.Formatter;
import android.widget.RemoteViews;
import android.widget.Toast;

/**
 * Home-screen widget: stylized PLAY pill (boost + launch) and a round clean button
 * (close background apps + clear app caches, with a progress ring and the result).
 */
public class ZWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id, WidgetArt.IDLE, 0, null);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle opts) {
        draw(c, m, id, WidgetArt.IDLE, 0, null);
    }

    /** Redraws every widget with the current free RAM (call after anything changes). */
    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, ZWidget.class));
        for (int id : ids) draw(c, m, id, WidgetArt.IDLE, 0, null);
    }

    private static void drawAll(Context c, int state, float progress, String label) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : m.getAppWidgetIds(new ComponentName(c, ZWidget.class))) draw(c, m, id, state, progress, label);
    }

    private static void draw(Context c, AppWidgetManager m, int id, int state, float progress, String label) {
        Ui u = new Ui(c);
        float dens = c.getResources().getDisplayMetrics().density;
        Bundle o = m.getAppWidgetOptions(id);
        int wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300);
        int hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 72);
        if (wDp <= 0) wDp = 300;
        hDp = Math.max(56, Math.min(hDp, 110)) - 8;   // layout padding
        int h = (int) (hDp * dens), gap = (int) (8 * dens);
        int w = Math.max(h * 2, (int) ((wDp - 8) * dens) - h - gap);

        if (label == null) label = Boost.gb(Boost.freeRam(c)).replace(" GB", "G") + " free";

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setImageViewBitmap(R.id.play, WidgetArt.play(c, u, w, h));
        v.setImageViewBitmap(R.id.clean, WidgetArt.clean(c, u, h, state, progress, label));

        Intent play = new Intent(c, PlayActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.play, PendingIntent.getActivity(c, 1, play,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        Intent clean = new Intent(c, WidgetCleanService.class);
        v.setOnClickPendingIntent(R.id.clean, PendingIntent.getForegroundService(c, 2, clean,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        m.updateAppWidget(id, v);
    }

    // ---------------- clean ----------------

    static void clean(final Context c) {
        drawAll(c, WidgetArt.WORKING, 0.05f, "…");
        // Shizuku hands us its connection right after the process starts; give it a moment.
        long until = SystemClock.uptimeMillis() + 2500;
        while (!Sh.ready() && SystemClock.uptimeMillis() < until) SystemClock.sleep(100);
        if (!Sh.ready()) {
            toast(c, "STAGE Z-Tune: start Shizuku first");
            drawAll(c, WidgetArt.IDLE, 0, null);
            return;
        }
        Boost.Log quiet = new Boost.Log() { public void log(String s) { android.util.Log.i("STAGE-ZTUNE", s); } };

        // 1) close background apps (Keep list respected) and measure RAM
        drawAll(c, WidgetArt.WORKING, 0.2f, "RAM…");
        long[] ram = Boost.cleanApps(c, quiet);
        long ramFreed = Math.max(0, ram[1] - ram[0]);

        // 2) clear caches of apps holding > 1 MB, except the game
        drawAll(c, WidgetArt.WORKING, 0.55f, "cache…");
        long cacheFreed = clearCaches(c);

        drawAll(c, WidgetArt.WORKING, 1f, "done");
        SystemClock.sleep(250);
        drawAll(c, WidgetArt.DONE, 1f, "+" + Boost.gb(ramFreed).replace(" GB", "G"));
        String cachePart = cacheFreed > 0 ? " · " + Formatter.formatShortFileSize(c, cacheFreed) + " cache"
                : CacheTrim.supported(c) ? " · no cache freed" : " · cache: clear apps one by one in Cache cleaner";
        toast(c, "Freed " + Boost.gb(ramFreed) + " RAM" + cachePart);
    }

    /** Android's own cache trim (all apps); 0 if it doesn't work on this phone or nothing was freed. */
    private static long clearCaches(Context c) {
        if (!CacheTrim.supported(c)) return 0;
        long r = CacheTrim.trim(c);
        return r > 0 ? r : 0;
    }

    private static void toast(final Context c, final String s) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            public void run() { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }
        });
    }
}
