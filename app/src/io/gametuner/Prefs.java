package io.gametuner;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

public final class Prefs {
    public static final String DEFAULT_GAME = "com.activision.callofduty.shooter";

    private final SharedPreferences p;

    public Prefs(Context c) {
        p = c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    public String game() { return p.getString("game", DEFAULT_GAME); }
    public void game(String v) { p.edit().putString("game", v.trim()).apply(); }

    /** Render scale in percent; 100 = off. */
    public int scale() { return p.getInt("scale", 70); }
    public void scale(int v) { p.edit().putInt("scale", v).apply(); }

    public boolean clean() { return p.getBoolean("clean", true); }
    public void clean(boolean v) { p.edit().putBoolean("clean", v).apply(); }

    public Set<String> whitelist() { return new HashSet<String>(p.getStringSet("wl", new HashSet<String>())); }
    public void whitelist(Set<String> v) { p.edit().putStringSet("wl", new HashSet<String>(v)).apply(); }

    public boolean fps() { return p.getBoolean("fps", true); }
    public void fps(boolean v) { p.edit().putBoolean("fps", v).apply(); }

    /** Wide (stretched) game while it is on screen. */
    public boolean wide() { return p.getBoolean("wide", p.getInt("smode", 0) == 2); }
    public void wide(boolean v) { p.edit().putBoolean("wide", v).apply(); }

    /** How much wider, in percent (e.g. 10 = 10% horizontal stretch). */
    public int stretch() { return p.getInt("stretch", 20); }
    public void stretch(int v) { p.edit().putInt("stretch", v).apply(); }

    /** wm size override that existed before we touched it ("" = none). */
    public String savedSize() { return p.getString("savedSize", null); }
    public void savedSize(String v) { p.edit().putString("savedSize", v).apply(); }

    public String fpsDiag() { return p.getString("fpsdiag", ""); }
    public void fpsDiag(String v) { p.edit().putString("fpsdiag", v).apply(); }

    /** Apps kept closed for the whole session (background running blocked). */
    public Set<String> blacklist() { return new HashSet<String>(p.getStringSet("bl", new HashSet<String>())); }
    public void blacklist(Set<String> v) { p.edit().putStringSet("bl", new HashSet<String>(v)).apply(); }

    /** Apps whose background running we blocked and must allow again ("" = none). */
    public Set<String> blockedNow() { return new HashSet<String>(p.getStringSet("blockedNow", new HashSet<String>())); }
    public void blockedNow(Set<String> v) { p.edit().putStringSet("blockedNow", new HashSet<String>(v)).apply(); }

    /** Re-send touches that start in the side strips while stretched (fixes edge buttons + back swipe). */
    public boolean edgeFix() { return p.getBoolean("edgeFix", true); }
    public void edgeFix(boolean v) { p.edit().putBoolean("edgeFix", v).apply(); }

    /** Use the other landscape direction for edge touches, if they land on the wrong side. */
    public boolean edgeFlip() { return p.getBoolean("edgeFlip", false); }
    public void edgeFlip(boolean v) { p.edit().putBoolean("edgeFlip", v).apply(); }

    /** Low-ping Wi-Fi during the session. On by default. */
    public boolean lowPing() { return p.getBoolean("lowPing", true); }
    public void lowPing(boolean v) { p.edit().putBoolean("lowPing", v).apply(); }

    /** Scan settings saved before lowPing changed them ("wifiAlways,bleAlways"); empty = nothing to restore. */
    public String netSaved() { return p.getString("netSaved", ""); }
    public void netSaved(String v) { p.edit().putString("netSaved", v).apply(); }

    /** Learned performance-mode settings ("ns\tkey\ton\toff" lines) and whether to use them. */
    public String monsterKeys() { return p.getString("monsterKeys", ""); }
    public void monsterKeys(String v) { p.edit().putString("monsterKeys", v).apply(); }
    public boolean monster() { return p.getBoolean("monster", true); }
    public void monster(boolean v) { p.edit().putBoolean("monster", v).apply(); }
    /** Values before the session changed them; empty = nothing to restore. */
    public String monsterSaved() { return p.getString("monsterSaved", ""); }
    public void monsterSaved(String v) { p.edit().putString("monsterSaved", v).apply(); }

    /** Overlay docked at top centre (FPS only). */
    public boolean docked() { return p.getBoolean("dock", false); }
    public void docked(boolean v) { p.edit().putBoolean("dock", v).apply(); }

    public boolean haptics() { return p.getBoolean("haptics", false); }
    public void haptics(boolean v) { p.edit().putBoolean("haptics", v).apply(); }

    /** true = Material You colors from the wallpaper, false = fixed Expressive palette. */
    public boolean dynamicColor() { return p.getBoolean("dyn", true); }
    public void dynamicColor(boolean v) { p.edit().putBoolean("dyn", v).apply(); }
}
