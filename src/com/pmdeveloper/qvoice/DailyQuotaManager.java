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
    private static final String KEY_BONUS = "quota_bonus";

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

    public static int getBonusToday(Context ctx) {
        if (ctx == null) return 0;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!todayKey().equals(sp.getString(KEY_DATE, ""))) return 0;
        return Math.max(0, sp.getInt(KEY_BONUS, 0));
    }

    public static void grantBonus(Context ctx, int bonus) {
        if (ctx == null || bonus <= 0) return;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String today = todayKey();
        int curUsed = today.equals(sp.getString(KEY_DATE, "")) ? Math.max(0, sp.getInt(KEY_USED, 0)) : 0;
        int curBonus = today.equals(sp.getString(KEY_DATE, "")) ? Math.max(0, sp.getInt(KEY_BONUS, 0)) : 0;
        sp.edit().putString(KEY_DATE, today).putInt(KEY_USED, curUsed).putInt(KEY_BONUS, curBonus + bonus).apply();
    }

    public static int getRemaining(Context ctx, boolean isPro) {
        if (isPro) return Integer.MAX_VALUE;
        return Math.max(0, FREE_DAILY_LIMIT + getBonusToday(ctx) - getUsedToday(ctx));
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
