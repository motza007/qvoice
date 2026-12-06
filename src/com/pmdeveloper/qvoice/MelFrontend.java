package com.pmdeveloper.qvoice;

import java.io.DataInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Pure-Java NeMo-compatible Log-Mel Spectrogram Frontend matching OpenThai2.1 meta.json:
 * 16kHz -> preemph 0.97 -> reflect pad(256) -> 512-pt Radix-2 FFT (win=400, hop=160) ->
 * 80 Mel bins (loaded from frontend_mel.bin) -> log(mel + guard) -> per_feature normalization.
 */
public final class MelFrontend {
    public static final int SAMPLE_RATE = 16000;
    public static final int N_FFT = 512;
    public static final int N_BINS = 257; // N_FFT / 2 + 1
    public static final int HOP = 160;
    public static final int WIN = 400;
    public static final int N_MELS = 80;
    private static final float PREEMPH = 0.97f;
    private static final float LOG_GUARD = 5.9604645e-8f;

    private final float[][] fb = new float[N_MELS][N_BINS];
    private final float[] paddedWin = new float[N_FFT];

    public MelFrontend(InputStream binStream) throws Exception {
        byte[] all = binStream.readAllBytes();
        ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int nm = bb.getInt();
        int nb = bb.getInt();
        int wl = bb.getInt();
        if (nm != N_MELS || nb != N_BINS || wl != WIN) {
            throw new IllegalStateException("Unexpected frontend_mel.bin header: " + nm + "x" + nb + " win=" + wl);
        }
        for (int m = 0; m < N_MELS; m++) {
            for (int k = 0; k < N_BINS; k++) {
                fb[m][k] = bb.getFloat();
            }
        }
        int lp = (N_FFT - WIN) / 2;
        for (int i = 0; i < WIN; i++) {
            paddedWin[lp + i] = bb.getFloat();
        }
    }

    /** Returns normalized [nMels][nFrames] array ready to flatten into ORT tensor [1, 80, nFrames]. */
    public float[][] compute(float[] rawAudio) {
        if (rawAudio == null || rawAudio.length < HOP) {
            return new float[N_MELS][1];
        }
        int n = rawAudio.length;
        int nFrames = n / HOP + 1;

        // 1. Pre-emphasis
        float[] x = new float[n];
        x[0] = rawAudio[0];
        for (int i = 1; i < n; i++) {
            x[i] = rawAudio[i] - PREEMPH * rawAudio[i - 1];
        }

        // 2. Reflect pad (p = 256 on each side)
        int p = N_FFT / 2;
        float[] xp = new float[n + 2 * p];
        System.arraycopy(x, 0, xp, p, n);
        for (int i = 0; i < p; i++) {
            int lIdx = Math.min(n - 1, p - i);
            xp[i] = x[lIdx];
            int rIdx = Math.max(0, n - 2 - i);
            xp[p + n + i] = x[rIdx];
        }

        int totalFrames = Math.min(nFrames, (xp.length - N_FFT) / HOP + 1);
        if (totalFrames <= 0) totalFrames = 1;

        float[][] mel = new float[totalFrames][N_MELS];
        float[] re = new float[N_FFT];
        float[] im = new float[N_FFT];
        float[] pow = new float[N_BINS];

        for (int t = 0; t < totalFrames; t++) {
            int off = t * HOP;
            for (int i = 0; i < N_FFT; i++) {
                re[i] = xp[off + i] * paddedWin[i];
                im[i] = 0f;
            }
            fft512(re, im);
            for (int k = 0; k < N_BINS; k++) {
                pow[k] = re[k] * re[k] + im[k] * im[k];
            }
            for (int m = 0; m < N_MELS; m++) {
                float sum = 0f;
                float[] row = fb[m];
                for (int k = 0; k < N_BINS; k++) {
                    sum += pow[k] * row[k];
                }
                mel[t][m] = (float) Math.log(sum + LOG_GUARD);
            }
        }

        // 3. Per-feature normalization across time -> [N_MELS][totalFrames]
        float[][] out = new float[N_MELS][totalFrames];
        for (int m = 0; m < N_MELS; m++) {
            double mean = 0.0;
            for (int t = 0; t < totalFrames; t++) mean += mel[t][m];
            mean /= totalFrames;
            double var = 0.0;
            for (int t = 0; t < totalFrames; t++) {
                double d = mel[t][m] - mean;
                var += d * d;
            }
            double std = Math.sqrt(var / Math.max(1, totalFrames - 1)) + 1e-5;
            for (int t = 0; t < totalFrames; t++) {
                out[m][t] = (float) ((mel[t][m] - mean) / std);
            }
        }
        return out;
    }

    /** In-place iterative Radix-2 Cooley-Tukey FFT for N = 512. */
    private static void fft512(float[] re, float[] im) {
        int j = 0;
        for (int i = 1; i < N_FFT; i++) {
            int bit = N_FFT >> 1;
            while ((j & bit) != 0) {
                j ^= bit;
                bit >>= 1;
            }
            j ^= bit;
            if (i < j) {
                float tr = re[i]; re[i] = re[j]; re[j] = tr;
                float ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= N_FFT; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            float wlenRe = (float) Math.cos(ang);
            float wlenIm = (float) Math.sin(ang);
            int half = len >> 1;
            for (int i = 0; i < N_FFT; i += len) {
                float wRe = 1f, wIm = 0f;
                for (int k = 0; k < half; k++) {
                    int a = i + k;
                    int b = a + half;
                    float uRe = re[a], uIm = im[a];
                    float vRe = re[b] * wRe - im[b] * wIm;
                    float vIm = re[b] * wIm + im[b] * wRe;
                    re[a] = uRe + vRe;
                    im[a] = uIm + vIm;
                    re[b] = uRe - vRe;
                    im[b] = uIm - vIm;
                    float nextWRe = wRe * wlenRe - wIm * wlenIm;
                    wIm = wRe * wlenIm + wIm * wlenRe;
                    wRe = nextWRe;
                }
            }
        }
    }
}
