package com.muhammedcy.akhris;

import android.content.Context;
import android.content.SharedPreferences;

/** Only two settings: font size and color. */
public class Prefs {

    public static final String[] NAMES = {"White", "Sepia", "Gray", "Black"};
    // background, text
    public static final String[][] COLORS = {
            {"#FFFFFF", "#1A1A1A"},
            {"#F4ECD8", "#3B2F25"},
            {"#3A3A3A", "#E6E6E6"},
            {"#000000", "#BDBDBD"},
    };
    public static final int MIN_SIZE = 12, MAX_SIZE = 40;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    public static int mode(Context c) {
        return Math.max(0, Math.min(COLORS.length - 1, sp(c).getInt("color", 1)));
    }

    public static void setMode(Context c, int m) {
        sp(c).edit().putInt("color", m).apply();
    }

    public static int size(Context c) {
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, sp(c).getInt("fontsize", 20)));
    }

    public static void setSize(Context c, int s) {
        sp(c).edit().putInt("fontsize", Math.max(MIN_SIZE, Math.min(MAX_SIZE, s))).apply();
    }

    public static int ttsRate(Context c) {
        return sp(c).getInt("ttsRate", 100);
    }

    public static int ttsPitch(Context c) {
        return sp(c).getInt("ttsPitch", 100);
    }

    public static String ttsVoice(Context c) {
        return sp(c).getString("ttsVoice", "");
    }

    public static void setTts(Context c, int rate, int pitch, String voice) {
        sp(c).edit().putInt("ttsRate", rate).putInt("ttsPitch", pitch).putString("ttsVoice", voice == null ? "" : voice).apply();
    }

    public static boolean isLight(int mode) {
        return mode == 0 || mode == 1;
    }

    public static String cfg(Context c) {
        int m = mode(c);
        return "{\"bg\":\"" + COLORS[m][0] + "\",\"fg\":\"" + COLORS[m][1] + "\",\"size\":" + size(c) + "}";
    }
}
