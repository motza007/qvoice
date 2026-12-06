package com.pmdeveloper.qvoice;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * Dimensional 3D Liquid Glass (Velvet Midnight Indigo-Violet Studio / Soft Pearl Violet) Design Tokens for QVoice.
 */
public final class VoiceTheme {
    public static final int DARK_BG = Color.parseColor("#0B0B1D");
    public static final int LIGHT_BG = Color.parseColor("#F4F2FE");

    public static final int DARK_TEXT = Color.parseColor("#F8FAFC");
    public static final int LIGHT_TEXT = Color.parseColor("#111026");
    public static final int DARK_MUTED = Color.parseColor("#B8B8D9");
    public static final int LIGHT_MUTED = Color.parseColor("#52527A");

    public static final int ACCENT_VIOLET = Color.parseColor("#7C3AED");
    public static final int ACCENT_CYAN = Color.parseColor("#06B6D4");
    public static final int ACCENT_ROSE = Color.parseColor("#F43F5E");
    public static final int ACCENT_MINT = Color.parseColor("#10B981");

    private VoiceTheme() {}

    public static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static int bg(boolean light) { return light ? LIGHT_BG : DARK_BG; }
    public static int textPrimary(boolean light) { return light ? LIGHT_TEXT : DARK_TEXT; }
    public static int textMuted(boolean light) { return light ? LIGHT_MUTED : DARK_MUTED; }
    public static int primary(boolean light) { return light ? Color.parseColor("#6D28D9") : Color.parseColor("#A78BFA"); }
    public static int cyan(boolean light) { return light ? Color.parseColor("#0891B2") : Color.parseColor("#22D3EE"); }
    public static int amberTxt(boolean light) { return light ? Color.parseColor("#B45309") : Color.parseColor("#FDE68A"); }

    public static Drawable glassSurface(Context ctx, int radiusDp, boolean light) {
        float r = dp(ctx, radiusDp);
        int[] baseCols = light
                ? new int[]{ Color.parseColor("#D8FFFFFF"), Color.parseColor("#AAFAF8FF") }
                : new int[]{ Color.parseColor("#3E232152"), Color.parseColor("#24141333") };
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, baseCols);
        base.setCornerRadius(r);
        base.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#F2FFFFFF") : Color.parseColor("#52FFFFFF"));

        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#66FFFFFF"), Color.parseColor("#00FFFFFF"), Color.parseColor("#00FFFFFF") }
                        : new int[]{ Color.parseColor("#28FFFFFF"), Color.parseColor("#00FFFFFF"), Color.parseColor("#00FFFFFF") });
        sheen.setCornerRadius(r);

        return new LayerDrawable(new Drawable[]{ base, sheen });
    }

    public static void applyGlassDepth(View v, int radiusDp, boolean light, int elevationDp) {
        v.setBackground(glassSurface(v.getContext(), radiusDp, light));
        v.setElevation(dp(v.getContext(), elevationDp));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = light ? Color.parseColor("#3A6D28D9") : Color.parseColor("#77000000");
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    public static void attachPressScale(View v) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            }
            return false;
        });
    }

    public static GradientDrawable modalSurface(Context ctx, int radiusDp, boolean light) {
        int[] fills = light
                ? new int[]{ Color.parseColor("#FAFFFFFF"), Color.parseColor("#F6F5F3FF") }
                : new int[]{ Color.parseColor("#F6141430"), Color.parseColor("#F41B193D") };
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, fills);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FFDEDAF5") : Color.parseColor("#55FFFFFF"));
        return gd;
    }

    public static GradientDrawable modalInput(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setColor(light ? Color.parseColor("#F1EEFC") : Color.parseColor("#EB23214A"));
        gd.setStroke(Math.max(1, dp(ctx, 1)), light ? Color.parseColor("#D5CEF2") : Color.parseColor("#44FFFFFF"));
        return gd;
    }

    public static GradientDrawable luminousPill(Context ctx, int radiusDp) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor("#6D28D9"), Color.parseColor("#7C3AED"), Color.parseColor("#06B6D4") });
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(2, dp(ctx, 1)), Color.parseColor("#88FFFFFF"));
        return gd;
    }

    public static GradientDrawable solidPill(Context ctx, int radiusDp, int fillColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setColor(fillColor);
        gd.setStroke(Math.max(1, dp(ctx, 1)), Color.parseColor("#55FFFFFF"));
        return gd;
    }

    public static GradientDrawable mutedPill(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setColor(light ? Color.parseColor("#9CFFFFFF") : Color.parseColor("#2AFFFFFF"));
        gd.setStroke(Math.max(1, dp(ctx, 1)), light ? Color.parseColor("#DCFFFFFF") : Color.parseColor("#38FFFFFF"));
        return gd;
    }

    public static GradientDrawable amberBento(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                light
                        ? new int[]{ Color.parseColor("#D8FEF3C7"), Color.parseColor("#BAFDE68A") }
                        : new int[]{ Color.parseColor("#58F59E0B"), Color.parseColor("#38D97706") });
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#EEFFFFFF") : Color.parseColor("#66FBBF24"));
        return gd;
    }

    public static Drawable floatingDockBg(Context ctx, boolean light) {
        int[] fills = light
                ? new int[]{ Color.parseColor("#E6FFFFFF"), Color.parseColor("#C8F1EEFF") }
                : new int[]{ Color.parseColor("#601F1D47"), Color.parseColor("#4811102B") };
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, fills);
        gd.setCornerRadius(dp(ctx, 28));
        gd.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FAFFFFFF") : Color.parseColor("#5CFFFFFF"));
        return gd;
    }

    public static ImageView vectorIcon(Context ctx, int resId, int sizeDp, int tintColor) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(resId);
        iv.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
        int px = dp(ctx, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return iv;
    }
}
