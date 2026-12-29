package io.gametuner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Measures the game's real frame rate from SurfaceFlinger. Two methods:
 *  1. "--latency <layer>": exact per-frame present timestamps (tried first).
 *  2. "--timestats": SurfaceFlinger's own per-layer frame counter, cleared every read.
 * Whichever works on the device is used. Call read() about once per second.
 */
final class FpsReader {
    private final String pkg;
    private String layer;
    private boolean useLatency = true;
    private int latencyFails, reads;
    private long lastTs = -1;
    private long tsClearedAt;

    FpsReader(String pkg) { this.pkg = pkg; }

    /** Frames per second, or -1 if no data yet. */
    int read() {
        if (++reads % 60 == 0 && !useLatency) { useLatency = true; layer = null; latencyFails = 0; }
        if (useLatency) {
            int f = latency();
            if (f >= 0) { latencyFails = 0; return f; }
            if (++latencyFails >= 3) useLatency = false;
        }
        return timestats();
    }

    void stop() {
        if (tsClearedAt != 0) Sh.run("dumpsys SurfaceFlinger --timestats -disable");
    }

    // ---------- method 1 ----------

    private List<String> candidates() {
        List<String> out = new ArrayList<String>();
        for (String l : Sh.FPS.run("dumpsys SurfaceFlinger --list", 5000).split("\n")) {
            l = l.trim();
            if (l.contains(pkg)) out.add(l);
        }
        Collections.sort(out, new Comparator<String>() {
            public int compare(String a, String b) { return score(b) - score(a); }
        });
        return out;
    }

    private static int score(String l) {
        int s = 0;
        if (l.contains("SurfaceView")) s += 4;
        if (l.contains("BLAST")) s += 2;
        if (l.contains("Background") || l.contains("Bounds")) s -= 10;
        return s;
    }

    private int latency() {
        if (layer == null) {
            for (String c : candidates()) {
                long[] r = parseLatency(Sh.FPS.run("dumpsys SurfaceFlinger --latency " + Sh.q(c), 5000));
                if (r != null) { layer = c; lastTs = r[1]; return (int) r[0]; }
            }
            return -1;
        }
        long[] r = parseLatency(Sh.FPS.run("dumpsys SurfaceFlinger --latency " + Sh.q(layer), 5000));
        if (r == null) { layer = null; return -1; }
        int fps = r[1] == lastTs ? 0 : (int) r[0];   // no new frames = 0 fps
        lastTs = r[1];
        return fps;
    }

    private static long[] tsBuf = new long[256];

    /** {framesInLastSecond, lastTimestamp} or null if the dump has no frame data. No boxing: called every second. */
    static synchronized long[] parseLatency(String out) {
        long[] ts = tsBuf;
        int n = 0, len = out.length(), pos = out.indexOf('\n');   // first line = refresh period
        while (pos >= 0 && pos < len) {
            int end = out.indexOf('\n', pos + 1);
            if (end < 0) end = len;
            long a = -1, b = -1;
            int col = 0, i = pos + 1;
            while (i < end && col < 2) {
                while (i < end && out.charAt(i) <= ' ') i++;
                int st = i;
                long v = 0;
                boolean num = i < end;
                while (i < end && out.charAt(i) > ' ') {
                    char ch = out.charAt(i);
                    if (ch < '0' || ch > '9') num = false; else v = v >= (Long.MAX_VALUE - 9) / 10 ? Long.MAX_VALUE : v * 10 + (ch - '0');   // saturate: huge = "pending"
                    i++;
                }
                if (i == st) break;
                if (col == 0) a = num ? v : -1; else b = num ? v : -1;
                col++;
            }
            long present = (b > 0 && b < Long.MAX_VALUE / 2) ? b : a;
            if (col >= 2 && present > 0 && present < Long.MAX_VALUE / 2 && n < ts.length) ts[n++] = present;
            pos = end;
            if (end >= len) break;
        }
        if (n < 2) return null;
        java.util.Arrays.sort(ts, 0, n);
        long last = ts[n - 1];
        long frames = 0, prev = -1, first = -1;
        for (int k = 0; k < n; k++) {
            long t = ts[k];
            if (t > last - 1_000_000_000L && t != prev) { frames++; if (first < 0) first = t; }
            prev = t;
        }
        if (frames < 2 || last <= first) return new long[]{frames, last};
        return new long[]{Math.round((frames - 1) * 1e9 / (last - first)), last};
    }

    // ---------- method 2 ----------

    private int timestats() {
        long now = System.currentTimeMillis();
        if (tsClearedAt == 0) {
            Sh.FPS.run("dumpsys SurfaceFlinger --timestats -enable; dumpsys SurfaceFlinger --timestats -clear", 5000);
            tsClearedAt = System.currentTimeMillis();
            return -1;
        }
        String out = Sh.FPS.run("dumpsys SurfaceFlinger --timestats -dump; dumpsys SurfaceFlinger --timestats -clear", 5000);
        long elapsed = now - tsClearedAt;
        tsClearedAt = System.currentTimeMillis();
        long frames = maxFrames(out, pkg);
        if (frames < 0 || elapsed <= 0) return -1;
        return (int) Math.round(frames * 1000.0 / elapsed);
    }

    static long maxFrames(String out, String pkg) {
        long best = -1;
        boolean match = false;
        for (String l : out.split("\n")) {
            l = l.trim();
            if (l.startsWith("layerName")) match = l.contains(pkg);
            else if (l.startsWith("packageName") && l.contains(pkg)) match = true;
            else if (match && l.startsWith("totalFrames")) {
                try {
                    long n = Long.parseLong(l.substring(l.indexOf('=') + 1).trim());
                    if (n > best) best = n;
                } catch (NumberFormatException ignored) { }
            }
        }
        return best;
    }

    // ---------- diagnostics ----------

    static String diagnose(String pkg) {
        StringBuilder sb = new StringBuilder("FPS check for ").append(pkg).append('\n');
        FpsReader r = new FpsReader(pkg);
        List<String> c = r.candidates();
        sb.append("Layers found: ").append(c.size()).append('\n');
        for (int i = 0; i < Math.min(6, c.size()); i++) sb.append("  ").append(c.get(i)).append('\n');
        if (!c.isEmpty()) {
            String out = Sh.run("dumpsys SurfaceFlinger --latency " + Sh.q(c.get(0)));
            String[] lines = out.split("\n");
            sb.append("--latency: ").append(lines.length).append(" lines, e.g.\n");
            for (int i = 0; i < Math.min(4, lines.length); i++) sb.append("  ").append(lines[i]).append('\n');
            long[] p = parseLatency(out);
            sb.append("  -> ").append(p == null ? "no data" : p[0] + " fps").append('\n');
        }
        Sh.run("dumpsys SurfaceFlinger --timestats -enable; dumpsys SurfaceFlinger --timestats -clear");
        long t0 = System.currentTimeMillis();
        try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
        String ts = Sh.run("dumpsys SurfaceFlinger --timestats -dump");
        long el = System.currentTimeMillis() - t0;
        Sh.run("dumpsys SurfaceFlinger --timestats -disable");
        long f = maxFrames(ts, pkg);
        sb.append("--timestats: ").append(f < 0 ? "no layer for this game (" + ts.length() + " chars)"
                : Math.round(f * 1000.0 / el) + " fps").append('\n');
        return sb.toString();
    }
}
