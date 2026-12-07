package io.gametuner;

import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/** Runs shell commands with ADB-shell privileges through Shizuku. */
public final class Sh {
    private Sh() {}

    private static Method newProcess;

    public static boolean binderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean ready() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Starts a long-running "sh -c cmd" process. Caller owns it. */
    public static Process spawn(String cmd) throws Exception {
        if (newProcess == null) {
            Method m = Shizuku.class.getDeclaredMethod("newProcess",
                    String[].class, String[].class, String.class);
            m.setAccessible(true);
            newProcess = m;
        }
        return (Process) newProcess.invoke(null,
                new String[]{"sh", "-c", cmd}, null, null);
    }

    /** Runs cmd, returns stdout+stderr. Never throws. */
    public static String run(String cmd) {
        try {
            Process p = spawn(cmd + " 2>&1");
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            p.waitFor();
            return sb.toString().trim();
        } catch (Throwable t) {
            return "ERROR: " + t;
        }
    }

    public static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
