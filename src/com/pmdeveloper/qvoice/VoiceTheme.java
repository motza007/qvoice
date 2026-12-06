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
 * Figma Glassmorphism (node-id=1-1083) Design Tokens for QVoice:
 * Ice-Aqua to Periwinkle-Lavender atmosphere, deep indigo #352B73 ink,
 * electric violet #614AD3 accents, seamless borderless floating popup buttons,
 * and wide diffused #B3A9DE shadows.
 */
public final class VoiceTheme {
    public static final int DARK_BG = Color.parseColor("#0B0B1E");
    public static final int LIGHT_BG = Color.parseColor("#E4E7FD");

    public static final int DARK_TEXT = Color.parseColor("#F8FAFC");
    public static final int LIGHT_TEXT = Color.parseColor("#352B73");
    public static final int DARK_MUTED = Color.parseColor("#C2C2E6");
    public static final int LIGHT_MUTED = Color.parseColor("#69609E");

    public static final int ACCENT_VIOLET = Color.parseColor("#614AD3");
    public static final int ACCENT_CYAN = Color.parseColor("#5B5CE6");
    public static final int ACCENT_ROSE = Color.parseColor("#F43F5E");
    public static final int ACCENT_MINT = Color.parseColor("#10B981");

    private VoiceTheme() {}

    public static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static int bg(boolean light) { return light ? LIGHT_BG : DARK_BG; }
    public static int textPrimary(boolean light) { return light ? LIGHT_TEXT : DARK_TEXT; }
    public static int textMuted(boolean light) { return light ? LIGHT_MUTED : DARK_MUTED; }
    public static int primary(boolean light) { return light ? Color.parseColor("#614AD3") : Color.parseColor("#A78BFA"); }
    public static int cyan(boolean light) { return light ? Color.parseColor("#5B5CE6") : Color.parseColor("#22D3EE"); }
    public static int amberTxt(boolean light) { return light ? Color.parseColor("#B45309") : Color.parseColor("#FDE68A"); }

    private static Drawable smoothLayered(
            Context ctx, int radiusDp, GradientDrawable.Orientation orient,
            int[] bodyColors, int sheenTopColor) {
        float r = dp(ctx, radiusDp);
        GradientDrawable base = new GradientDrawable(orient, bodyColors);
        base.setCornerRadius(r);

        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ sheenTopColor, Color.argb(12, 255, 255, 255), Color.TRANSPARENT });
        sheen.setCornerRadius(r);
        return new LayerDrawable(new Drawable[]{ base, sheen });
    }

    /** Figma borderless frosted glass card with wide periwinkle drop shadow. */
    public static Drawable glassSurface(Context ctx, int radiusDp, boolean light) {
        int r = Math.max(radiusDp, 24);
        int[] fills = light
                ? new int[]{ Color.parseColor("#EBFFFFFF"), Color.parseColor("#CCF3F2FF"), Color.parseColor("#B8E7E5FD") }
                : new int[]{ Color.parseColor("#E6282557"), Color.parseColor("#DF1C1940"), Color.parseColor("#DC13112E") };
        int sheen = light ? Color.parseColor("#70FFFFFF") : Color.parseColor("#28FFFFFF");
        return smoothLayered(ctx, r, GradientDrawable.Orientation.TOP_BOTTOM, fills, sheen);
    }

    public static void applyGlassDepth(View v, int radiusDp, boolean light, int elevationDp) {
        v.setBackground(glassSurface(v.getContext(), radiusDp, light));
        v.setElevation(dp(v.getContext(), Math.max(10, elevationDp)));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = light ? Color.parseColor("#4AB3A9DE") : Color.parseColor("#8800000A");
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    public static void applyButtonDepth(View v, boolean primary, boolean light) {
        v.setElevation(dp(v.getContext(), primary ? 11 : 8));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = primary
                    ? Color.parseColor("#66614AD3")
                    : (light ? Color.parseColor("#42B3A9DE") : Color.parseColor("#66000010"));
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    public static void attachPressScale(View v) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.975f).scaleY(0.975f).setDuration(100).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
            }
            return false;
        });
    }

    public static Drawable modalSurface(Context ctx, int radiusDp, boolean light) {
        int[] fills = light
                ? new int[]{ Color.parseColor("#F9FFFFFF"), Color.parseColor("#F5F4F2FF"), Color.parseColor("#F2EEECFF") }
                : new int[]{ Color.parseColor("#FA1C1A42"), Color.parseColor("#F8151334"), Color.parseColor("#F6110F2B") };
        int sheen = light ? Color.parseColor("#58FFFFFF") : Color.parseColor("#22FFFFFF");
        return smoothLayered(ctx, Math.max(radiusDp, 26), GradientDrawable.Orientation.TOP_BOTTOM, fills, sheen);
    }

    public static GradientDrawable modalInput(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#ECE9FD"), Color.parseColor("#F5F3FF") }
                        : new int[]{ Color.parseColor("#EE1D1B40"), Color.parseColor("#EE262352") });
        gd.setCornerRadius(dp(ctx, radiusDp));
        return gd;
    }

    /** Figma GO! borderless floating popup pill (#9EA3F7 -> #7367F0 -> #614AD3). */
    public static Drawable luminousPill(Context ctx, int radiusDp) {
        int[] fills = new int[]{ Color.parseColor("#9EA3F7"), Color.parseColor("#7367F0"), Color.parseColor("#614AD3") };
        return smoothLayered(ctx, Math.max(radiusDp, 22), GradientDrawable.Orientation.TL_BR,
                fills, Color.parseColor("#48FFFFFF"));
    }

    public static Drawable solidPill(Context ctx, int radiusDp, int fillColor) {
        int[] fills = new int[]{ fillColor, fillColor, Color.argb(245,
                Math.max(0, Color.red(fillColor) - 24),
                Math.max(0, Color.green(fillColor) - 24),
                Math.max(0, Color.blue(fillColor) - 18)) };
        return smoothLayered(ctx, Math.max(radiusDp, 22), GradientDrawable.Orientation.TOP_BOTTOM,
                fills, Color.parseColor("#38FFFFFF"));
    }

    /** Figma next -> borderless frosted white-lavender popup pill. */
    public static Drawable mutedPill(Context ctx, int radiusDp, boolean light) {
        int[] fills = light
                ? new int[]{ Color.parseColor("#F2FFFFFF"), Color.parseColor("#DCF0EEFF"), Color.parseColor("#CCE6E3FC") }
                : new int[]{ Color.parseColor("#DE2D2A60"), Color.parseColor("#D6211E4B"), Color.parseColor("#CE1A173B") };
        int sheen = light ? Color.parseColor("#64FFFFFF") : Color.parseColor("#24FFFFFF");
        return smoothLayered(ctx, Math.max(radiusDp, 22), GradientDrawable.Orientation.TOP_BOTTOM, fills, sheen);
    }

    public static GradientDrawable amberBento(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                light
                        ? new int[]{ Color.parseColor("#EEFEF3C7"), Color.parseColor("#DDFDE68A") }
                        : new int[]{ Color.parseColor("#D878350F"), Color.parseColor("#CC451A03") });
        gd.setCornerRadius(dp(ctx, radiusDp));
        return gd;
    }

    public static Drawable floatingDockBg(Context ctx, boolean light) {
        int[] fills = light
                ? new int[]{ Color.parseColor("#EDFFFFFF"), Color.parseColor("#DCEDEBFF"), Color.parseColor("#CCE4E1FD") }
                : new int[]{ Color.parseColor("#EC262354"), Color.parseColor("#E81B1840"), Color.parseColor("#E513112E") };
        int sheen = light ? Color.parseColor("#60FFFFFF") : Color.parseColor("#24FFFFFF");
        return smoothLayered(ctx, 30, GradientDrawable.Orientation.TOP_BOTTOM, fills, sheen);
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
