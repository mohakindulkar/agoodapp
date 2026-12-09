package io.gametuner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;

/**
 * Runs the widget's clean. A broadcast receiver only gets ~10 s before Android kills the app,
 * and "am kill-all" also kills background processes; a short foreground service avoids both.
 */
public class WidgetCleanService extends Service {
    private static volatile boolean busy;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("clean", "Cleaning", NotificationManager.IMPORTANCE_MIN));
        startForeground(4, new Notification.Builder(this, "clean")
                .setSmallIcon(android.R.drawable.ic_menu_rotate)
                .setContentTitle("STAGE Z-Tune is cleaning")
                .build());
        if (busy) return START_NOT_STICKY;
        busy = true;
        final Thread[] worker = new Thread[1];
        // watchdog: whatever happens, the widget and notification never stay stuck
        new Thread(new Runnable() {
            public void run() {
                SystemClock.sleep(150_000);
                if (busy && worker[0] != null && worker[0].isAlive()) {
                    android.util.Log.w("STAGE-ZTUNE", "widget clean timed out");
                    worker[0].interrupt();
                    stopForeground(true);
                    ZWidget.refresh(getApplicationContext());
                    busy = false;
                    stopSelf();
                }
            }
        }, "zt-widget-watchdog").start();
        worker[0] = new Thread(new Runnable() {
            public void run() {
                try {
                    ZWidget.clean(getApplicationContext());
                } catch (Throwable t) {
                    android.util.Log.e("STAGE-ZTUNE", "widget clean", t);
                } finally {
                    stopForeground(true);
                    SystemClock.sleep(4000);          // keep the result on the widget for a moment
                    ZWidget.refresh(getApplicationContext());
                    busy = false;
                    stopSelf();
                }
            }
        }, "zt-widget-clean");
        worker[0].start();
        return START_NOT_STICKY;
    }
}
