package io.gametuner;

import android.content.Context;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** All the privileged tweaks. Call from a background thread. */
public final class Boost {
    public interface Log { void log(String s); }

    private Boost() {}

    // ---------- display size ----------

    /** Returns {w, h} of the physical panel in portrait (short side first). */
    public static int[] physicalSize() {
        String out = Sh.run("wm size");
        Matcher m = Pattern.compile("Physical size:\\s*(\\d+)x(\\d+)").matcher(out);
        if (!m.find()) return null;
        int a = Integer.parseInt(m.group(1)), b = Integer.parseInt(m.group(2));
        return new int[]{Math.min(a, b), Math.max(a, b)};
    }

    /** Current "Override size", or "" if none. */
    public static String overrideSize() {
        Matcher m = Pattern.compile("Override size:\\s*(\\d+x\\d+)").matcher(Sh.run("wm size"));
        return m.find() ? m.group(1) : "";
    }

    /** Makes the logical screen shorter on its long side so the game renders narrower. */
    public static boolean applyNarrow(Context c, Log log) {
        Prefs p = new Prefs(c);
        int[] ph = physicalSize();
        if (ph == null) { log.log("Could not read the screen size"); return false; }
        if (p.savedSize() == null) {
            String cur = overrideSize();
            p.savedSize(looksNarrowed(cur, ph) ? "" : cur);   // never "save" a leftover narrow size as normal
        }
        int longSide = Math.round(ph[1] / (1f + p.stretch() / 100f));
        longSide -= longSide % 2;
        String size = ph[0] + "x" + longSide;
        log.log("wm size " + size + "  " + Sh.run("wm size " + size));
        return true;
    }

    /** An override with the panel's full short side but a shorter long side: what wide mode leaves behind. */
    static boolean looksNarrowed(String size, int[] ph) {
        if (size == null || size.isEmpty() || ph == null) return false;
        String[] f = size.split("x");
        try {
            int a = Integer.parseInt(f[0]), b = Integer.parseInt(f[1]);
            return Math.min(a, b) == ph[0] && Math.max(a, b) < ph[1];
        } catch (Throwable t) { return false; }
    }

    /** Puts the screen size back to what it was before GameTuner changed it. */
    public static void restoreSize(Context c, Log log) {
        Prefs p = new Prefs(c);
        if (!Sh.ready()) { log.log("Shizuku is off: screen size will be restored when it's back"); return; }
        String saved = p.savedSize();
        String r = (saved == null || saved.isEmpty()) ? Sh.run("wm size reset") : Sh.run("wm size " + saved);
        if (r.startsWith("ERROR") || r.contains("TIMEOUT")) { log.log("Couldn't restore the screen size: " + r); return; }
        p.savedSize(null);   // only forget the old size once it's really back
        log.log("Display size restored " + r);
    }

    /** Stops every stretch helper process (the [M] keeps pkill from matching its own shell). */
    public static void killStretchHelpers() {
        Sh.run("pkill -f 'io.gametuner.Stretch[M]ain'", 5000);
    }

    /** Fixes a screen left narrow (e.g. Shizuku stopped mid-session). Call when no session is running. */
    public static void healSize(Context c, Log log) {
        if (!Sh.ready()) return;
        if (new Prefs(c).savedSize() != null || looksNarrowed(overrideSize(), physicalSize())) restoreSize(c, log);
    }

    // ---------- downscale ----------

    public static void applyScale(Context c, Log log) {
        Prefs p = new Prefs(c);
        String g = Sh.q(p.game());
        if (p.scale() >= 100) {
            log.log("Downscale off: " + Sh.run("cmd game set --downscale disable " + g));
            return;
        }
        String f = String.format(Locale.US, "%.2f", p.scale() / 100f);
        // Performance mode + downscale; same API TMPAD uses.
        log.log("game mode: " + orOk(Sh.run("cmd game mode performance " + g)));
        log.log("downscale " + f + ": " + orOk(Sh.run("cmd game set --mode 2 --downscale " + f + " " + g)));
        if (android.os.Build.VERSION.SDK_INT >= 36) {
            // Newer Android: the user-set "custom" mode is the one meant for your own scaling, so set it there
            // too, and check the performance-mode value actually stuck; if not, use custom mode.
            String r = Sh.run("cmd game set --mode 4 --downscale " + f + " " + g);
            if (!r.toLowerCase().contains("error") && !r.toLowerCase().contains("invalid")) {
                String cfg = Sh.run("cmd game list-configs " + g);
                if (!cfg.contains(f.replaceAll("0+$", "")) || cfg.toLowerCase().contains("scaling=1.0")) {
                    log.log("custom mode: " + orOk(Sh.run("cmd game mode custom " + g)));
                }
            }
        }
    }

    public static void resetScale(Context c, Log log) {
        String g = Sh.q(new Prefs(c).game());
        log.log("reset: " + orOk(Sh.run("cmd game reset " + g)));
    }

    // ---------- cleaner ----------

    /** Available RAM in bytes, as Android reports it. */
    public static long freeRam(Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem;
    }

    public static String gb(long bytes) {
        return String.format(Locale.US, "%.1f GB", bytes / 1073741824.0);
    }

    /** Packages that must never be closed. */
    private static Set<String> protectedPkgs(Context c) {
        Prefs p = new Prefs(c);
        Set<String> keep = new HashSet<String>();
        keep.add(c.getPackageName());
        keep.add(p.game());
        keep.add("moe.shizuku.privileged.api");
        String ime = Sh.run("settings get secure default_input_method");
        if (ime.contains("/")) keep.add(ime.substring(0, ime.indexOf('/')));
        String home = Sh.run("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1");
        if (home.contains("/")) keep.add(home.substring(0, home.indexOf('/')));
        return keep;
    }

    /** A running app that "Free up" would close, with the memory its processes hold. */
    public static final class RamApp {
        public String pkg;
        public long bytes;
    }

    /**
     * Running user apps that are not on the Keep list, biggest first. Memory is the resident size
     * of all the app's processes (from ps), a fair "how much this app is holding" number.
     */
    public static java.util.List<RamApp> ramTargets(Context c) {
        Prefs p = new Prefs(c);
        Set<String> keep = protectedPkgs(c);
        keep.addAll(p.whitelist());
        java.util.Map<String, Long> kb = new java.util.HashMap<String, Long>();
        for (String line : Sh.run("ps -A -o RSS,NAME").split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 2) continue;
            long k;
            try { k = Long.parseLong(f[0]); } catch (NumberFormatException e) { continue; }
            String name = f[1];
            int colon = name.indexOf(':');
            if (colon > 0) name = name.substring(0, colon);
            Long cur = kb.get(name);
            kb.put(name, (cur == null ? 0 : cur) + k);
        }
        java.util.List<RamApp> out = new java.util.ArrayList<RamApp>();
        for (String line : Sh.run("pm list packages -3").split("\n")) {
            if (!line.startsWith("package:")) continue;
            String pkg = line.substring(8).trim();
            Long k = kb.get(pkg);
            if (k == null || keep.contains(pkg)) continue;
            RamApp a = new RamApp();
            a.pkg = pkg;
            a.bytes = k * 1024;
            out.add(a);
        }
        java.util.Collections.sort(out, new java.util.Comparator<RamApp>() {
            public int compare(RamApp a, RamApp b) { return Long.compare(b.bytes, a.bytes); }
        });
        return out;
    }

    public static void stopApp(String pkg) { Sh.run("am force-stop " + Sh.q(pkg)); }

    /** Lets Android drop its cached background processes too. */
    public static void killCached() { Sh.run("am kill-all"); }

    /**
     * Closes every running user app that is not on the Keep list, and measures the RAM freed.
     * Returns {freeBefore, freeAfter}.
     */
    public static long[] cleanApps(Context c, Log log) {
        long before = freeRam(c);
        java.util.List<RamApp> apps = ramTargets(c);
        StringBuilder cmd = new StringBuilder();
        for (RamApp a : apps) cmd.append("am force-stop ").append(Sh.q(a.pkg)).append(";");
        cmd.append("am kill-all");
        Sh.run(cmd.toString());
        try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
        long after = freeRam(c);
        log.log("Closed " + apps.size() + " apps. Free RAM " + gb(before) + " → " + gb(after)
                + " (" + (after >= before ? "+" : "") + gb(after - before) + ")");
        return new long[]{before, after};
    }

    // ---------- blocked apps (stay closed during the session) ----------

    /** Stops blocked apps and stops them from running in the background until unblock(). */
    public static void blockApps(Context c, Log log) {
        Prefs p = new Prefs(c);
        Set<String> bl = p.blacklist();
        bl.removeAll(protectedPkgs(c));
        if (bl.isEmpty()) return;
        Set<String> changed = p.blockedNow();
        StringBuilder cmd = new StringBuilder();
        for (String pkg : bl) {
            String cur = Sh.run("cmd appops get " + Sh.q(pkg) + " RUN_ANY_IN_BACKGROUND");
            if (!cur.contains("ignore") && !cur.contains("deny")) changed.add(pkg);
            cmd.append("cmd appops set ").append(Sh.q(pkg)).append(" RUN_ANY_IN_BACKGROUND ignore;")
               .append("am force-stop ").append(Sh.q(pkg)).append(";");
        }
        p.blockedNow(changed);   // saved first, so a crash can still be undone later
        Sh.run(cmd.toString());
        log.log("Blocked " + bl.size() + " apps for this session");
    }

    /** Closes any blocked app that started again, unless it is on screen. */
    public static void enforceBlock(Context c, String foreground) {
        Set<String> bl = new Prefs(c).blacklist();
        if (bl.isEmpty()) return;
        StringBuilder cmd = new StringBuilder();
        for (String pkg : bl) {
            if (pkg.equals(foreground)) continue;
            cmd.append("pidof ").append(Sh.q(pkg)).append(" >/dev/null && am force-stop ").append(Sh.q(pkg)).append(";");
        }
        if (cmd.length() > 0) Sh.MON.run(cmd.toString() + "true", 10_000);
    }

    /** Lets blocked apps run in the background again. Safe to call any time. */
    public static void unblockApps(Context c) {
        Prefs p = new Prefs(c);
        Set<String> changed = p.blockedNow();
        if (changed.isEmpty()) return;
        StringBuilder cmd = new StringBuilder();
        for (String pkg : changed) {
            cmd.append("cmd appops set ").append(Sh.q(pkg)).append(" RUN_ANY_IN_BACKGROUND allow;");
        }
        Sh.run(cmd.toString() + "true");
        p.blockedNow(new HashSet<String>());
    }

    // ---------- permissions for ourselves ----------

    public static void selfGrant(Context c) {
        String me = c.getPackageName();
        Sh.run("appops set " + me + " SYSTEM_ALERT_WINDOW allow; appops set " + me
                + " GET_USAGE_STATS allow; pm grant " + me + " android.permission.POST_NOTIFICATIONS; appops set " + me
                + " PROJECT_MEDIA default");
        undoMirror60();
    }

    /** Older builds added a hidden-API exemption for the (removed) recorder; take it back out. */
    static void undoMirror60() {
        String sig = "Landroid/media/projection/MediaProjection;->createVirtualDisplay";
        String cur = Sh.run("settings get global hidden_api_blacklist_exemptions").trim();
        if (!cur.contains(sig)) return;
        StringBuilder keep = new StringBuilder();
        for (String part : cur.split(":")) {
            if (part.isEmpty() || part.equals(sig)) continue;
            if (keep.length() > 0) keep.append(':');
            keep.append(part);
        }
        Sh.run(keep.length() == 0 ? "settings delete global hidden_api_blacklist_exemptions"
                : "settings put global hidden_api_blacklist_exemptions " + Sh.q(keep.toString()));
    }

    /** The whole pre-launch routine. Returns false if Shizuku is not usable. */
    public static boolean prepare(Context c, Log log) {
        if (!Sh.ready()) { log.log("Shizuku not running or not granted"); return false; }
        Prefs p = new Prefs(c);
        selfGrant(c);
        log.log("Stopping game so new settings apply...");
        Sh.run("am force-stop " + Sh.q(p.game()));
        if (p.clean()) {
            long[] r = cleanApps(c, log);
            lastFreed = r[1] - r[0];
        }
        blockApps(c, log);
        applyScale(c, log);
        if (p.wide()) applyNarrow(c, log);
        netBoost(c, log);
        MonsterMode.on(c, log);
        return true;
    }

    // ---------- low-ping Wi-Fi (session only) ----------

    /**
     * Data Saver: other apps can't use data in the background (updates, backups, media downloads
     * clog a mobile connection and cause ping spikes); the game is whitelisted. Plus
     * Wi-Fi low-latency + high-performance mode (no power-save naps between packets), and background
     * Wi-Fi / Bluetooth scanning paused: those scans pause traffic for a moment and show up as ping spikes.
     * Everything is put back by netRestore() when the session ends.
     */
    public static void netBoost(Context c, Log log) {
        Prefs p = new Prefs(c);
        if (!p.lowPing()) return;
        int uid = gameUid(c, p.game());
        if (p.netSaved().isEmpty()) {
            String wifi = Sh.run("settings get global wifi_scan_always_enabled").trim();
            String ble = Sh.run("settings get global ble_scan_always_enabled").trim();
            String ds = Sh.run("cmd netpolicy get restrict-background").contains("enabled") ? "1" : "0";
            String wl = Sh.run("cmd netpolicy list restrict-background-whitelist");
            boolean add = uid > 0 && !(" " + wl.replaceAll("[^0-9]+", " ") + " ").contains(" " + uid + " ");
            p.netSaved(wifi + "," + ble + "," + ds + "," + (add ? uid : ""));
        }
        Sh.run("cmd wifi force-low-latency-mode enabled; cmd wifi force-hi-perf-mode enabled;"
                + " cmd wifi enable-scanning disabled;"
                + " settings put global wifi_scan_always_enabled 0; settings put global ble_scan_always_enabled 0;"
                + (uid > 0 ? " cmd netpolicy add restrict-background-whitelist " + uid + ";" : "")
                + " cmd netpolicy set restrict-background true");
        log.log("Low-ping on: Data Saver for other apps, Wi-Fi low-latency, background scans paused");
    }

    /** Data Saver only while the game is on screen, so messages come through when you step out. */
    public static void netScreen(Context c, boolean onScreen) {
        String saved = new Prefs(c).netSaved();
        if (saved.isEmpty()) return;
        String[] v = saved.split(",", -1);
        if (v.length > 2 && "1".equals(v[2])) return;   // the user had Data Saver on anyway
        Sh.MON.run("cmd netpolicy set restrict-background " + onScreen, 10_000);
    }

    /** Lets Wi-Fi scan again (needed to reconnect if the connection drops mid-game). */
    public static void netAllowScans() {
        Sh.run("cmd wifi enable-scanning enabled");
    }

    public static void netRestore(Context c) {
        Prefs p = new Prefs(c);
        String saved = p.netSaved();
        if (saved.isEmpty()) return;
        String[] v = saved.split(",", -1);
        StringBuilder cmd = new StringBuilder("cmd wifi force-low-latency-mode disabled; cmd wifi force-hi-perf-mode disabled;"
                + " cmd wifi enable-scanning enabled");
        String[] keys = {"wifi_scan_always_enabled", "ble_scan_always_enabled"};
        for (int i = 0; i < 2; i++) {
            String val = i < v.length ? v[i] : "null";
            cmd.append(val.isEmpty() || val.equals("null")
                    ? "; settings delete global " + keys[i]
                    : "; settings put global " + keys[i] + " " + Sh.q(val));
        }
        if (v.length > 2 && "0".equals(v[2])) cmd.append("; cmd netpolicy set restrict-background false");
        if (v.length > 3 && !v[3].isEmpty()) cmd.append("; cmd netpolicy remove restrict-background-whitelist ").append(v[3]);
        Sh.run(cmd.toString());
        p.netSaved("");
    }

    private static int gameUid(Context c, String pkg) {
        try { return c.getPackageManager().getApplicationInfo(pkg, 0).uid; } catch (Throwable t) { return -1; }
    }

    /** RAM freed by the last prepare(), for the launcher toast. */
    public static volatile long lastFreed;

    private static String orOk(String s) { return s.isEmpty() ? "ok" : s; }
}
