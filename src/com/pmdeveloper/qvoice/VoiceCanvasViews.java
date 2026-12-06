package com.pmdeveloper.qvoice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Lightweight 3D Eye-Friendly Backdrop (Procedural Radial Aurora + 3 Floating Translucent 3D Glass Orbs)
 * plus glowing multi-bar StudioWaveformView for QVoice.
 */
public final class VoiceCanvasViews {
    private VoiceCanvasViews() {}

    public static class Aurora3DBackdropView extends View {
        private final boolean lightMode;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1, lastH = -1;
        private Shader bgShader;
        private Shader[] orbShaders;
        private float[] orbCx, orbCy, orbR;
        private Shader[] sphereShaders;
        private float[] spCx, spCy, spR;

        public Aurora3DBackdropView(Context ctx, boolean light) {
            super(ctx);
            this.lightMode = light;
            rimPaint.setStyle(Paint.Style.STROKE);
        }

        private void prepare(int w, int h) {
            if (w <= 0 || h <= 0) return;
            lastW = w; lastH = h;
            bgShader = lightMode
                    ? new LinearGradient(0f, 0f, w, h,
                            new int[]{ Color.parseColor("#D8F6FA"), Color.parseColor("#E1E4FD"), Color.parseColor("#C6C5FA") },
                            new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP)
                    : null;
            orbCx = new float[]{ w * 0.16f, w * 0.86f, w * 0.22f, w * 0.82f };
            orbCy = new float[]{ h * 0.12f, h * 0.34f, h * 0.68f, h * 0.88f };
            orbR  = new float[]{ w * 0.84f, w * 0.78f, w * 0.76f, w * 0.82f };
            int[] cols = lightMode
                    ? new int[]{
                    Color.argb(125, 124, 226, 242), // Ice Aqua #7CE2F2
                    Color.argb(135, 158, 163, 247), // Periwinkle #9EA3F7
                    Color.argb(120, 199, 184, 255), // Lavender #C7B8FF
                    Color.argb(115, 158, 163, 247)  // Soft Periwinkle
            }
                    : new int[]{
                    Color.argb(135, 109, 40, 217),  // Midnight Violet
                    Color.argb(115, 8, 145, 178),   // Deep Cyan
                    Color.argb(95, 79, 70, 229),    // Velvet Indigo
                    Color.argb(85, 34, 211, 238)    // Soft Glow
            };
            orbShaders = new Shader[4];
            for (int i = 0; i < 4; i++) {
                orbShaders[i] = new RadialGradient(orbCx[i], orbCy[i], orbR[i],
                        new int[]{ cols[i], Color.argb(0, Color.red(cols[i]), Color.green(cols[i]), Color.blue(cols[i])) },
                        new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            }

            // 3 subtle floating 3D translucent glass spheres (eye-friendly ambient depth, 0 KB assets)
            spCx = new float[]{ w * 0.88f, w * 0.10f, w * 0.76f };
            spCy = new float[]{ h * 0.20f, h * 0.56f, h * 0.76f };
            spR  = new float[]{ w * 0.17f, w * 0.14f, w * 0.21f };
            sphereShaders = new Shader[3];
            for (int i = 0; i < 3; i++) {
                float r = spR[i];
                int hi = lightMode ? Color.argb(95, 255, 255, 255) : Color.argb(54, 196, 232, 255);
                int mid = lightMode ? Color.argb(28, 167, 139, 250) : Color.argb(24, 124, 58, 237);
                int rimCol = lightMode ? Color.argb(8, 255, 255, 255) : Color.argb(6, 34, 211, 238);
                sphereShaders[i] = new RadialGradient(
                        spCx[i] - r * 0.34f, spCy[i] - r * 0.34f, r * 1.15f,
                        new int[]{ hi, mid, rimCol },
                        new float[]{ 0f, 0.58f, 1f }, Shader.TileMode.CLAMP);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w != lastW || h != lastH || orbShaders == null) prepare(w, h);
            if (bgShader != null) {
                paint.setShader(bgShader);
                canvas.drawRect(0f, 0f, w, h, paint);
            } else {
                canvas.drawColor(VoiceTheme.bg(lightMode));
            }
            if (orbShaders != null) {
                for (int i = 0; i < 4; i++) {
                    paint.setShader(orbShaders[i]);
                    canvas.drawCircle(orbCx[i], orbCy[i], orbR[i], paint);
                }
            }
            if (sphereShaders != null) {
                for (int i = 0; i < 3; i++) {
                    paint.setShader(sphereShaders[i]);
                    canvas.drawCircle(spCx[i], spCy[i], spR[i], paint);
                }
            }
            paint.setShader(null);
        }
    }

    public static class StudioWaveformView extends View {
        private static final int BARS = 28;
        private final float[] levels = new float[BARS];
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private boolean lightMode = false;
        private boolean active = false;

        public StudioWaveformView(Context ctx) {
            super(ctx);
            resetIdle();
        }

        public void setTheme(boolean light) {
            this.lightMode = light;
            invalidate();
        }

        public void resetIdle() {
            this.active = false;
            for (int i = 0; i < BARS; i++) {
                float env = (float) Math.sin(Math.PI * (i + 0.5f) / BARS);
                levels[i] = 0.14f + 0.18f * env * (float) (0.5 + 0.5 * Math.cos(i * 0.9));
            }
            invalidate();
        }

        public void pushLevel(float rms01) {
            this.active = true;
            System.arraycopy(levels, 1, levels, 0, BARS - 1);
            levels[BARS - 1] = Math.max(0.12f, Math.min(1f, rms01 * 1.15f + 0.08f));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float gap = w / (BARS * 2.2f);
            float bw = (w - gap * (BARS - 1)) / BARS;
            float midY = h / 2f;
            for (int i = 0; i < BARS; i++) {
                float frac = levels[i];
                float bh = Math.max(bw, h * 0.86f * frac);
                float x = i * (bw + gap);
                rf.set(x, midY - bh / 2f, x + bw, midY + bh / 2f);
                if (active) {
                    barPaint.setColor(i % 2 == 0 ? Color.parseColor("#22D3EE") : Color.parseColor("#A78BFA"));
                } else {
                    barPaint.setColor(lightMode ? Color.argb(125, 109, 40, 217) : Color.argb(135, 167, 139, 250));
                }
                canvas.drawRoundRect(rf, bw / 2f, bw / 2f, barPaint);
            }
        }
    }
}
