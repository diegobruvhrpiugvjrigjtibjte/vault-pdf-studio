package com.vaultsemplice.kit;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.util.TypedValue;
import java.util.Map;

/** Language, look and measures. The two choices of the person are the only thing that is kept. */
public final class Kit {
    private Kit() { }
    public static String lang = "en", look = "system"; private static Context app; private static float density = 1;

    public static void start(Context c) { if (app != null) { density = c.getResources().getDisplayMetrics().density; return; } app = c.getApplicationContext(); density = c.getResources().getDisplayMetrics().density; var p = app.getSharedPreferences("preferences", Context.MODE_PRIVATE); lang = "it".equals(p.getString("language", "en")) ? "it" : "en"; var l = p.getString("theme", "system"); look = "light".equals(l) || "dark".equals(l) ? l : "system"; }
    public static void choose(String newLang, String newLook) { if (newLang != null) lang = newLang; if (newLook != null) look = newLook; app.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putString("language", lang).putString("theme", look).apply(); }
    public static Context app() { return app; }
    public static boolean it() { return lang.equals("it"); }
    /** The same sentence in the two languages. */
    public static String T(String en, String it) { return it() ? it : en; }
    public static String N(int n, String one, String many) { return n == 1 ? one : many; }
    public static int dp(double v) { return (int) Math.round(v * density); }
    public static float sp(Context c, double v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, (float) v, c.getResources().getDisplayMetrics()); }

    public static boolean dark() { return look.equals("dark") || look.equals("system") && (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }
    private static final Map<String, String[]> COLOURS = Map.ofEntries(
        e("Bg", "#FFFFFF", "#0A0E16"), e("Panel", "#FFFFFF", "#101623"), e("Alt", "#F6F7F9", "#0D121D"), e("Text", "#0B1220", "#E9EDF5"), e("Muted", "#566074", "#9AA5BA"),
        e("Accent", "#1F5EFF", "#6B97FF"), e("AccentDark", "#1747C9", "#4F7DF0"), e("AccentSoft", "#EAF0FF", "#15233F"), e("OnAccent", "#FFFFFF", "#07101F"), e("Line", "#E2E6EC", "#212B3D"), e("BorderStrong", "#CFD5DF", "#2F3B52"),
        e("Ok", "#0F7B4F", "#4ADE80"), e("Bad", "#C2352F", "#F87171"), e("Warn", "#9A5B00", "#FBBF24"), e("WarnSoft", "#FFF6E6", "#2A1D0B"), e("Toast", "#0B1220", "#E9EDF5"), e("ToastText", "#FFFFFF", "#0B1220"), e("ToastIcon", "#4ADE80", "#0F7B4F"), e("Shade", "#730B1220", "#99000000"));
    private static Map.Entry<String, String[]> e(String k, String l, String d) { return Map.entry(k, new String[]{l, d}); }
    /** A colour by its name, or written as #rrggbb. */
    public static int c(String k) { if (k.startsWith("#")) return hex(k); var v = COLOURS.get(k); if (v == null) throw new IllegalArgumentException(k); return Color.parseColor(v[dark() ? 1 : 0]); }
    public static int hex(String s) { try { return Color.parseColor(s == null || s.isEmpty() ? "#000000" : s); } catch (IllegalArgumentException e) { return Color.BLACK; } }
    public static String hex(int c) { return String.format("#%06x", c & 0xFFFFFF); }
}
