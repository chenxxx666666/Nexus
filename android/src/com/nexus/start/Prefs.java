package com.nexus.start;

import android.content.Context;
import android.content.SharedPreferences;

/** 极小的原生侧偏好存储：网页里切主题/换搜索引擎时同步过来，浏览器和扫码页复用。 */
final class Prefs {

    private static final String FILE = "nexus";

    private Prefs() {}

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean isDark(Context context) {
        return sp(context).getBoolean("dark", false);
    }

    static void setDark(Context context, boolean value) {
        sp(context).edit().putBoolean("dark", value).apply();
    }

    static String getEngine(Context context) {
        String value = sp(context).getString("engine", "baidu");
        return value == null ? "baidu" : value;
    }

    static void setEngine(Context context, String value) {
        if (value == null) return;
        sp(context).edit().putString("engine", value).apply();
    }

    static boolean adsOn(Context context) {
        return sp(context).getBoolean("ads", true);
    }

    static void setAdsOn(Context context, boolean value) {
        sp(context).edit().putBoolean("ads", value).apply();
    }

    static boolean scriptsOn(Context context) {
        return sp(context).getBoolean("scripts", false);
    }

    static void setScriptsOn(Context context, boolean value) {
        sp(context).edit().putBoolean("scripts", value).apply();
    }

    static boolean autofillOn(Context context) {
        return sp(context).getBoolean("autofill", false);
    }

    static void setAutofillOn(Context context, boolean value) {
        sp(context).edit().putBoolean("autofill", value).apply();
    }

    static String homeUrl(Context context) {
        String value = sp(context).getString("home", "");
        return value == null ? "" : value;
    }

    static void setHomeUrl(Context context, String value) {
        sp(context).edit().putString("home", value == null ? "" : value).apply();
    }

    static String desktopHosts(Context context) {
        String value = sp(context).getString("adhosts", "");
        return value == null ? "" : value;
    }

    static void setDesktopHosts(Context context, String value) {
        sp(context).edit().putString("adhosts", value == null ? "" : value).apply();
    }
}