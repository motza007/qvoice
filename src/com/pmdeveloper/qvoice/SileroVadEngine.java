package com.pmdeveloper.qvoice;

import android.content.Context;

import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * On-device Neural Human-Voice VAD using Silero VAD v5 ONNX (2.2 MB, 16 kHz).
 * Separates human speech turns from music, ambient noise, and pauses with minimal CPU cost.
 */
public final class SileroVadEngine {
    private static final int SR = 16000;
    private static final int STEP = 512;      // 32ms
    private static final int CONTEXT = 64;    // 4ms context
    private static final int WIN = STEP + CONTEXT; // 576
    private static final float PROB_THR = 0.45f;
    private static final int MIN_SPEECH_FRAMES = 11;  // ~0.35s
    private static final int MERGE_GAP_FRAMES = 9;    // ~0.29s
    private static final int MAX_SPAN_FRAMES = 375;   // ~12.0s

    public static final class SpeechSpan {
        public final int startSample;
        public final int endSample;

        public SpeechSpan(int startSample, int endSample) {
            this.startSample = startSample;
            this.endSample = endSample;
        }
    }

    private final OrtEnvironment env;
    private OrtSession session;

    public SileroVadEngine(Context ctx, OrtEnvironment env) throws Exception {
        this.env = env;
        byte[] modelBytes;
        try (InputStream in = ctx.getAssets().open("asr/silero_vad.onnx")) {
            modelBytes = in.readAllBytes();
        }
        OrtSession.SessionOptions so = new OrtSession.SessionOptions();
        so.setIntraOpNumThreads(1);
        so.setInterOpNumThreads(1);
        so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        so.setCPUArenaAllocator(false);
        this.session = env.createSession(modelBytes, so);
    }

    /** Returns merged and bounded human speech spans [startSample, endSample] across 16kHz PCM. */
    public List<SpeechSpan> detectSpeechSpans(float[] pcm16k) throws Exception {
        List<SpeechSpan> spans = new ArrayList<>();
        if (session == null || pcm16k == null || pcm16k.length < STEP) return spans;

        int nFrames = pcm16k.length / STEP;
        float[] probs = new float[nFrames];
        float[] xBuf = new float[WIN];
        float[] ctxBuf = new float[CONTEXT];
        float[] state = new float[2 * 128];

        OnnxTensor srTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{ SR }), new long[0]);
        Map<String, OnnxTensor> inputs = new HashMap<>(4);
        inputs.put("sr", srTensor);

        try {
            for (int f = 0; f < nFrames; f++) {
                int off = f * STEP;
                System.arraycopy(ctxBuf, 0, xBuf, 0, CONTEXT);
                System.arraycopy(pcm16k, off, xBuf, CONTEXT, STEP);
                System.arraycopy(pcm16k, off + STEP - CONTEXT, ctxBuf, 0, CONTEXT);

                OnnxTensor inT = OnnxTensor.createTensor(env, FloatBuffer.wrap(xBuf), new long[]{ 1, WIN });
                OnnxTensor stT = OnnxTensor.createTensor(env, FloatBuffer.wrap(state), new long[]{ 2, 1, 128 });
                inputs.put("input", inT);
                inputs.put("state", stT);

                try (OrtSession.Result res = session.run(inputs)) {
                    probs[f] = ((OnnxTensor) res.get(0)).getFloatBuffer().get(0);
                    ((OnnxTensor) res.get(1)).getFloatBuffer().get(state);
                } finally {
                    inT.close();
                    stT.close();
                }
            }
        } finally {
            srTensor.close();
        }

        // Convert frame probabilities into merged speech spans with <= 12s ceiling
        List<int[]> raw = new ArrayList<>();
        boolean inSp = false;
        int startF = 0;
        int lastSpF = 0;
        for (int f = 0; f < nFrames; f++) {
            if (probs[f] >= PROB_THR) {
                if (!inSp) {
                    inSp = true;
                    startF = f;
                }
                lastSpF = f;
            } else if (inSp && (f - lastSpF) > MERGE_GAP_FRAMES) {
                if (lastSpF - startF + 1 >= MIN_SPEECH_FRAMES) {
                    raw.add(new int[]{ startF, lastSpF + 1 });
                }
                inSp = false;
            }
        }
        if (inSp && lastSpF - startF + 1 >= MIN_SPEECH_FRAMES) {
            raw.add(new int[]{ startF, lastSpF + 1 });
        }

        // Pad 0.12s context safely and split spans exceeding MAX_SPAN_FRAMES at quietest VAD prob
        int padFrames = 4;
        for (int[] sp : raw) {
            int s = Math.max(0, sp[0] - padFrames);
            int e = Math.min(nFrames, sp[1] + padFrames);
            while (e - s > MAX_SPAN_FRAMES) {
                int lo = s + (MAX_SPAN_FRAMES / 2);
                int hi = Math.min(e - 1, s + MAX_SPAN_FRAMES);
                int bestF = hi;
                float minP = Float.MAX_VALUE;
                for (int k = lo; k <= hi; k++) {
                    if (probs[k] < minP) {
                        minP = probs[k];
                        bestF = k;
                    }
                }
                spans.add(new SpeechSpan(s * STEP, Math.min(pcm16k.length, bestF * STEP)));
                s = bestF;
            }
            if (e > s) {
                spans.add(new SpeechSpan(s * STEP, Math.min(pcm16k.length, e * STEP)));
            }
        }
        return spans;
    }

    public synchronized void close() {
        try { if (session != null) session.close(); } catch (Throwable ignored) {}
        session = null;
    }
}
