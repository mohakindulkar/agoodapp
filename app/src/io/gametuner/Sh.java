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
            // output ended: don't waitFor() (a remote process can stay "alive" forever), just release it
            try { p.destroy(); } catch (Throwable ignored) { }
            synchronized (sb) { return sb.toString().trim(); }
        } catch (Throwable t) {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
            return "ERROR: " + t;
        }
    }

    public static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    // ---------------- persistent shell for frequent commands ----------------

    /** For the game session's hot path: the FPS reader and the monitor each keep one shell alive. */
    static final Session FPS = new Session(), MON = new Session();

    static void closeSessions() { FPS.close(); MON.close(); }

    /**
     * One long-lived "sh" fed commands over stdin, instead of starting a new process (plus Shizuku's
     * plumbing) for every call. Output ends at a unique marker line. A command that hangs past its
     * time limit gets the shell killed; the next call starts a fresh one.
     */
    static final class Session {
        private Process p;
        private java.io.OutputStream in;
        private BufferedReader out;
        private int seq;
        private volatile long deadline;   // 0 = idle
        private Thread watchdog;

        synchronized String run(String cmd, long timeoutMs) {
            try {
                if (p == null) start();
                String mark = "__ZT" + (++seq) + "__";
                in.write(("{ " + cmd + " ; } 2>&1; echo " + mark + "\n").getBytes());
                in.flush();
                deadline = System.currentTimeMillis() + timeoutMs;
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = out.readLine()) != null) {
                    if (line.endsWith(mark)) {
                        sb.append(line, 0, line.length() - mark.length());
                        deadline = 0;
                        return sb.toString().trim();
                    }
                    sb.append(line).append('\n');
                }
                deadline = 0;
                kill();
                return sb.toString().trim();
            } catch (Throwable t) {
                deadline = 0;
                kill();
                return "ERROR: " + t;
            }
        }

        private void start() throws Exception {
            p = spawn("sh");
            in = p.getOutputStream();
            out = new BufferedReader(new InputStreamReader(p.getInputStream()));
            if (watchdog == null) {
                watchdog = new Thread(new Runnable() {
                    public void run() {
                        while (true) {
                            try { Thread.sleep(500); } catch (InterruptedException e) { return; }
                            long d = deadline;
                            if (d != 0 && System.currentTimeMillis() > d) {
                                Process q = p;
                                if (q != null) try { q.destroy(); } catch (Throwable ignored) { }
                            }
                        }
                    }
                }, "sh-watchdog");
                watchdog.setDaemon(true);
                watchdog.start();
            }
        }

        private void kill() {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
            p = null;
            in = null;
            out = null;
        }

        void close() {
            synchronized (this) { kill(); }
            if (watchdog != null) { watchdog.interrupt(); watchdog = null; }
        }
    }
}
