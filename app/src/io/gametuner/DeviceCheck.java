package io.gametuner;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.provider.Settings;

/**
 * Runs only when the user taps "Device check": tests each part of the app on this phone and
 * returns a plain-text report for the user to copy. Nothing is stored or sent anywhere.
 */
final class DeviceCheck {
    static String run(Context c) {
        StringBuilder sb = new StringBuilder("STAGE Z-Tune device check\n");
        String ver = "?";
        try { ver = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Throwable ignored) { }
        sb.append("App ").append(ver).append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT)
                .append(")\nROM ").append(Build.DISPLAY).append("\n\n");

        boolean ok = Sh.ready();
        line(sb, "Shizuku", ok, ok ? "uid " + Sh.run("id -u").trim() : (Sh.binderAlive() ? "running, not allowed for Z-Tune" : "not running"));
        if (!ok) return sb.append("\nStart Shizuku and allow STAGE Z-Tune, then run the check again.").toString();
        Boost.selfGrant(c);

        Prefs p = new Prefs(c);
        String game = p.game();
        try {
            PackageInfo gi = c.getPackageManager().getPackageInfo(game, 0);
            line(sb, "Game", true, game + " " + gi.versionName);
        } catch (Throwable t) {
            line(sb, "Game", false, game + " is not installed");
        }

        line(sb, "Overlay", Settings.canDrawOverlays(c), "");
        boolean usage = false;
        try {
            AppOpsManager ao = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            usage = ao.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(),
                    c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) { }
        line(sb, "Usage access", usage, "");

        String wm = Sh.run("wm size").trim().replace('\n', ' ');
        int[] ph = Boost.physicalSize();
        line(sb, "Screen size", ph != null, wm);

        String gm = Sh.run("cmd game list-modes " + Sh.q(game) + " 2>&1").trim();
        line(sb, "Game Mode", !gm.isEmpty() && !gm.toLowerCase().contains("unknown") && !gm.contains("Exception"), cut(gm, 200));

        // downscale: apply as PLAY would and show what Android reports back
        sb.append("\nDownscale test (").append(p.scale()).append("%):\n");
        StringBuilder dl = new StringBuilder();
        final StringBuilder dlog = dl;
        Boost.applyScale(c, new Boost.Log() { public void log(String s) { dlog.append("  ").append(s).append('\n'); } });
        sb.append(dl);
        sb.append("  configs: ").append(cut(Sh.run("cmd game list-configs " + Sh.q(game)).replace('\n', ' '), 400)).append('\n');
        String gd = Sh.run("dumpsys game | grep -i -A6 " + Sh.q(game));
        sb.append("  dumpsys: ").append(cut(gd.replace('\n', ' '), 500)).append('\n');
        String cmp = Sh.run("am compat enable --no-kill DOWNSCALED " + Sh.q(game) + "; am compat reset --no-kill DOWNSCALED " + Sh.q(game));
        sb.append("  compat: ").append(cut(cmp.replace('\n', ' '), 200)).append('\n');

        if (ph != null) {
            String apk = c.getApplicationInfo().sourceDir;
            String out = Sh.run("CLASSPATH=" + Sh.q(apk) + " app_process / io.gametuner.StretchMain check "
                    + ph[0] + " " + ph[1] + " 2>&1").trim();
            sb.append("\nWide / edge fix:\n").append(cut(out, 2500)).append('\n');
        }

        String np = Sh.run("cmd netpolicy get restrict-background 2>&1").trim();
        line(sb, "Data Saver control", np.contains("abled"), np);

        boolean running = !Sh.run("pidof " + Sh.q(game)).trim().isEmpty();
        if (running) sb.append('\n').append(FpsReader.diagnose(game));
        else sb.append("\nFPS: open the game and run the check again to test the FPS meter.\n");
        String last = p.fpsDiag();
        if (!last.isEmpty()) sb.append("\nLast FPS problem:\n").append(last);
        return sb.toString();
    }

    private static void line(StringBuilder sb, String name, boolean ok, String detail) {
        sb.append(ok ? "✓ " : "✗ ").append(name);
        if (!detail.isEmpty()) sb.append(": ").append(detail);
        sb.append('\n');
    }

    private static String cut(String s, int n) { return s.length() <= n ? s : s.substring(0, n) + "…"; }
}
