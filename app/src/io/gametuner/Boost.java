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
        if (p.savedSize() == null) p.savedSize(overrideSize());
        int longSide = Math.round(ph[1] / (1f + p.stretch() / 100f));
        longSide -= longSide % 2;
        String size = ph[0] + "x" + longSide;
        log.log("wm size " + size + "  " + Sh.run("wm size " + size));
        return true;
    }

    /** Puts the screen size back to what it was before GameTuner changed it. */
    public static void restoreSize(Context c, Log log) {
        Prefs p = new Prefs(c);
        String saved = p.savedSize();
        String r = (saved == null || saved.isEmpty()) ? Sh.run("wm size reset") : Sh.run("wm size " + saved);
        p.savedSize(null);
        log.log("Display size restored " + r);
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
    }

    public static void resetScale(Context c, Log log) {
        String g = Sh.q(new Prefs(c).game());
        log.log("reset: " + orOk(Sh.run("cmd game reset " + g)));
    }

    // ---------- cleaner ----------

    public static void cleanApps(Context c, Log log) {
        Prefs p = new Prefs(c);
        Set<String> keep = p.whitelist();
        keep.add(c.getPackageName());
        keep.add(p.game());
        keep.add("moe.shizuku.privileged.api");
        String ime = Sh.run("settings get secure default_input_method");
        if (ime.contains("/")) keep.add(ime.substring(0, ime.indexOf('/')));
        String home = Sh.run("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1");
        if (home.contains("/")) keep.add(home.substring(0, home.indexOf('/')));

        Set<String> running = new HashSet<String>();
        for (String name : Sh.run("ps -A -o NAME").split("\n")) {
            name = name.trim();
            int colon = name.indexOf(':');
            running.add(colon > 0 ? name.substring(0, colon) : name);
        }
        StringBuilder cmd = new StringBuilder();
        int n = 0;
        for (String line : Sh.run("pm list packages -3").split("\n")) {
            if (!line.startsWith("package:")) continue;
            String pkg = line.substring(8).trim();
            if (keep.contains(pkg) || !running.contains(pkg)) continue;
            cmd.append("am force-stop ").append(Sh.q(pkg)).append(";");
            n++;
        }
        cmd.append("am kill-all");
        Sh.run(cmd.toString());
        log.log("Closed " + n + " running apps (+ cleared cached processes)");
    }

    // ---------- permissions for ourselves ----------

    public static void selfGrant(Context c) {
        String me = c.getPackageName();
        Sh.run("appops set " + me + " SYSTEM_ALERT_WINDOW allow; appops set " + me
                + " GET_USAGE_STATS allow; pm grant " + me + " android.permission.POST_NOTIFICATIONS");
    }

    /** The whole pre-launch routine. Returns false if Shizuku is not usable. */
    public static boolean prepare(Context c, Log log) {
        if (!Sh.ready()) { log.log("Shizuku not running or not granted"); return false; }
        Prefs p = new Prefs(c);
        selfGrant(c);
        log.log("Stopping game so new settings apply...");
        Sh.run("am force-stop " + Sh.q(p.game()));
        if (p.clean()) cleanApps(c, log);
        applyScale(c, log);
        if (p.wide()) applyNarrow(c, log);
        return true;
    }

    private static String orOk(String s) { return s.isEmpty() ? "ok" : s; }
}
