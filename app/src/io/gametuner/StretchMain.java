package io.gametuner;

import android.graphics.Rect;
import android.os.IBinder;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Runs as the shell user through app_process (started by GameService via Shizuku).
 *
 * The logical screen has been made narrower with "wm size", so the system letterboxes it.
 * This tells SurfaceFlinger to draw that narrower picture over the whole panel instead,
 * which stretches it sideways. The system only re-sends its own projection when the
 * rotation or size changes, so we re-apply after every change.
 *
 * Exits when stdin closes (i.e. when GameTuner stops it or dies).
 *
 * usage: app_process / io.gametuner.StretchMain <physShort> <physLong>
 */
public final class StretchMain {
    public static void main(String[] args) {
        try {
            run(Integer.parseInt(args[0]), Integer.parseInt(args[1]));
        } catch (Throwable t) {
            System.out.println("FATAL " + t);
            t.printStackTrace(System.out);
            System.exit(1);
        }
    }

    private static void run(int physW, int physH) throws Exception {
        Thread watcher = new Thread() {
            @Override public void run() {
                try { while (System.in.read() != -1) { /* wait */ } } catch (Throwable ignored) { }
                System.exit(0);
            }
        };
        watcher.setDaemon(true);
        watcher.start();

        IBinder token = displayToken();
        System.out.println("token " + token);

        Class<?> dmgCls = Class.forName("android.hardware.display.DisplayManagerGlobal");
        Object dmg = dmgCls.getMethod("getInstance").invoke(null);
        Method getInfo = dmgCls.getMethod("getDisplayInfo", int.class);
        Class<?> infoCls = Class.forName("android.view.DisplayInfo");
        Field fRot = infoCls.getField("rotation");
        Field fW = infoCls.getField("logicalWidth");
        Field fH = infoCls.getField("logicalHeight");

        Class<?> txCls = Class.forName("android.view.SurfaceControl$Transaction");
        Method setProj = txCls.getMethod("setDisplayProjection",
                IBinder.class, int.class, Rect.class, Rect.class);
        Method apply = txCls.getMethod("apply");

        String last = "";
        long changedAt = 0, lastApply = 0;
        while (true) {
            Object info = getInfo.invoke(dmg, 0);
            int rot = fRot.getInt(info), lw = fW.getInt(info), lh = fH.getInt(info);
            String key = rot + ":" + lw + "x" + lh;
            long now = System.currentTimeMillis();
            if (!key.equals(last)) { last = key; changedAt = now; }
            long since = now - changedAt;
            // Apply right away, again shortly after (system may re-apply its own after a
            // rotation), then every 3 s as a cheap safety net.
            boolean due = since < 1500 ? now - lastApply > 250 : now - lastApply > 3000;
            if (due) {
                boolean rotated = rot == 1 || rot == 3;
                int pw = rotated ? physH : physW, ph = rotated ? physW : physH;
                Object tx = txCls.newInstance();
                setProj.invoke(tx, token, rot, new Rect(0, 0, lw, lh), new Rect(0, 0, pw, ph));
                apply.invoke(tx);
                if (since < 300) System.out.println("stretch " + key + " -> " + pw + "x" + ph);
                lastApply = now;
            }
            Thread.sleep(100);
        }
    }

    private static IBinder displayToken() throws Exception {
        Class<?> sc = Class.forName("android.view.SurfaceControl");
        // Android 10-13
        try {
            return (IBinder) sc.getMethod("getInternalDisplayToken").invoke(null);
        } catch (Throwable ignored) { }
        try {
            long[] ids = (long[]) sc.getMethod("getPhysicalDisplayIds").invoke(null);
            return (IBinder) sc.getMethod("getPhysicalDisplayToken", long.class).invoke(null, ids[0]);
        } catch (Throwable ignored) { }
        // Android 14+: DisplayControl lives in services.jar
        Class<?> dc = loadDisplayControl();
        long[] ids = (long[]) dc.getMethod("getPhysicalDisplayIds").invoke(null);
        return (IBinder) dc.getMethod("getPhysicalDisplayToken", long.class).invoke(null, ids[0]);
    }

    private static Class<?> loadDisplayControl() throws Exception {
        ClassLoader cl;
        try {
            Class<?> f = Class.forName("com.android.internal.os.ClassLoaderFactory");
            Method m = f.getDeclaredMethod("createClassLoader", String.class, String.class,
                    String.class, ClassLoader.class, int.class, boolean.class, String.class);
            cl = (ClassLoader) m.invoke(null, "/system/framework/services.jar", null, null,
                    ClassLoader.getSystemClassLoader(), 0, true, null);
        } catch (Throwable t) {
            cl = new dalvik.system.PathClassLoader("/system/framework/services.jar",
                    ClassLoader.getSystemClassLoader());
        }
        Class<?> dc = cl.loadClass("com.android.server.display.DisplayControl");
        try {
            Method load = Runtime.class.getDeclaredMethod("loadLibrary0", Class.class, String.class);
            load.setAccessible(true);
            load.invoke(Runtime.getRuntime(), dc, "android_servers");
        } catch (Throwable t) {
            System.load("/system/lib64/libandroid_servers.so");
        }
        return dc;
    }
}
