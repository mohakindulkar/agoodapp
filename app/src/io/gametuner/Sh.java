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

    /** Runs cmd, returns stdout+stderr. Never throws. Gives up after 60 s. */
    public static String run(String cmd) {
        return run(cmd, 60_000);
    }

    /** Runs cmd with a time limit; a command that hangs is killed and what it printed so far is returned. */
    public static String run(String cmd, long timeoutMs) {
        final StringBuilder sb = new StringBuilder();
        Process p = null;
        try {
            p = spawn(cmd + " 2>&1");
            final Process proc = p;
            Thread reader = new Thread(new Runnable() {
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()));
                        String line;
                        while ((line = r.readLine()) != null) synchronized (sb) { sb.append(line).append('\n'); }
                    } catch (Throwable ignored) { }
                }
            }, "sh-read");
            reader.setDaemon(true);
            reader.start();
            reader.join(timeoutMs);
            if (reader.isAlive()) {
                try { p.destroy(); } catch (Throwable ignored) { }
                reader.join(1000);
                synchronized (sb) { return (sb.toString().trim() + "\nTIMEOUT").trim(); }
            }
            try { p.waitFor(); } catch (Throwable ignored) { }
            synchronized (sb) { return sb.toString().trim(); }
        } catch (Throwable t) {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
            return "ERROR: " + t;
        }
    }

    public static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
