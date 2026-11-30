package com.muhammedcy.akhris;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/** Reader and app settings. */
public class Prefs {

    public static final String[] MODES = {"Day", "Night", "Night contrast", "Sepia", "Sepia contrast", "Twilight", "Console"};
    // bg, text, link
    public static final String[][] COLORS = {
            {"#FFFFFF", "#222222", "#1565C0"},
            {"#000000", "#A8A8A8", "#6FA8DC"},
            {"#000000", "#FFFFFF", "#7FB6FF"},
            {"#F0DFC6", "#5B4636", "#1F5F7A"},
            {"#F0DFC6", "#000000", "#0B4F6C"},
            {"#232C3D", "#B4C0D4", "#7FB6FF"},
            {"#000000", "#33FF66", "#66FFFF"},
    };

    public static final String[] FONTS = {"Serif", "Sans-serif", "Sans-serif light", "Condensed", "Monospace", "Cursive", "Casual", "Original (book's font)"};
    private static final String[] FONT_CSS = {
            "serif", "sans-serif", "sans-serif-light", "sans-serif-condensed", "monospace", "cursive", "casual", ""};

    public static final String[] ALIGNS = {"Original", "Left", "Justify", "Original + Hyphenation", "Justify + Hyphenation"};
    public static final String[] FLIPS = {"Horizontal (slide)", "Horizontal (no animation)"};

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    public static int geti(Context c, String k, int d) {
        return sp(c).getInt(k, d);
    }

    public static void puti(Context c, String k, int v) {
        sp(c).edit().putInt(k, v).apply();
    }

    public static boolean getb(Context c, String k, boolean d) {
        return sp(c).getBoolean(k, d);
    }

    public static void putb(Context c, String k, boolean v) {
        sp(c).edit().putBoolean(k, v).apply();
    }

    public static String gets(Context c, String k, String d) {
        return sp(c).getString(k, d);
    }

    public static void puts(Context c, String k, String v) {
        sp(c).edit().putString(k, v).apply();
    }

    public static float getf(Context c, String k, float d) {
        return sp(c).getFloat(k, d);
    }

    public static void putf(Context c, String k, float v) {
        sp(c).edit().putFloat(k, v).apply();
    }

    public static int mode(Context c) {
        return Math.max(0, Math.min(MODES.length - 1, geti(c, "mode", 3)));
    }

    public static boolean isNight(int mode) {
        return mode == 1 || mode == 2 || mode == 5 || mode == 6;
    }

    public static int color(String hex) {
        return android.graphics.Color.parseColor(hex);
    }

    public static String cfgJson(Context c, float density, String lang) {
        try {
            int mode = mode(c);
            JSONObject o = new JSONObject();
            o.put("bg", COLORS[mode][0]);
            o.put("fg", COLORS[mode][1]);
            o.put("link", COLORS[mode][2]);
            o.put("font", FONT_CSS[Math.max(0, Math.min(FONT_CSS.length - 1, geti(c, "font", 0)))]);
            o.put("size", geti(c, "size", 20));
            int w = geti(c, "weight", 25);
            o.put("weight", 300 + Math.round(w / 100f * 4f) * 100);
            o.put("lh", geti(c, "lh", 120) / 100.0);
            o.put("align", geti(c, "align", 3));
            o.put("two", getb(c, "two", false));
            o.put("margin", getb(c, "margins", true) ? 20 : 6);
            o.put("top", 28);
            o.put("bottom", 30);
            o.put("anim", geti(c, "flip", 0) == 0);
            o.put("lang", lang == null ? "" : lang);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }
}
