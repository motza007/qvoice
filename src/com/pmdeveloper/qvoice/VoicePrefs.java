package com.pmdeveloper.qvoice;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent user toggles for QVoice Transcription & Minutes generation.
 */
public final class VoicePrefs {
    private static final String PREFS = "qvoice_asr_prefs";
    private static final String KEY_SUMMARY = "enable_summary";
    private static final String KEY_FILTER_FILLERS = "filter_fillers";
    private static final String KEY_SEPARATE_SPEAKERS = "separate_speakers";

    private VoicePrefs() {}

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isSummaryEnabled(Context ctx) {
        return ctx == null || sp(ctx).getBoolean(KEY_SUMMARY, true);
    }

    public static void setSummaryEnabled(Context ctx, boolean v) {
        if (ctx != null) sp(ctx).edit().putBoolean(KEY_SUMMARY, v).apply();
    }

    public static boolean isFilterFillersEnabled(Context ctx) {
        return ctx == null || sp(ctx).getBoolean(KEY_FILTER_FILLERS, true);
    }

    public static void setFilterFillersEnabled(Context ctx, boolean v) {
        if (ctx != null) sp(ctx).edit().putBoolean(KEY_FILTER_FILLERS, v).apply();
    }

    public static boolean isSeparateSpeakersEnabled(Context ctx) {
        return ctx == null || sp(ctx).getBoolean(KEY_SEPARATE_SPEAKERS, true);
    }

    public static void setSeparateSpeakersEnabled(Context ctx, boolean v) {
        if (ctx != null) sp(ctx).edit().putBoolean(KEY_SEPARATE_SPEAKERS, v).apply();
    }
}
