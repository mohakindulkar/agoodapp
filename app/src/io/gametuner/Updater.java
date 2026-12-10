package io.gametuner;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

/**
 * Update check against the public repo (only on demand: fetches a tiny text file, sends nothing).
 * Installs through Shizuku with "pm install", after checking the download is this app, newer,
 * and signed with the same key as the installed copy.
 */
final class Updater {
    private Updater() {}

    private static final String BASE = "https://raw.githubusercontent.com/mohakindulkar/agoodapp/HEAD/dist/";

    interface Progress { void on(int percent); }

    /** {versionCode, versionName} of the latest build, or null if it couldn't be read. */
    static String[] latest() {
        HttpURLConnection h = null;
        try {
            h = open(BASE + "version.txt?t=" + System.currentTimeMillis());
            if (h.getResponseCode() != 200) return null;
            String line = new BufferedReader(new InputStreamReader(h.getInputStream())).readLine();
            if (line == null) return null;
            String[] f = line.trim().split("\\s+", 2);
            Integer.parseInt(f[0]);
            return new String[]{f[0], f.length > 1 ? f[1] : f[0]};
        } catch (Throwable t) {
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    static int current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (Throwable t) { return 0; }
    }

    /** Downloads, verifies and installs. Returns null on success (the app restarts), else an error message. */
    static String install(Context c, Progress prog) {
        if (!Sh.ready()) return "Start Shizuku first";
        File f = new File(c.getCacheDir(), "update.apk");
        HttpURLConnection h = null;
        try {
            h = open(BASE + "STAGE-ZTUNE.apk?t=" + System.currentTimeMillis());
            if (h.getResponseCode() != 200) return "Download failed (" + h.getResponseCode() + ")";
            long total = h.getContentLength();
            InputStream in = h.getInputStream();
            OutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[64 * 1024];
            long got = 0;
            int n, lastPct = -1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                got += n;
                int pct = total > 0 ? (int) (got * 100 / total) : -1;
                if (pct != lastPct) { lastPct = pct; prog.on(pct); }
            }
            out.close();
            in.close();
        } catch (Throwable t) {
            return "Download failed: " + t.getMessage();
        } finally {
            if (h != null) h.disconnect();
        }

        String bad = verify(c, f);
        if (bad != null) { f.delete(); return bad; }

        // pm reads the APK from stdin; the shell process outlives this app, so it also reopens it.
        try {
            Process p = Sh.spawn("pm install -r -S " + f.length() + " && am start -n "
                    + c.getPackageName() + "/.MainActivity");
            OutputStream o = p.getOutputStream();
            InputStream in = new FileInputStream(f);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            in.close();
            o.close();
            String res = readAll(p.getInputStream());
            p.waitFor();
            f.delete();
            return res.contains("Success") ? null : "Install failed: " + res.trim();
        } catch (Throwable t) {
            return null;   // usually this process being replaced mid-call: the install went through
        }
    }

    private static String verify(Context c, File f) {
        PackageManager pm = c.getPackageManager();
        PackageInfo got = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        if (got == null) return "Downloaded file is not a valid APK";
        if (!c.getPackageName().equals(got.packageName)) return "Downloaded APK is a different app";
        if (got.versionCode <= current(c)) return "Already up to date";
        try {
            PackageInfo me = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
            if (!Arrays.equals(me.signatures, got.signatures)) return "Update is signed with a different key, not installed";
        } catch (Throwable t) {
            return "Couldn't check the signature";
        }
        return null;
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(15000);
        h.setUseCaches(false);
        return h;
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(in));
        String l;
        while ((l = r.readLine()) != null) sb.append(l).append('\n');
        return sb.toString();
    }
}
