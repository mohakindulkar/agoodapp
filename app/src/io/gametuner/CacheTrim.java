package io.gametuner;

import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Process;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The only way the app clears caches: Android's own "pm trim-caches" for all apps (never "pm clear",
 * which wipes app data). Per-app "pm clear --cache-only" hangs forever on some phones (vivo OS 6),
 * so it isn't used. The trim runs once, with output to /dev/null so nothing can hold our pipe open,
 * capped at 30 s, and the real space freed is measured before and after. One clear at a time.
 */
final class CacheTrim {
    private CacheTrim() {}

    static final long BUSY = Long.MIN_VALUE;   // another clear is already running
    static final long FAILED = -1;            // timed out, or freed nothing measurable

    private static final AtomicBoolean running = new AtomicBoolean();
    private static final long MIN_PROOF = 1024 * 1024;   // need ≥1 MB of cache to judge whether it works

    /** Total cache bytes of all installed apps, the same numbers Settings shows. */
    static long totalCache(Context c) {
        StorageStatsManager ssm = (StorageStatsManager) c.getSystemService(Context.STORAGE_STATS_SERVICE);
        long t = 0;
        for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(0)) {
            try { t += ssm.queryStatsForPackage(ai.storageUuid, ai.packageName, Process.myUserHandle()).getCacheBytes(); }
            catch (Throwable ignored) { }
        }
        return t;
    }

    /** Call off the main thread. Returns bytes really freed (> 0), FAILED, or BUSY. */
    static long trim(Context c) {
        if (!running.compareAndSet(false, true)) return BUSY;
        try {
            long before = totalCache(c);
            // Sh.run drains the output, and kills the process if the whole thing passes 35 s.
            String r = Sh.run("timeout 30 pm trim-caches 4096G >/dev/null 2>&1; echo rc=$?", 35_000);
            long after = totalCache(c);
            long freed = before - after;
            boolean finished = r.contains("rc=0");
            Prefs p = new Prefs(c);
            if (freed > 0 && finished) p.trimState(1);
            else if (before >= MIN_PROOF || !finished) p.trimState(0);   // had cache to clear, but didn't (or hung)
            return freed > 0 ? freed : FAILED;
        } finally {
            running.set(false);
        }
    }

    /** False once a trim was seen not to work on this phone: then apps are cleared from Settings by hand. */
    static boolean supported(Context c) { return new Prefs(c).trimState() != 0; }
}
