package com.example.lynkwatch.probe;

import android.content.Context;
import android.content.SharedPreferences;

public final class ProbePrefs {
    private static final String FILE = "probe_prefs";
    private static final String TARGET_PACKAGE = "target_package";
    private static final String TARGET_LABEL = "target_label";
    private static final String TARGET_VERSION = "target_version";
    private static final String WIDGET_ID = "widget_id";
    private static final String ACTIVE = "session_active";
    private static final String SESSION_STARTED_AT = "session_started_at";

    private ProbePrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String getTargetPackage(Context context) {
        return prefs(context).getString(TARGET_PACKAGE, "");
    }

    public static String getTargetLabel(Context context) {
        return prefs(context).getString(TARGET_LABEL, "");
    }

    public static String getTargetVersion(Context context) {
        return prefs(context).getString(TARGET_VERSION, "");
    }

    public static void setTarget(Context context, String packageName, String label, String version) {
        prefs(context).edit()
                .putString(TARGET_PACKAGE, packageName)
                .putString(TARGET_LABEL, label)
                .putString(TARGET_VERSION, version)
                .apply();
    }

    public static int getWidgetId(Context context) {
        return prefs(context).getInt(WIDGET_ID, -1);
    }

    public static void setWidgetId(Context context, int widgetId) {
        prefs(context).edit().putInt(WIDGET_ID, widgetId).apply();
    }

    public static void clearWidgetId(Context context) {
        prefs(context).edit().remove(WIDGET_ID).apply();
    }

    public static boolean isSessionActive(Context context) {
        return prefs(context).getBoolean(ACTIVE, false);
    }

    public static long getSessionStartedAt(Context context) {
        return prefs(context).getLong(SESSION_STARTED_AT, 0L);
    }

    public static void beginSession(Context context, long startedAt) {
        prefs(context).edit()
                .putBoolean(ACTIVE, true)
                .putLong(SESSION_STARTED_AT, startedAt)
                .apply();
    }

    public static void endSession(Context context) {
        prefs(context).edit()
                .putBoolean(ACTIVE, false)
                .remove(SESSION_STARTED_AT)
                .apply();
    }
}
