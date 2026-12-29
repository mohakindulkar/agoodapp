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
 * Control over stdin: a line "on" or "off" turns stretching on or off. Exits when stdin
 * closes (i.e. when the app stops it or dies).
 *
 * usage: app_process / io.gametuner.StretchMain <physShort> <physLong> [edgeFix 0|1] [flip 0|1]
 */
public final class StretchMain {
    static volatile boolean enabled = true;
    static volatile int rot, lw, lh;   // current display state, shared with EdgeTouch
    private static volatile boolean kick;

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("check")) { check(args); System.exit(0); }
        try {
            int w = Integer.parseInt(args[0]), h = Integer.parseInt(args[1]);
            boolean edge = args.length < 3 || args[2].equals("1");
            boolean flip = args.length > 3 && args[3].equals("1");
            if (edge) new EdgeTouch(w, h, flip).start();
            run(w, h);
        } catch (Throwable t) {
            System.out.println("FATAL " + t);
            t.printStackTrace(System.out);
            System.exit(1);
        }
    }

    private static void run(int physW, int physH) throws Exception {
        Thread watcher = new Thread() {
            @Override public void run() {
                try {
                    java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(System.in));
                    String l;
                    while ((l = r.readLine()) != null) {
                        l = l.trim();
                        if (l.equals("on")) { enabled = true; kick = true; }
                        else if (l.equals("off")) enabled = false;
                    }
                } catch (Throwable ignored) { }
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
            StretchMain.rot = rot; StretchMain.lw = lw; StretchMain.lh = lh;
            String key = rot + ":" + lw + "x" + lh;
            long now = System.currentTimeMillis();
            if (!enabled) { last = ""; Thread.sleep(300); continue; }
            if (!key.equals(last) || kick) { last = key; changedAt = now; kick = false; }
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
            Thread.sleep(since < 1500 ? 100 : 250);   // quick right after a change, light otherwise
        }
    }

    /** Device check: resolves everything wide mode and the edge fix need, without changing the screen. */
    private static void check(String[] args) {
        int w = Integer.parseInt(args[1]), h = Integer.parseInt(args[2]);
        try {
            IBinder t = displayToken();
            System.out.println((t != null ? "✓" : "✗") + " display token " + t);
        } catch (Throwable t) { fail("display token", t); }
        try {
            Class<?> dmgCls = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object dmg = dmgCls.getMethod("getInstance").invoke(null);
            Object info = dmgCls.getMethod("getDisplayInfo", int.class).invoke(dmg, 0);
            Class<?> ic = Class.forName("android.view.DisplayInfo");
            System.out.println("✓ display info rot " + ic.getField("rotation").getInt(info) + " "
                    + ic.getField("logicalWidth").getInt(info) + "x" + ic.getField("logicalHeight").getInt(info));
        } catch (Throwable t) { fail("display info", t); }
        try {
            Class<?> txCls = Class.forName("android.view.SurfaceControl$Transaction");
            txCls.getMethod("setDisplayProjection", IBinder.class, int.class, Rect.class, Rect.class);
            txCls.newInstance();
            System.out.println("✓ setDisplayProjection");
        } catch (Throwable t) { fail("setDisplayProjection", t); }
        System.out.println(EdgeTouch.check(w, h));
    }

    private static void fail(String what, Throwable t) {
        Throwable c = t;
        while (c.getCause() != null) c = c.getCause();
        System.out.println("✗ " + what + ": " + c);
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

    /**
     * The jars system_server runs with. libandroid_servers registers natives for every class it
     * knows, including OEM ones (e.g. Nothing's com.android.server.am.NtResourceDetector in an
     * extra jar), and aborts the process if one is missing, so load all of them, not just services.jar.
     */
    static String serverClasspath() {
        StringBuilder cp = new StringBuilder();
        for (String env : new String[]{"SYSTEMSERVERCLASSPATH", "STANDALONE_SYSTEMSERVER_JARS"}) {
            String v = System.getenv(env);
            if (v != null && !v.isEmpty()) { if (cp.length() > 0) cp.append(':'); cp.append(v); }
        }
        if (cp.indexOf("services.jar") < 0) {
            // no environment: services.jar plus any OEM service jars we can see
            cp.setLength(0);
            cp.append("/system/framework/services.jar");
            for (String dir : new String[]{"/system/framework", "/system_ext/framework", "/product/framework"}) {
                String[] names = new java.io.File(dir).list();
                if (names == null) continue;
                for (String n : names) {
                    if (!n.endsWith(".jar") || n.equals("services.jar")) continue;
                    String low = n.toLowerCase();
                    if (low.contains("service") || low.contains("server")) cp.append(':').append(dir).append('/').append(n);
                }
            }
        }
        return cp.toString();
    }

    private static Class<?> loadDisplayControl() throws Exception {
        ClassLoader cl;
        String cp = serverClasspath();
        System.out.println("server classpath: " + cp.split(":").length + " jars");
        try {
            Class<?> f = Class.forName("com.android.internal.os.ClassLoaderFactory");
            Method m = f.getDeclaredMethod("createClassLoader", String.class, String.class,
                    String.class, ClassLoader.class, int.class, boolean.class, String.class);
            cl = (ClassLoader) m.invoke(null, cp, null, null,
                    ClassLoader.getSystemClassLoader(), 0, true, null);
        } catch (Throwable t) {
            cl = new dalvik.system.PathClassLoader(cp, ClassLoader.getSystemClassLoader());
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
