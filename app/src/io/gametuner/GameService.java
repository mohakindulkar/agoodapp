package io.gametuner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;

/**
 * Runs while the game is being played:
 *  - FPS overlay
 *  - wide mode: stretched only while the game is on screen. Leaving the game (home,
 *    recents, another app) puts the normal screen back, so gestures work there.
 *  - restores everything once the game process is gone.
 */
public class GameService extends Service {
    public static final String ACTION_STOP = "io.gametuner.STOP";
    private static final String CH = "game";
    private static final String TAG = "STAGE-ZTUNE";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private Prefs prefs;
    private String game;

    private WindowManager wm;
    private View overlay;
    private TextView fpsText, wideBtn;

    // wide mode state (touched only from the monitor thread / toggle thread, guarded by this)
    private Process stretchProc;
    private OutputStream stretchIn;
    private volatile boolean wideWanted;   // user wants wide (overlay button toggles this)
    private boolean wideActive;            // screen is currently narrowed + stretched
    private volatile boolean gameOnScreen;

    private static volatile boolean sRunning;
    static boolean isRunning() { return sRunning; }

    @Override public IBinder onBind(Intent i) { return null; }

    public static void start(Context c) {
        c.startForegroundService(new Intent(c, GameService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopAll();
            return START_NOT_STICKY;
        }
        startForeground(1, notification());
        if (running) return START_NOT_STICKY;
        running = true;
        sRunning = true;
        prefs = new Prefs(this);
        game = prefs.game();
        wideWanted = prefs.wide();
        showOverlay();
        if (prefs.recorder()) showRecBubble();
        new Thread(new Runnable() { public void run() { monitor(); } }, "zt-monitor").start();
        if (prefs.fps()) new Thread(new Runnable() { public void run() { fpsLoop(); } }, "zt-fps").start();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH, "Game session", NotificationManager.IMPORTANCE_LOW));
        Intent stop = new Intent(this, GameService.class).setAction(ACTION_STOP);
        PendingIntent pi = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("STAGE Z-Tune active")
                .setContentText("Screen and blocked apps go back to normal when the game closes")
                .addAction(new Notification.Action.Builder(null, "Stop & restore", pi).build())
                .setOngoing(true)
                .build();
    }

    // ---------------- overlay ----------------

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView chip(String text, int color, float size) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setText(text);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(34));
        t.setPadding(dp(8), dp(4), dp(8), dp(4));
        return t;
    }

    private void showOverlay() {
        boolean wantFps = prefs.fps();
        boolean wantWide = prefs.wide();
        if (!wantFps && !wantWide) return;
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "STAGE Z-Tune: overlay permission missing", Toast.LENGTH_LONG).show();
            return;
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x80000000);
        bg.setCornerRadius(dp(20));
        box.setBackground(bg);
        box.setPadding(dp(10), dp(3), dp(4), dp(3));

        fpsText = new TextView(this);
        fpsText.setTextColor(0xFF7CFFA0);
        fpsText.setTextSize(13);
        fpsText.setTypeface(Fonts.cal(this));
        fpsText.setIncludeFontPadding(false);
        fpsText.setMinWidth(dp(22));
        fpsText.setPadding(0, dp(4), dp(2), dp(4));
        fpsText.setGravity(Gravity.CENTER);
        fpsText.setText(wantFps ? "–" : "⠿");
        box.addView(fpsText);

        if (wantWide) {
            wideBtn = chip("⇔", Color.LTGRAY, 15);
            wideBtn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    wideWanted = !wideWanted;
                    updateWideLabel();
                    new Thread(new Runnable() { public void run() { syncWide(); } }).start();
                }
            });
            box.addView(wideBtn);
            updateWideLabel();
        }

        // ▴ docks the overlay at top centre as just the FPS number; tapping the number brings it back.
        dockBtn = chip("▴", Color.WHITE, 15);
        dockBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setDocked(true); }
        });
        box.addView(dockBtn);
        overlayBox = box;

        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(40);
        lp.y = dp(4);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        overlayLp = lp;

        fpsText.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean moved;
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = lp.x; oy = lp.y; moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        if (docked) return true;   // docked: stays put at top centre
                        if (!moved && Math.hypot(e.getRawX() - sx, e.getRawY() - sy) < dp(6)) return true;
                        moved = true;
                        lp.x = ox + (int) (e.getRawX() - sx);
                        lp.y = oy + (int) (e.getRawY() - sy);
                        try { wm.updateViewLayout(overlay, lp); } catch (Throwable ignored) { }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved && docked) setDocked(false);
                        return true;
                }
                return false;
            }
        });

        overlay = box;
        overlay.setVisibility(View.GONE);   // shown only while the game is on screen
        wm.addView(overlay, lp);
        if (prefs.docked()) setDocked(true);
    }

    private LinearLayout overlayBox;
    private TextView dockBtn;
    private WindowManager.LayoutParams overlayLp;
    private boolean docked;
    private int undockX, undockY;

    private void setDocked(boolean d) {
        if (overlay == null || d == docked) return;
        docked = d;
        prefs.docked(d);
        WindowManager.LayoutParams lp = overlayLp;
        if (d) {
            undockX = lp.x; undockY = lp.y;
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.x = 0; lp.y = dp(2);
            overlayBox.setPadding(dp(10), dp(2), dp(10), dp(2));
        } else {
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = undockX; lp.y = undockY;
            overlayBox.setPadding(dp(10), dp(3), dp(4), dp(3));
        }
        if (wideBtn != null) wideBtn.setVisibility(d ? View.GONE : View.VISIBLE);
        dockBtn.setVisibility(d ? View.GONE : View.VISIBLE);
        try { wm.updateViewLayout(overlay, lp); } catch (Throwable ignored) { }
    }

    private void updateWideLabel() {
        if (wideBtn == null) return;
        wideBtn.setTextColor(wideWanted ? 0xFF7CD8FF : 0x80FFFFFF);
    }

    // ---------------- ZTUNE Beta: rec bubble (right edge) ----------------

    private LinearLayout rec;
    private View recIcon;
    private TextView recTime;
    private GradientDrawable recBg, recIconBg;
    private Boolean recShownAsRecording;
    private final Runnable recTick = new Runnable() {
        public void run() {
            if (rec == null) return;
            updateRec();
            ui.postDelayed(this, 500);
        }
    };

    private void showRecBubble() {
        if (!Settings.canDrawOverlays(this)) return;
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        rec = new LinearLayout(this);
        rec.setOrientation(LinearLayout.HORIZONTAL);
        rec.setGravity(Gravity.CENTER_VERTICAL);
        recBg = new GradientDrawable();
        recBg.setCornerRadii(new float[]{dp(18), dp(18), 0, 0, 0, 0, dp(18), dp(18)});
        rec.setBackground(recBg);
        rec.setPadding(dp(11), dp(9), dp(9), dp(9));

        recIcon = new View(this);
        recIconBg = new GradientDrawable();
        recIcon.setBackground(recIconBg);
        rec.addView(recIcon, new LinearLayout.LayoutParams(dp(14), dp(14)));

        recTime = new TextView(this);
        recTime.setTextColor(Color.WHITE);
        recTime.setTextSize(12);
        recTime.setTypeface(Fonts.cal(this));
        recTime.setIncludeFontPadding(false);
        recTime.setPadding(dp(7), 0, dp(2), 0);
        rec.addView(recTime);

        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;

        // tap = start / stop, drag = move up and down along the edge
        rec.setOnTouchListener(new View.OnTouchListener() {
            float sy; int oy; boolean moved;
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sy = e.getRawY(); oy = lp.y; moved = false;
                        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(e.getRawY() - sy) > dp(8)) moved = true;
                        if (moved) {
                            lp.y = oy + (int) (e.getRawY() - sy);
                            try { wm.updateViewLayout(rec, lp); } catch (Throwable ignored) { }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                        if (!moved && e.getActionMasked() == MotionEvent.ACTION_UP) recTap();
                        return true;
                }
                return false;
            }
        });

        rec.setVisibility(View.GONE);
        wm.addView(rec, lp);
        ui.post(recTick);
    }

    private long recTapAt;

    private void recTap() {
        long now = System.currentTimeMillis();
        if (now - recTapAt < 1500) return;   // no double starts
        recTapAt = now;
        if (RecorderService.recording) {
            RecorderService.stop(this);
        } else {
            startActivity(new Intent(this, RecordStartActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        }
    }

    private void updateRec() {
        boolean r = RecorderService.recording;
        rec.setVisibility(gameOnScreen || r ? View.VISIBLE : View.GONE);
        if (recShownAsRecording == null || recShownAsRecording != r) {
            recShownAsRecording = r;
            recBg.setColor(r ? 0xE6E5393B : 0x80000000);
            if (r) {
                recIconBg.setShape(GradientDrawable.RECTANGLE);
                recIconBg.setCornerRadius(dp(3));
                recIconBg.setColor(Color.WHITE);
                recIcon.getLayoutParams().width = dp(11);
                recIcon.getLayoutParams().height = dp(11);
            } else {
                recIconBg.setShape(GradientDrawable.OVAL);
                recIconBg.setColor(0xFFFF4D4F);
                recIcon.getLayoutParams().width = dp(14);
                recIcon.getLayoutParams().height = dp(14);
            }
            recIcon.requestLayout();
            recTime.setVisibility(r ? View.VISIBLE : View.GONE);
        }
        if (r) {
            long secs = Math.max(0, (System.currentTimeMillis() - RecorderService.startedAt) / 1000);
            recTime.setText(secs / 60 + ":" + (secs % 60 < 10 ? "0" : "") + secs % 60);
        }
    }

    private void setOverlayVisible(final boolean v) {
        ui.post(new Runnable() {
            public void run() { if (overlay != null) overlay.setVisibility(v ? View.VISIBLE : View.GONE); }
        });
    }

    // ---------------- wide mode ----------------

    /** Makes the real screen state match (wideWanted && gameOnScreen). */
    private synchronized void syncWide() {
        boolean want = running && wideWanted && gameOnScreen;
        if (want == wideActive) return;
        if (want) {
            Boost.applyNarrow(this, logger);
            if (!ensureDaemon()) return;
            send("on");
            wideActive = true;
        } else {
            send("off");
            Boost.restoreSize(this, logger);   // size change makes the system redo its normal projection
            wideActive = false;
        }
    }

    private boolean ensureDaemon() {
        if (stretchProc != null) return true;
        int[] ph = Boost.physicalSize();
        if (ph == null) return false;
        String apk = getApplicationInfo().sourceDir;
        try {
            stretchProc = Sh.spawn("CLASSPATH=" + Sh.q(apk) + " exec app_process / io.gametuner.StretchMain "
                    + ph[0] + " " + ph[1] + " " + (prefs.edgeFix() ? 1 : 0) + " " + (prefs.edgeFlip() ? 1 : 0) + " 2>&1");
            stretchIn = stretchProc.getOutputStream();
            final Process p = stretchProc;
            new Thread(new Runnable() {
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                        String l;
                        while ((l = r.readLine()) != null) Log.i(TAG, "stretch: " + l);
                    } catch (Throwable ignored) { }
                }
            }).start();
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "stretch failed", t);
            return false;
        }
    }

    private void send(String cmd) {
        if (stretchIn == null) return;
        try { stretchIn.write((cmd + "\n").getBytes()); stretchIn.flush(); } catch (Throwable ignored) { }
    }

    private synchronized void killDaemon() {
        if (stretchProc == null) return;
        try { stretchIn.close(); } catch (Throwable ignored) { }
        try { stretchProc.destroy(); } catch (Throwable ignored) { }
        stretchProc = null;
        stretchIn = null;
    }

    // ---------------- monitor ----------------

    private final Boost.Log logger = new Boost.Log() {
        public void log(String s) { Log.i(TAG, s); }
    };

    private String fgPkg;
    private long evFrom;

    /** Package of the app on screen, from usage events; null if unknown (no permission). */
    private String foreground() {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        long now = System.currentTimeMillis();
        if (evFrom == 0) evFrom = now - 5 * 60_000L;
        UsageEvents ev = usm.queryEvents(evFrom, now + 1000);
        evFrom = now - 2000;   // small overlap so nothing is missed
        UsageEvents.Event e = new UsageEvents.Event();
        String latest = null;
        long latestTs = 0;
        while (ev != null && ev.hasNextEvent()) {
            ev.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED && e.getTimeStamp() >= latestTs
                    && !isPassThrough(e.getPackageName(), e.getClassName())) {
                latestTs = e.getTimeStamp();
                latest = e.getPackageName();
            }
        }
        if (latest != null && latestTs >= lastFgTs) { fgPkg = latest; lastFgTs = latestTs; }
        return fgPkg;
    }
    private long lastFgTs;

    /** Our own screens (rec start step) and the system capture check don't count as leaving the game. */
    private boolean isPassThrough(String pkg, String cls) {
        return (pkg.equals(getPackageName()) && cls != null && cls.endsWith("RecordStartActivity")) || (RecorderService.recording || System.currentTimeMillis() - recTapAt < 4000)
                && pkg.equals("com.android.systemui");
    }

    private boolean gameAlive() {
        return !Sh.run("pidof " + Sh.q(game)).trim().isEmpty();
    }

    private void monitor() {
        long t0 = System.currentTimeMillis();
        long lastOnScreen = 0, lastAliveCheck = 0, lastBlockCheck = 0;
        boolean seen = false, alive = false;
        int deadChecks = 0;
        while (running) {
            long now = System.currentTimeMillis();
            String fg = foreground();
            boolean onScreen;
            if (fg != null) onScreen = fg.equals(game);
            else onScreen = alive;   // no usage access: assume on screen while running

            if (onScreen) {
                lastOnScreen = now;
                seen = true;
                alive = true;
                deadChecks = 0;
            } else if (now - lastAliveCheck > 4000) {
                lastAliveCheck = now;
                alive = gameAlive();
                if (alive) { seen = true; deadChecks = 0; }
                else if (seen && ++deadChecks >= 2) break;               // game closed
                else if (!seen && now - t0 > 90_000) break;              // never started
            }

            if (now - lastBlockCheck > 5000) {
                lastBlockCheck = now;
                Boost.enforceBlock(this, fg);
            }

            // Short grace period so a quick dialog / notification shade doesn't flip the screen.
            boolean show = onScreen || (now - lastOnScreen < 1200 && lastOnScreen != 0);
            if (show != gameOnScreen) {
                gameOnScreen = show;
                setOverlayVisible(show);
                syncWide();
            }
            try { Thread.sleep(400); } catch (InterruptedException e) { break; }
        }
        ui.post(new Runnable() { public void run() { stopAll(); } });
    }

    private void fpsLoop() {
        FpsReader reader = new FpsReader(game);
        int noData = 0;
        boolean diagSaved = false;
        while (running) {
            if (!gameOnScreen) { sleep(1000); continue; }
            int fps = reader.read();
            if (fps >= 0) { noData = 0; setFps(String.valueOf(fps)); }
            else {
                setFps("–");
                if (++noData == 10 && !diagSaved) {
                    diagSaved = true;
                    prefs.fpsDiag(FpsReader.diagnose(game));
                }
            }
            sleep(1000);
        }
        reader.stop();
    }

    private void setFps(final String s) {
        ui.post(new Runnable() { public void run() { if (fpsText != null) fpsText.setText(s); } });
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private void stopAll() {
        running = false;
        sRunning = false;
        gameOnScreen = false;
        if (overlay != null) {
            try { wm.removeView(overlay); } catch (Throwable ignored) { }
            overlay = null;
        }
        if (rec != null) {
            ui.removeCallbacks(recTick);
            try { wm.removeView(rec); } catch (Throwable ignored) { }
            rec = null;
        }
        new Thread(new Runnable() {
            public void run() {
                synchronized (GameService.this) {
                    send("off");
                    killDaemon();
                    wideActive = false;
                }
                if (prefs != null && prefs.savedSize() != null) Boost.restoreSize(GameService.this, logger);
                Boost.unblockApps(GameService.this);
                ZWidget.refresh(GameService.this);
            }
        }).start();
        stopForeground(true);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (running) stopAll();
        super.onDestroy();
    }
}
