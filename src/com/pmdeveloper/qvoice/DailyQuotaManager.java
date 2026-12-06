package com.pmdeveloper.qvoice;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Offline daily transcription quota manager for Free tier (5 transcripts/day).
 */
public final class DailyQuotaManager {
    public static final int FREE_DAILY_LIMIT = 5;
    private static final String PREFS = "qvoice_quota_prefs";
    private static final String KEY_DATE = "quota_date";
    private static final String KEY_USED = "quota_used";

    private DailyQuotaManager() {}

    private static String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static int getUsedToday(Context ctx) {
        if (ctx == null) return 0;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!todayKey().equals(sp.getString(KEY_DATE, ""))) return 0;
        return Math.max(0, sp.getInt(KEY_USED, 0));
    }

    public static int getRemaining(Context ctx, boolean isPro) {
        if (isPro) return Integer.MAX_VALUE;
        return Math.max(0, FREE_DAILY_LIMIT - getUsedToday(ctx));
    }

    public static boolean canTranscribe(Context ctx, boolean isPro) {
        return isPro || getRemaining(ctx, false) > 0;
    }

    public static void consumeOne(Context ctx, boolean isPro) {
        if (ctx == null || isPro) return;
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_DATE, todayKey()).putInt(KEY_USED, getUsedToday(ctx) + 1).apply();
    }
}
