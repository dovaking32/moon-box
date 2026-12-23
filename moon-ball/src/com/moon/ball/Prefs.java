package com.moon.ball;

import android.content.Context;
import android.content.SharedPreferences;

/** v9 settings, shared by MainActivity tabs, OverlayService, BallView, ChatPanel. */
public final class Prefs {
    public static final String FILE = "moon_ball_settings";
    public static final int THEME_DARK = 0;
    public static final int THEME_PURPLE = 1;
    public static final int THEME_BLACK = 2;

    private Prefs() {}

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean activityOn(Context c, int act) {
        return sp(c).getBoolean("act_" + act, true);
    }

    public static void setActivity(Context c, int act, boolean on) {
        sp(c).edit().putBoolean("act_" + act, on).apply();
    }

    /** Minutes idle before brief sleep; 0 = never sleep. */
    public static int sleepMinutes(Context c) {
        return sp(c).getInt("sleep_min", 3);
    }

    public static int ballSizeDp(Context c) {
        return sp(c).getInt("ball_size", 76);
    }

    /** 50..200, percent of normal idle-activity speed. */
    public static int speedPercent(Context c) {
        return sp(c).getInt("speed", 100);
    }

    public static boolean moodRim(Context c) { return sp(c).getBoolean("mood_rim", true); }
    public static boolean notebook(Context c) { return sp(c).getBoolean("notebook", true); }
    public static boolean autoStart(Context c) { return sp(c).getBoolean("autostart", true); }
    public static boolean peek(Context c) { return sp(c).getBoolean("peek", true); }
    public static int theme(Context c) { return sp(c).getInt("theme", THEME_DARK); }

    public static String ggufName(Context c) { return sp(c).getString("gguf_name", ""); }
    public static void setGgufName(Context c, String name) {
        sp(c).edit().putString("gguf_name", name == null ? "" : name).apply();
    }
}
