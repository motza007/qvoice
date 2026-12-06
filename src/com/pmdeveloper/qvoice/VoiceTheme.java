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
 * 3D Tactile Liquid Glass Design Tokens for QVoice:
 * Semi-opaque frosted crystal layers (86-95% body fill) + bottom 3D bevel depth lip +
 * top specular sheen + smooth floating elevation shadows (never flat, never muddy/transparent).
 */
public final class VoiceTheme {
    public static final int DARK_BG = Color.parseColor("#0B0B1E");
    public static final int LIGHT_BG = Color.parseColor("#EFEBFB");

    public static final int DARK_TEXT = Color.parseColor("#F8FAFC");
    public static final int LIGHT_TEXT = Color.parseColor("#111026");
    public static final int DARK_MUTED = Color.parseColor("#C2C2E6");
    public static final int LIGHT_MUTED = Color.parseColor("#4D4D75");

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

    /** 3-layer 3D beveled frosted glass card (bottom bevel lip + rich satin fill + top specular sheen). */
    public static Drawable glassSurface(Context ctx, int radiusDp, boolean light) {
        float r = dp(ctx, radiusDp);
        int lipPx = Math.max(2, dp(ctx, 3));

        GradientDrawable lip = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#CBC2EC"), Color.parseColor("#B8ADE0") }
                        : new int[]{ Color.parseColor("#D4090818"), Color.parseColor("#E604040E") });
        lip.setCornerRadius(r);

        GradientDrawable face = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                light
                        ? new int[]{ Color.parseColor("#FAFFFFFF"), Color.parseColor("#EEEDE7FF") }
                        : new int[]{ Color.parseColor("#DF24214F"), Color.parseColor("#DB161436") });
        face.setCornerRadius(r);
        face.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FFFFFFFF") : Color.parseColor("#66C4B5FD"));

        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#88FFFFFF"), Color.parseColor("#12FFFFFF"), Color.parseColor("#00FFFFFF") }
                        : new int[]{ Color.parseColor("#38FFFFFF"), Color.parseColor("#08FFFFFF"), Color.parseColor("#00FFFFFF") });
        sheen.setCornerRadius(r);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{ lip, face, sheen });
        ld.setLayerInset(1, 0, 0, 0, lipPx);
        ld.setLayerInset(2, dp(ctx, 1), dp(ctx, 1), dp(ctx, 1), lipPx + dp(ctx, 4));
        return ld;
    }

    public static void applyGlassDepth(View v, int radiusDp, boolean light, int elevationDp) {
        v.setBackground(glassSurface(v.getContext(), radiusDp, light));
        v.setElevation(dp(v.getContext(), Math.max(10, elevationDp)));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = light ? Color.parseColor("#4D5B21B6") : Color.parseColor("#CC000008");
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    public static void applyButtonDepth(View v, boolean primary, boolean light) {
        v.setElevation(dp(v.getContext(), primary ? 12 : 8));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = primary
                    ? Color.parseColor("#AA06B6D4")
                    : (light ? Color.parseColor("#405B21B6") : Color.parseColor("#99000008"));
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    public static void attachPressScale(View v) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).translationZ(-dp(view.getContext(), 2)).setDuration(80).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).translationZ(0f).setDuration(130).start();
            }
            return false;
        });
    }

    public static Drawable modalSurface(Context ctx, int radiusDp, boolean light) {
        float r = dp(ctx, radiusDp);
        int lipPx = dp(ctx, 3);
        GradientDrawable lip = new GradientDrawable();
        lip.setCornerRadius(r);
        lip.setColor(light ? Color.parseColor("#C7BCE8") : Color.parseColor("#FF080716"));

        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                light
                        ? new int[]{ Color.parseColor("#FEFFFFFF"), Color.parseColor("#FAF4F1FF") }
                        : new int[]{ Color.parseColor("#FB1A183D"), Color.parseColor("#F911102B") });
        gd.setCornerRadius(r);
        gd.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FFFFFFFF") : Color.parseColor("#6EA78BFA"));

        LayerDrawable ld = new LayerDrawable(new Drawable[]{ lip, gd });
        ld.setLayerInset(1, 0, 0, 0, lipPx);
        return ld;
    }

    public static GradientDrawable modalInput(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#ECE8FB"), Color.parseColor("#F7F5FF") }
                        : new int[]{ Color.parseColor("#F21B193D"), Color.parseColor("#F2252252") });
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, dp(ctx, 1)), light ? Color.parseColor("#C9BFF0") : Color.parseColor("#54A78BFA"));
        return gd;
    }

    /** 3D floating capsule gradient pill with bottom bevel rim + top glass highlight. */
    public static Drawable luminousPill(Context ctx, int radiusDp) {
        float r = dp(ctx, radiusDp);
        int lipPx = dp(ctx, 3);

        GradientDrawable lip = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Color.parseColor("#431896"), Color.parseColor("#046C80") });
        lip.setCornerRadius(r);

        GradientDrawable face = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor("#8B5CF6"), Color.parseColor("#6D28D9"), Color.parseColor("#0891B2") });
        face.setCornerRadius(r);
        face.setStroke(Math.max(2, dp(ctx, 1)), Color.parseColor("#99FFFFFF"));

        GradientDrawable gloss = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#52FFFFFF"), Color.parseColor("#00FFFFFF") });
        gloss.setCornerRadius(r);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{ lip, face, gloss });
        ld.setLayerInset(1, 0, 0, 0, lipPx);
        ld.setLayerInset(2, dp(ctx, 2), dp(ctx, 1), dp(ctx, 2), lipPx + dp(ctx, 14));
        return ld;
    }

    public static Drawable solidPill(Context ctx, int radiusDp, int fillColor) {
        float r = dp(ctx, radiusDp);
        int lipPx = dp(ctx, 3);
        GradientDrawable lip = new GradientDrawable();
        lip.setCornerRadius(r);
        lip.setColor(Color.parseColor("#88000000"));

        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(r);
        face.setColor(fillColor);
        face.setStroke(Math.max(2, dp(ctx, 1)), Color.parseColor("#88FFFFFF"));

        GradientDrawable gloss = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#44FFFFFF"), Color.parseColor("#00FFFFFF") });
        gloss.setCornerRadius(r);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{ lip, face, gloss });
        ld.setLayerInset(1, 0, 0, 0, lipPx);
        ld.setLayerInset(2, dp(ctx, 2), dp(ctx, 1), dp(ctx, 2), lipPx + dp(ctx, 12));
        return ld;
    }

    /** 3D frosted satin secondary button with tactile bottom depth rim (not overly transparent). */
    public static Drawable mutedPill(Context ctx, int radiusDp, boolean light) {
        float r = dp(ctx, radiusDp);
        int lipPx = Math.max(2, dp(ctx, 2));

        GradientDrawable lip = new GradientDrawable();
        lip.setCornerRadius(r);
        lip.setColor(light ? Color.parseColor("#BFB5E3") : Color.parseColor("#E60B0A1A"));

        GradientDrawable face = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#FAFFFFFF"), Color.parseColor("#EBE5FF") }
                        : new int[]{ Color.parseColor("#EB302C66"), Color.parseColor("#E6211E48") });
        face.setCornerRadius(r);
        face.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FFFFFFFF") : Color.parseColor("#66C4B5FD"));

        GradientDrawable gloss = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#66FFFFFF"), Color.parseColor("#00FFFFFF") }
                        : new int[]{ Color.parseColor("#2AFFFFFF"), Color.parseColor("#00FFFFFF") });
        gloss.setCornerRadius(r);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{ lip, face, gloss });
        ld.setLayerInset(1, 0, 0, 0, lipPx);
        ld.setLayerInset(2, dp(ctx, 1), dp(ctx, 1), dp(ctx, 1), lipPx + dp(ctx, 10));
        return ld;
    }

    public static GradientDrawable amberBento(Context ctx, int radiusDp, boolean light) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                light
                        ? new int[]{ Color.parseColor("#EEFEF3C7"), Color.parseColor("#DDFDE68A") }
                        : new int[]{ Color.parseColor("#D878350F"), Color.parseColor("#CC451A03") });
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FFFFFFFF") : Color.parseColor("#99FBBF24"));
        return gd;
    }

    public static Drawable floatingDockBg(Context ctx, boolean light) {
        float r = dp(ctx, 28);
        int lipPx = dp(ctx, 3);

        GradientDrawable lip = new GradientDrawable();
        lip.setCornerRadius(r);
        lip.setColor(light ? Color.parseColor("#C5BAE8") : Color.parseColor("#F0060512"));

        GradientDrawable face = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                light
                        ? new int[]{ Color.parseColor("#FAFFFFFF"), Color.parseColor("#ECE6FF") }
                        : new int[]{ Color.parseColor("#EC23204F"), Color.parseColor("#EA151335") });
        face.setCornerRadius(r);
        face.setStroke(Math.max(2, dp(ctx, 1)), light ? Color.parseColor("#FFFFFFFF") : Color.parseColor("#6CC4B5FD"));

        LayerDrawable ld = new LayerDrawable(new Drawable[]{ lip, face });
        ld.setLayerInset(1, 0, 0, 0, lipPx);
        return ld;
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
