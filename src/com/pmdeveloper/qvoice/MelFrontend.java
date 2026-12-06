package com.pmdeveloper.qvoice;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Singularity-optimized pure-Java NeMo-compatible Log-Mel Spectrogram Frontend (OpenThai2.1):
 * - Static precomputed BIT_REV[512] & twiddle COS_TAB / SIN_TAB (zero trig per frame)
 * - Sparse Mel filterbank bounds fbStart[m]..fbEnd[m] (~5-10x fewer MACs)
 * - Flat zero-transpose [N_MELS * nFrames] output buffer ready for ORT FloatBuffer wrap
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

    private static final int[] BIT_REV = new int[N_FFT];
    private static final float[][] COS_TAB = new float[9][];
    private static final float[][] SIN_TAB = new float[9][];

    static {
        for (int i = 0; i < N_FFT; i++) {
            int rev = 0;
            int v = i;
            for (int b = 0; b < 9; b++) {
                rev = (rev << 1) | (v & 1);
                v >>= 1;
            }
            BIT_REV[i] = rev;
        }
        for (int stage = 0; stage < 9; stage++) {
            int len = 2 << stage;
            int half = 1 << stage;
            float[] ct = new float[half];
            float[] st = new float[half];
            double base = -2.0 * Math.PI / len;
            for (int k = 0; k < half; k++) {
                double ang = base * k;
                ct[k] = (float) Math.cos(ang);
                st[k] = (float) Math.sin(ang);
            }
            COS_TAB[stage] = ct;
            SIN_TAB[stage] = st;
        }
    }

    public static final class FlatFeatures {
        public final float[] data;
        public final int nFrames;

        public FlatFeatures(float[] data, int nFrames) {
            this.data = data;
            this.nFrames = nFrames;
        }
    }

    private final float[][] fb = new float[N_MELS][N_BINS];
    private final int[] fbStart = new int[N_MELS];
    private final int[] fbEnd = new int[N_MELS];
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
            int start = N_BINS;
            int end = -1;
            for (int k = 0; k < N_BINS; k++) {
                float w = bb.getFloat();
                fb[m][k] = w;
                if (w > 1e-12f || w < -1e-12f) {
                    if (k < start) start = k;
                    if (k > end) end = k;
                }
            }
            if (end < start) {
                start = 0;
                end = 0;
            }
            fbStart[m] = start;
            fbEnd[m] = end;
        }
        int lp = (N_FFT - WIN) / 2;
        for (int i = 0; i < WIN; i++) {
            paddedWin[lp + i] = bb.getFloat();
        }
    }

    /** Returns flattened [N_MELS * nFrames] normalized log-Mel tensor buffer without intermediate transpose. */
    public FlatFeatures computeFlat(float[] rawAudio) {
        if (rawAudio == null || rawAudio.length < HOP) {
            return new FlatFeatures(new float[N_MELS], 1);
        }
        int n = rawAudio.length;
        int nFrames = n / HOP + 1;
        int p = N_FFT / 2;

        // 1. Pre-emphasis directly into reflect-padded scratch buffer xp[p .. p + n - 1]
        float[] xp = new float[n + 2 * p];
        xp[p] = rawAudio[0];
        for (int i = 1; i < n; i++) {
            xp[p + i] = rawAudio[i] - PREEMPH * rawAudio[i - 1];
        }
        for (int i = 0; i < p; i++) {
            int lIdx = Math.min(n - 1, p - i);
            xp[i] = xp[p + lIdx];
            int rIdx = Math.max(0, n - 2 - i);
            xp[p + n + i] = xp[p + rIdx];
        }

        int totalFrames = Math.min(nFrames, (xp.length - N_FFT) / HOP + 1);
        if (totalFrames <= 0) totalFrames = 1;

        float[] out = new float[N_MELS * totalFrames];
        double[] colSum = new double[N_MELS];
        float[] re = new float[N_FFT];
        float[] im = new float[N_FFT];
        float[] pow = new float[N_BINS];

        for (int t = 0; t < totalFrames; t++) {
            int off = t * HOP;
            for (int i = 0; i < N_FFT; i++) {
                int j = BIT_REV[i];
                re[j] = xp[off + i] * paddedWin[i];
                im[j] = 0f;
            }
            fft512PreReversed(re, im);
            for (int k = 0; k < N_BINS; k++) {
                float r = re[k];
                float imv = im[k];
                pow[k] = r * r + imv * imv;
            }
            for (int m = 0; m < N_MELS; m++) {
                float sum = 0f;
                float[] row = fb[m];
                int ks = fbStart[m];
                int ke = fbEnd[m];
                for (int k = ks; k <= ke; k++) {
                    sum += pow[k] * row[k];
                }
                float lv = (float) Math.log(sum + LOG_GUARD);
                out[m * totalFrames + t] = lv;
                colSum[m] += lv;
            }
        }

        // 2. Per-feature normalization in-place on [N_MELS][totalFrames] flat layout
        double denom = Math.max(1, totalFrames - 1);
        for (int m = 0; m < N_MELS; m++) {
            int rowOff = m * totalFrames;
            double mean = colSum[m] / totalFrames;
            double var = 0.0;
            for (int t = 0; t < totalFrames; t++) {
                double d = out[rowOff + t] - mean;
                var += d * d;
            }
            double invStd = 1.0 / (Math.sqrt(var / denom) + 1e-5);
            for (int t = 0; t < totalFrames; t++) {
                out[rowOff + t] = (float) ((out[rowOff + t] - mean) * invStd);
            }
        }
        return new FlatFeatures(out, totalFrames);
    }

    /**
     * Returns [totalFrames * N_MELS] row-major [1, T, 80] log-Mel features with per-feature
     * global-mean subtraction matching 3D-Speaker CAM++ ONNX preprocessing.
     */
    public FlatFeatures computeFbankGlobalMean(float[] rawAudio) {
        if (rawAudio == null || rawAudio.length < HOP) {
            return new FlatFeatures(new float[N_MELS], 1);
        }
        int n = rawAudio.length;
        int nFrames = n / HOP + 1;
        int p = N_FFT / 2;

        float[] xp = new float[n + 2 * p];
        xp[p] = rawAudio[0];
        for (int i = 1; i < n; i++) {
            xp[p + i] = rawAudio[i] - PREEMPH * rawAudio[i - 1];
        }
        for (int i = 0; i < p; i++) {
            xp[i] = xp[p + Math.min(n - 1, p - i)];
            xp[p + n + i] = xp[p + Math.max(0, n - 2 - i)];
        }

        int totalFrames = Math.min(nFrames, (xp.length - N_FFT) / HOP + 1);
        if (totalFrames <= 0) totalFrames = 1;

        float[] out = new float[totalFrames * N_MELS]; // [T, 80]
        double[] colSum = new double[N_MELS];
        float[] re = new float[N_FFT];
        float[] im = new float[N_FFT];
        float[] pow = new float[N_BINS];

        for (int t = 0; t < totalFrames; t++) {
            int off = t * HOP;
            for (int i = 0; i < N_FFT; i++) {
                int j = BIT_REV[i];
                re[j] = xp[off + i] * paddedWin[i];
                im[j] = 0f;
            }
            fft512PreReversed(re, im);
            for (int k = 0; k < N_BINS; k++) {
                pow[k] = re[k] * re[k] + im[k] * im[k];
            }
            int rowBase = t * N_MELS;
            for (int m = 0; m < N_MELS; m++) {
                float sum = 0f;
                float[] row = fb[m];
                int ks = fbStart[m];
                int ke = fbEnd[m];
                for (int k = ks; k <= ke; k++) sum += pow[k] * row[k];
                float lv = (float) Math.log(sum + 1e-6f);
                out[rowBase + m] = lv;
                colSum[m] += lv;
            }
        }

        float[] means = new float[N_MELS];
        for (int m = 0; m < N_MELS; m++) means[m] = (float) (colSum[m] / totalFrames);
        for (int t = 0; t < totalFrames; t++) {
            int rowBase = t * N_MELS;
            for (int m = 0; m < N_MELS; m++) out[rowBase + m] -= means[m];
        }
        return new FlatFeatures(out, totalFrames);
    }

    /** Backwards-compatible [nMels][nFrames] accessor delegating to computeFlat. */
    public float[][] compute(float[] rawAudio) {
        FlatFeatures ff = computeFlat(rawAudio);
        float[][] out = new float[N_MELS][ff.nFrames];
        for (int m = 0; m < N_MELS; m++) {
            System.arraycopy(ff.data, m * ff.nFrames, out[m], 0, ff.nFrames);
        }
        return out;
    }

    /** In-place Radix-2 Cooley-Tukey FFT (N = 512) expecting BIT_REV pre-permuted inputs. */
    private static void fft512PreReversed(float[] re, float[] im) {
        for (int stage = 0; stage < 9; stage++) {
            int len = 2 << stage;
            int half = 1 << stage;
            float[] ct = COS_TAB[stage];
            float[] st = SIN_TAB[stage];
            for (int i = 0; i < N_FFT; i += len) {
                for (int k = 0; k < half; k++) {
                    int a = i + k;
                    int b = a + half;
                    float wRe = ct[k];
                    float wIm = st[k];
                    float uRe = re[a], uIm = im[a];
                    float rb = re[b], ib = im[b];
                    float vRe = rb * wRe - ib * wIm;
                    float vIm = rb * wIm + ib * wRe;
                    re[a] = uRe + vRe;
                    im[a] = uIm + vIm;
                    re[b] = uRe - vRe;
                    im[b] = uIm - vIm;
                }
            }
        }
    }
}
