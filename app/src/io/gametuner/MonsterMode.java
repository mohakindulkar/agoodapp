package io.gametuner;

import android.content.Context;

import java.util.HashMap;
import java.util.Map;

/**
 * Switches a phone's own performance mode (e.g. iQOO Monster mode) on for the game session.
 *
 * The setting behind it isn't documented, so the app learns it: snapshot all system settings,
 * the user turns the mode ON, snapshot, the user turns it OFF, snapshot. Keys that flipped with
 * the mode and came back afterwards are the mode's switch. Saved as lines "ns\tkey\ton\toff".
 */
final class MonsterMode {
    private MonsterMode() {}

    private static final String[] NS = {"system", "secure", "global"};

    /** All settings as "ns:key" -> value. */
    static Map<String, String> snapshot() {
        Map<String, String> m = new HashMap<String, String>();
        for (String ns : NS) {
            for (String line : Sh.run("settings list " + ns).split("\n")) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                m.put(ns + ":" + line.substring(0, eq), line.substring(eq + 1));
            }
        }
        return m;
    }

    /** Keys whose value changed between off1 -> on and went back on -> off2. */
    static String learn(Map<String, String> off1, Map<String, String> on, Map<String, String> off2) {
        StringBuilder sb = new StringBuilder();
        java.util.Set<String> keys = new java.util.HashSet<String>(on.keySet());
        keys.addAll(off1.keySet());
        for (String k : keys) {
            String a = off1.get(k), b = on.get(k), c = off2.get(k);
            if (eq(a, b) || !eq(a, c)) continue;          // must change, then come back
            if (b == null) continue;                       // the mode's "on" value must exist
            String low = k.toLowerCase();
            if (low.contains("time") || low.contains("stamp") || low.contains("count")) continue;   // clocks, counters
            int colon = k.indexOf(':');
            sb.append(k, 0, colon).append('\t').append(k.substring(colon + 1)).append('\t')
              .append(b).append('\t').append(a == null ? "\u0000" : a).append('\n');
        }
        return sb.toString();
    }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }

    /** Readable list of learned keys. */
    static String describe(String learned) {
        StringBuilder sb = new StringBuilder();
        for (String l : learned.split("\n")) {
            String[] f = l.split("\t", -1);
            if (f.length < 4) continue;
            sb.append(f[1]).append(" → ").append(f[2]).append('\n');
        }
        return sb.toString().trim();
    }

    /** Session start: remember current values, switch the mode on. */
    static void on(Context c, Boost.Log log) {
        Prefs p = new Prefs(c);
        String learned = p.monsterKeys();
        if (!p.monster() || learned.isEmpty()) return;
        StringBuilder saved = new StringBuilder(p.monsterSaved());
        boolean save = saved.length() == 0;
        StringBuilder cmd = new StringBuilder();
        for (String l : learned.split("\n")) {
            String[] f = l.split("\t", -1);
            if (f.length < 4) continue;
            if (save) {
                String cur = Sh.run("settings get " + f[0] + " " + Sh.q(f[1])).trim();
                saved.append(f[0]).append('\t').append(f[1]).append('\t').append(cur).append('\n');
            }
            cmd.append("settings put ").append(f[0]).append(' ').append(Sh.q(f[1])).append(' ').append(Sh.q(f[2])).append(';');
        }
        p.monsterSaved(saved.toString());   // saved first, so a crash can still be undone
        Sh.run(cmd + "true");
        log.log("Monster mode on");
    }

    /** Session end: put the saved values back. */
    static void restore(Context c) {
        Prefs p = new Prefs(c);
        String saved = p.monsterSaved();
        if (saved.isEmpty()) return;
        StringBuilder cmd = new StringBuilder();
        for (String l : saved.split("\n")) {
            String[] f = l.split("\t", -1);
            if (f.length < 3) continue;
            if (f[2].isEmpty() || f[2].equals("null")) cmd.append("settings delete ").append(f[0]).append(' ').append(Sh.q(f[1])).append(';');
            else cmd.append("settings put ").append(f[0]).append(' ').append(Sh.q(f[1])).append(' ').append(Sh.q(f[2])).append(';');
        }
        Sh.run(cmd + "true");
        p.monsterSaved("");
    }
}
