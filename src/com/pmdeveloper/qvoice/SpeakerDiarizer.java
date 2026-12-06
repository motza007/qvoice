package com.pmdeveloper.qvoice;

import java.io.File;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * On-device Neural Speaker Embedding & Online Diarization Engine (3D-Speaker CAM++ ONNX).
 * Identifies distinct speakers ("Speaker 1", "Speaker 2", ...) via 192-d L2-normalized cosine clustering.
 */
public final class SpeakerDiarizer {
    private static final int EMB_DIM = 192;
    private static final float COSINE_THRESHOLD = 0.54f;
    private static final int MAX_SPEAKERS = 8;

    public static final class DiarizationSession {
        private final List<float[]> centroids = new ArrayList<>();
        private final List<Integer> counts = new ArrayList<>();

        public synchronized int assign(float[] emb) {
            if (emb == null || emb.length == 0) return 0;
            if (centroids.isEmpty()) {
                centroids.add(emb.clone());
                counts.add(1);
                return 1;
            }
            int bestIdx = -1;
            float bestSim = -1f;
            for (int i = 0; i < centroids.size(); i++) {
                float s = dot(emb, centroids.get(i));
                if (s > bestSim) {
                    bestSim = s;
                    bestIdx = i;
                }
            }
            if (bestSim >= COSINE_THRESHOLD || centroids.size() >= MAX_SPEAKERS) {
                int c = counts.get(bestIdx);
                if (c < 30) {
                    float[] cen = centroids.get(bestIdx);
                    for (int k = 0; k < cen.length; k++) {
                        cen[k] = cen[k] * c + emb[k];
                    }
                    l2Normalize(cen);
                    counts.set(bestIdx, c + 1);
                }
                return bestIdx + 1;
            }
            centroids.add(emb.clone());
            counts.add(1);
            return centroids.size();
        }

        public synchronized int speakerCount() {
            return centroids.size();
        }
    }

    private final OrtEnvironment env;
    private final MelFrontend frontend;
    private OrtSession session;

    public SpeakerDiarizer(File modelFile, OrtEnvironment env, MelFrontend frontend) throws Exception {
        this.env = env;
        this.frontend = frontend;
        OrtSession.SessionOptions so = new OrtSession.SessionOptions();
        so.setIntraOpNumThreads(2);
        so.setInterOpNumThreads(1);
        so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        so.setCPUArenaAllocator(false);
        this.session = env.createSession(modelFile.getAbsolutePath(), so);
    }

    public DiarizationSession newSession() {
        return new DiarizationSession();
    }

    public int identifySpeaker(DiarizationSession ds, float[] audio16k) {
        if (session == null || ds == null || audio16k == null || audio16k.length < 8000) {
            return 0;
        }
        try {
            // Focus on first 8s of the turn so centroid stays clean even if speaker turns change later
            float[] slice = audio16k;
            if (audio16k.length > 16000 * 8) {
                slice = new float[16000 * 8];
                System.arraycopy(audio16k, 0, slice, 0, slice.length);
            }
            MelFrontend.FlatFeatures ff = frontend.computeFbankGlobalMean(slice);
            OnnxTensor xT = OnnxTensor.createTensor(env, FloatBuffer.wrap(ff.data),
                    new long[]{ 1, ff.nFrames, MelFrontend.N_MELS });
            try (OrtSession.Result res = session.run(Collections.singletonMap("x", xT))) {
                FloatBuffer eb = ((OnnxTensor) res.get(0)).getFloatBuffer();
                float[] emb = new float[Math.min(EMB_DIM, eb.remaining())];
                eb.get(emb);
                l2Normalize(emb);
                return ds.assign(emb);
            } finally {
                xT.close();
            }
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static float dot(float[] a, float[] b) {
        double s = 0.0;
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) s += a[i] * b[i];
        return (float) s;
    }

    private static void l2Normalize(float[] v) {
        double sq = 0.0;
        for (float x : v) sq += x * x;
        float norm = (float) Math.sqrt(sq + 1e-12);
        for (int i = 0; i < v.length; i++) v[i] /= norm;
    }

    public synchronized void close() {
        try { if (session != null) session.close(); } catch (Throwable ignored) {}
        session = null;
    }
}
