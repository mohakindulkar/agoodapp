package io.gametuner;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

public final class Prefs {
    public static final String DEFAULT_GAME = "com.activision.callofduty.shooter";

    public static final int STRETCH_OFF = 0;
    public static final int STRETCH_RESIZE = 1;   // Method A: launch narrow, widen while game runs
    public static final int STRETCH_DISPLAY = 2;  // Method B: SurfaceFlinger projection stretch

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

    public int stretchMode() { return p.getInt("smode", STRETCH_OFF); }
    public void stretchMode(int v) { p.edit().putInt("smode", v).apply(); }

    /** How much wider, in percent (e.g. 10 = 10% horizontal stretch). */
    public int stretch() { return p.getInt("stretch", 10); }
    public void stretch(int v) { p.edit().putInt("stretch", v).apply(); }

    /** wm size override that existed before we touched it ("" = none). */
    public String savedSize() { return p.getString("savedSize", null); }
    public void savedSize(String v) { p.edit().putString("savedSize", v).apply(); }
}
