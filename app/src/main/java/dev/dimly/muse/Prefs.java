package dev.dimly.muse;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    static final int MAX_LEVEL = 90;
    private static final String NAME = "dimly";

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return get(c).getBoolean("enabled", false);
    }

    static void setEnabled(Context c, boolean v) {
        get(c).edit().putBoolean("enabled", v).apply();
    }

    static int level(Context c) {
        return clamp(get(c).getInt("level", 40));
    }

    static void setLevel(Context c, int v) {
        get(c).edit().putInt("level", clamp(v)).apply();
    }

    static boolean minBrightness(Context c) {
        return get(c).getBoolean("min_brightness", false);
    }

    static void setMinBrightness(Context c, boolean v) {
        get(c).edit().putBoolean("min_brightness", v).apply();
    }

    static boolean shizukuMode(Context c) {
        return get(c).getBoolean("shizuku_mode", false);
    }

    static void setShizukuMode(Context c, boolean v) {
        get(c).edit().putBoolean("shizuku_mode", v).apply();
    }

    static int clamp(int v) {
        return Math.max(0, Math.min(MAX_LEVEL, v));
    }
}
