package io.gametuner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lives while the game is being played: FPS overlay, the "wide" toggle, and clean-up
 * (display size restore) once the game process is gone.
 */
public class GameService extends Service {
    public static final String ACTION_STOP = "io.gametuner.STOP";
    private static final String CH = "game";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private Prefs prefs;
    private String game;

    private WindowManager wm;
    private View overlay;
    private TextView fpsText, wideBtn;

    private Process stretchProc;
    private boolean narrowApplied;   // wm size is currently the narrow one
    private boolean wideOn;

    @Override public IBinder onBind(Intent i) { return null; }

    public static void start(Context c) {
        Intent i = new Intent(c, GameService.class);
        c.startForegroundService(i);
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
        prefs = new Prefs(this);
        game = prefs.game();
        narrowApplied = prefs.stretchMode() != Prefs.STRETCH_OFF;
        showOverlay();
        new Thread(new Runnable() { public void run() { worker(); } }, "gt-worker").start();
        if (prefs.fps()) new Thread(new Runnable() { public void run() { fpsLoop(); } }, "gt-fps").start();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH, "Game session", NotificationManager.IMPORTANCE_LOW));
        Intent stop = new Intent(this, GameService.class).setAction(ACTION_STOP);
        PendingIntent pi = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("GameTuner active")
                .setContentText("Restores your screen when the game closes")
                .addAction(new Notification.Action.Builder(null, "Stop & restore", pi).build())
                .setOngoing(true)
                .build();
    }

    // ---------------- overlay ----------------

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void showOverlay() {
        boolean wantFps = prefs.fps();
        boolean wantWide = prefs.stretchMode() != Prefs.STRETCH_OFF;
        if (!wantFps && !wantWide) return;
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "GameTuner: overlay permission missing", Toast.LENGTH_LONG).show();
            return;
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        bg.setCornerRadius(dp(8));
        box.setBackground(bg);
        box.setPadding(dp(6), dp(2), dp(6), dp(2));

        fpsText = new TextView(this);
        fpsText.setTextColor(Color.GREEN);
        fpsText.setTextSize(12);
        fpsText.setText(wantFps ? "FPS --" : "⠿");
        box.addView(fpsText);

        if (wantWide) {
            wideBtn = new TextView(this);
            wideBtn.setTextSize(12);
            wideBtn.setPadding(dp(10), dp(2), dp(2), dp(2));
            wideBtn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { toggleWide(); }
            });
            box.addView(wideBtn);
            updateWideLabel();
        }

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

        // Drag by the FPS text.
        fpsText.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy;
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = lp.x; oy = lp.y; return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.x = ox + (int) (e.getRawX() - sx);
                        lp.y = oy + (int) (e.getRawY() - sy);
                        try { wm.updateViewLayout(overlay, lp); } catch (Throwable ignored) { }
                        return true;
                }
                return false;
            }
        });

        overlay = box;
        wm.addView(overlay, lp);
    }

    private void updateWideLabel() {
        if (wideBtn == null) return;
        wideBtn.setText(wideOn ? "WIDE ✓" : "WIDE");
        wideBtn.setTextColor(wideOn ? Color.CYAN : Color.LTGRAY);
    }

    private void toggleWide() {
        new Thread(new Runnable() {
            public void run() {
                if (prefs.stretchMode() == Prefs.STRETCH_RESIZE) {
                    // Method A: game was launched narrow; switching the screen back to full
                    // size while it runs is what the old split-screen trick did.
                    if (narrowApplied) {
                        Boost.restoreSize(GameService.this, noLog);
                        narrowApplied = false;
                        wideOn = true;
                    } else {
                        Boost.applyNarrow(GameService.this, noLog);
                        narrowApplied = true;
                        wideOn = false;
                    }
                } else {
                    if (wideOn) stopStretch(); else startStretch();
                }
                ui.post(new Runnable() { public void run() { updateWideLabel(); } });
            }
        }).start();
    }

    // ---------------- Method B ----------------

    private synchronized void startStretch() {
        if (stretchProc != null) return;
        int[] ph = Boost.physicalSize();
        if (ph == null) return;
        if (!narrowApplied) { Boost.applyNarrow(this, noLog); narrowApplied = true; }
        String apk = getApplicationInfo().sourceDir;
        try {
            stretchProc = Sh.spawn("CLASSPATH=" + Sh.q(apk) + " exec app_process / io.gametuner.StretchMain "
                    + ph[0] + " " + ph[1] + " 2>&1");
            final Process p = stretchProc;
            new Thread(new Runnable() {
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                        String l;
                        while ((l = r.readLine()) != null) android.util.Log.i("GameTuner", "stretch: " + l);
                    } catch (Throwable ignored) { }
                }
            }).start();
            wideOn = true;
        } catch (Throwable t) {
            android.util.Log.e("GameTuner", "stretch failed", t);
        }
    }

    private synchronized void stopStretch() {
        if (stretchProc != null) {
            try { stretchProc.getOutputStream().close(); } catch (Throwable ignored) { }
            try { stretchProc.destroy(); } catch (Throwable ignored) { }
            stretchProc = null;
        }
        wideOn = false;
        // Changing the size makes the system re-send its own (normal) projection.
        if (narrowApplied) {
            Boost.restoreSize(this, noLog);
            narrowApplied = false;
        }
    }

    // ---------------- workers ----------------

    private final Boost.Log noLog = new Boost.Log() {
        public void log(String s) { android.util.Log.i("GameTuner", s); }
    };

    private boolean gameRunning() {
        return !Sh.run("pidof " + Sh.q(game)).trim().isEmpty();
    }

    private void worker() {
        // Wait up to 60 s for the game to start, then until it is gone.
        long t0 = System.currentTimeMillis();
        boolean seen = false, autoStarted = false;
        while (running) {
            boolean up = gameRunning();
            if (up) seen = true;
            if (seen && !up) break;
            if (!seen && System.currentTimeMillis() - t0 > 60000) break;
            if (seen && !autoStarted && prefs.stretchMode() == Prefs.STRETCH_DISPLAY) {
                autoStarted = true;
                // Method B turns on by itself; the overlay button can turn it off.
                startStretch();
                ui.post(new Runnable() { public void run() { updateWideLabel(); } });
            }
            try { Thread.sleep(2500); } catch (InterruptedException e) { break; }
        }
        ui.post(new Runnable() { public void run() { stopAll(); } });
    }

    private void fpsLoop() {
        String layer = null;
        int misses = 0;
        while (running) {
            if (layer == null) {
                layer = findLayer();
                if (layer == null) { setFps("FPS --"); sleep(2000); continue; }
            }
            String out = Sh.run("dumpsys SurfaceFlinger --latency " + Sh.q(layer));
            int fps = computeFps(out);
            if (fps < 0) {
                if (++misses >= 3) { layer = null; misses = 0; }
            } else {
                misses = 0;
                setFps("FPS " + fps);
            }
            sleep(1000);
        }
    }

    private String findLayer() {
        String best = null; int bestScore = -1;
        for (String l : Sh.run("dumpsys SurfaceFlinger --list").split("\n")) {
            l = l.trim();
            if (!l.contains(game)) continue;
            int s = 1;
            if (l.contains("SurfaceView")) s += 4;
            if (l.contains("BLAST")) s += 2;
            if (l.contains("Background")) s -= 10;
            if (s > bestScore) { bestScore = s; best = l; }
        }
        return best;
    }

    /** Frames presented during the last second of the latency dump, -1 if no data. */
    static int computeFps(String out) {
        List<Long> ts = new ArrayList<Long>();
        String[] lines = out.split("\n");
        for (int i = 1; i < lines.length; i++) {
            String[] c = lines[i].trim().split("\\s+");
            if (c.length < 3) continue;
            try {
                long present = Long.parseLong(c[1]);
                if (present <= 0 || present >= Long.MAX_VALUE / 2) present = Long.parseLong(c[0]);
                if (present > 0 && present < Long.MAX_VALUE / 2) ts.add(present);
            } catch (NumberFormatException ignored) { }
        }
        if (ts.size() < 2) return -1;
        Collections.sort(ts);
        long last = ts.get(ts.size() - 1);
        int n = 0;
        long prev = -1;
        for (long t : ts) {
            if (t > last - 1_000_000_000L && t != prev) n++;
            prev = t;
        }
        return n;
    }

    private void setFps(final String s) {
        ui.post(new Runnable() { public void run() { if (fpsText != null) fpsText.setText(s); } });
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private void stopAll() {
        final boolean wasRunning = running;
        running = false;
        if (overlay != null) {
            try { wm.removeView(overlay); } catch (Throwable ignored) { }
            overlay = null;
        }
        new Thread(new Runnable() {
            public void run() {
                if (stretchProc != null) {
                    try { stretchProc.getOutputStream().close(); } catch (Throwable ignored) { }
                    try { stretchProc.destroy(); } catch (Throwable ignored) { }
                    stretchProc = null;
                }
                if (prefs != null && prefs.savedSize() != null) Boost.restoreSize(GameService.this, noLog);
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
