package com.pmdeveloper.qvoice;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * On-device OpenThai2.1-ASR-Edge inference engine using ONNX Runtime Mobile (1.32.0, 16KB aligned).
 * Runs TDT head (encoder.onnx + decoder_joint.onnx) with pause-based <=300s chunking (<0.5 GB RAM)
 * and pure-Java SentencePiece detokenizer (vocab_2048.txt).
 */
public final class OpenThaiAsrEngine {
    public static final String BASE_HF_URL = "https://huggingface.co/iapp/OpenThai2.1-ASR-Edge-20261205/resolve/main/onnx/";
    public static final String FILE_ENCODER = "encoder.onnx";
    public static final String FILE_DECODER = "decoder_joint.onnx";

    private static final int BLANK_ID = 2048;
    private static final int[] DURATIONS = { 0, 1, 2, 3, 4 };
    private static final int MAX_SYMBOLS = 10;
    private static final int PRED_HIDDEN = 640;

    public interface DownloadProgress {
        void onProgress(int pct, String stage);
    }

    private final Context ctx;
    private final File modelsDir;
    private MelFrontend frontend;
    private List<String> vocab;
    private OrtEnvironment env;
    private OrtSession encSession;
    private OrtSession decSession;

    public OpenThaiAsrEngine(Context context) {
        this.ctx = context.getApplicationContext();
        this.modelsDir = new File(this.ctx.getFilesDir(), "asr_models");
        if (!this.modelsDir.exists()) this.modelsDir.mkdirs();
    }

    public boolean isModelReady() {
        File enc = new File(modelsDir, FILE_ENCODER);
        File dec = new File(modelsDir, FILE_DECODER);
        return enc.exists() && enc.length() > 50_000_000L && dec.exists() && dec.length() > 10_000_000L;
    }

    public synchronized void downloadModels(DownloadProgress cb) throws Exception {
        if (!modelsDir.exists()) modelsDir.mkdirs();
        downloadFile(BASE_HF_URL + FILE_ENCODER, new File(modelsDir, FILE_ENCODER), 0, 80, "encoder.onnx", cb);
        downloadFile(BASE_HF_URL + FILE_DECODER, new File(modelsDir, FILE_DECODER), 80, 100, "decoder_joint.onnx", cb);
    }

    private void downloadFile(String urlStr, File dst, int pctStart, int pctEnd, String label, DownloadProgress cb) throws Exception {
        if (dst.exists() && dst.length() > 10_000_000L) {
            if (cb != null) cb.onProgress(pctEnd, label);
            return;
        }
        File tmp = new File(modelsDir, dst.getName() + ".part");
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + " fetching " + label);
        long total = conn.getContentLengthLong();
        try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            long read = 0;
            int n;
            int lastPct = -1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                read += n;
                if (cb != null && total > 0) {
                    int p = pctStart + (int) ((read * (pctEnd - pctStart)) / total);
                    if (p != lastPct) {
                        lastPct = p;
                        cb.onProgress(p, label);
                    }
                }
            }
            out.flush();
        }
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) throw new IllegalStateException("Failed saving " + dst.getName());
    }

    public synchronized void ensureLoaded() throws Exception {
        if (frontend == null) {
            try (InputStream in = ctx.getAssets().open("asr/frontend_mel.bin")) {
                frontend = new MelFrontend(in);
            }
        }
        if (vocab == null) {
            vocab = loadVocab(ctx.getAssets().open("asr/vocab_2048.txt"));
        }
        if (!isModelReady()) {
            throw new IllegalStateException("Models not downloaded yet");
        }
        if (env == null) env = OrtEnvironment.getEnvironment();
        if (encSession == null) {
            OrtSession.SessionOptions so = new OrtSession.SessionOptions();
            so.setIntraOpNumThreads(4);
            so.setInterOpNumThreads(1);
            so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            so.addConfigEntry("session.intra_op.allow_spinning", "0");
            encSession = env.createSession(new File(modelsDir, FILE_ENCODER).getAbsolutePath(), so);
        }
        if (decSession == null) {
            OrtSession.SessionOptions so1 = new OrtSession.SessionOptions();
            so1.setIntraOpNumThreads(1);
            so1.setInterOpNumThreads(1);
            so1.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            decSession = env.createSession(new File(modelsDir, FILE_DECODER).getAbsolutePath(), so1);
        }
    }

    public static List<String> loadVocab(InputStream in) throws Exception {
        List<String> list = new ArrayList<>(2048);
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                list.add(line);
            }
        }
        return list;
    }

    public static String detokenize(List<Integer> ids, List<String> vocabList) {
        StringBuilder sb = new StringBuilder();
        for (int id : ids) {
            if (id < 0 || id >= vocabList.size()) continue;
            String tok = vocabList.get(id);
            if ("<unk>".equals(tok) || "<pad>".equals(tok) || "<s>".equals(tok) || "</s>".equals(tok)) continue;
            sb.append(tok.replace('\u2581', ' '));
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /** Pause-splitting transcriber for recordings of arbitrary length (keeps chunks <= 240s). */
    public String transcribe(float[] audio) throws Exception {
        ensureLoaded();
        if (audio == null || audio.length < 800) return "";
        int maxSamples = 240 * MelFrontend.SAMPLE_RATE;
        if (audio.length <= maxSamples) {
            return transcribeChunk(audio);
        }
        StringBuilder joined = new StringBuilder();
        int pos = 0;
        while (pos < audio.length) {
            int end = Math.min(audio.length, pos + maxSamples);
            if (end < audio.length) {
                end = findQuietestSplit(audio, pos + (int) (maxSamples * 0.65f), end);
            }
            float[] slice = new float[end - pos];
            System.arraycopy(audio, pos, slice, 0, slice.length);
            String txt = transcribeChunk(slice);
            if (!txt.isEmpty()) {
                if (joined.length() > 0) joined.append(' ');
                joined.append(txt);
            }
            pos = end;
        }
        return joined.toString();
    }

    private int findQuietestSplit(float[] audio, int lo, int hi) {
        int win = 3200; // 200ms
        int bestPos = hi;
        double minEnergy = Double.MAX_VALUE;
        for (int p = lo; p <= hi - win; p += 1600) {
            double e = 0.0;
            for (int i = 0; i < win; i++) {
                float v = audio[p + i];
                e += v * v;
            }
            if (e < minEnergy) {
                minEnergy = e;
                bestPos = p + win / 2;
            }
        }
        return bestPos;
    }

    private String transcribeChunk(float[] audio) throws Exception {
        float[][] feats = frontend.compute(audio); // [80][frames]
        int nFrames = feats[0].length;
        FloatBuffer fb = FloatBuffer.allocate(MelFrontend.N_MELS * nFrames);
        for (int m = 0; m < MelFrontend.N_MELS; m++) fb.put(feats[m]);
        fb.rewind();

        LongBuffer lb = LongBuffer.wrap(new long[]{ nFrames });
        OnnxTensor sigTensor = OnnxTensor.createTensor(env, fb, new long[]{ 1, MelFrontend.N_MELS, nFrames });
        OnnxTensor lenTensor = OnnxTensor.createTensor(env, lb, new long[]{ 1 });

        Map<String, OnnxTensor> encIn = new HashMap<>();
        encIn.put("audio_signal", sigTensor);
        encIn.put("length", lenTensor);

        float[][][] encOut;
        long encLenVal;
        try (OrtSession.Result res = encSession.run(encIn)) {
            encOut = (float[][][]) res.get(0).getValue(); // [1][256][T]
            long[] lenArr = (long[]) res.get(1).getValue();
            encLenVal = lenArr[0];
        } finally {
            sigTensor.close();
            lenTensor.close();
        }

        int T = (int) Math.min(encLenVal, encOut[0][0].length);
        int encDim = encOut[0].length; // 256
        int nd = DURATIONS.length;

        float[] h = new float[PRED_HIDDEN];
        float[] c = new float[PRED_HIDDEN];
        int[] tokArr = new int[]{ BLANK_ID };
        int[] oneArr = new int[]{ 1 };

        List<Integer> decoded = new ArrayList<>();
        int t = 0;
        float[] stepFrame = new float[encDim];
        while (t < T) {
            for (int d = 0; d < encDim; d++) stepFrame[d] = encOut[0][d][t];
            int added = 0;
            while (added < MAX_SYMBOLS) {
                OnnxTensor eoT = OnnxTensor.createTensor(env, FloatBuffer.wrap(stepFrame), new long[]{ 1, encDim, 1 });
                OnnxTensor tokT = OnnxTensor.createTensor(env, IntBuffer.wrap(tokArr), new long[]{ 1, 1 });
                OnnxTensor oneT = OnnxTensor.createTensor(env, IntBuffer.wrap(oneArr), new long[]{ 1 });
                OnnxTensor hT = OnnxTensor.createTensor(env, FloatBuffer.wrap(h), new long[]{ 1, 1, PRED_HIDDEN });
                OnnxTensor cT = OnnxTensor.createTensor(env, FloatBuffer.wrap(c), new long[]{ 1, 1, PRED_HIDDEN });

                Map<String, OnnxTensor> decIn = new HashMap<>();
                decIn.put("encoder_outputs", eoT);
                decIn.put("targets", tokT);
                decIn.put("target_length", oneT);
                decIn.put("input_states_1", hT);
                decIn.put("input_states_2", cT);

                int bestTok = BLANK_ID;
                int skip = 1;
                float[] hNext = null;
                float[] cNext = null;
                try (OrtSession.Result dr = decSession.run(decIn)) {
                    float[][][][] logits = (float[][][][]) dr.get(0).getValue(); // [1][1][1][2054]
                    float[] v = logits[0][0][0];
                    int vocabEnd = v.length - nd;
                    float maxV = -Float.MAX_VALUE;
                    for (int k = 0; k < vocabEnd; k++) {
                        if (v[k] > maxV) { maxV = v[k]; bestTok = k; }
                    }
                    int durIdx = 0;
                    float maxD = -Float.MAX_VALUE;
                    for (int di = 0; di < nd; di++) {
                        if (v[vocabEnd + di] > maxD) { maxD = v[vocabEnd + di]; durIdx = di; }
                    }
                    skip = DURATIONS[durIdx];
                    if (bestTok != BLANK_ID) {
                        float[][][] hn = (float[][][]) dr.get(2).getValue();
                        float[][][] cn = (float[][][]) dr.get(3).getValue();
                        hNext = hn[0][0];
                        cNext = cn[0][0];
                    }
                } finally {
                    eoT.close(); tokT.close(); oneT.close(); hT.close(); cT.close();
                }

                if (bestTok != BLANK_ID) {
                    decoded.add(bestTok);
                    System.arraycopy(hNext, 0, h, 0, PRED_HIDDEN);
                    System.arraycopy(cNext, 0, c, 0, PRED_HIDDEN);
                    tokArr[0] = bestTok;
                } else if (skip == 0) {
                    added = MAX_SYMBOLS;
                    break;
                }
                added++;
                t += skip;
                if (skip != 0) break;
            }
            if (added >= MAX_SYMBOLS) t++;
        }
        return detokenize(decoded, vocab);
    }

    public synchronized void close() {
        try { if (encSession != null) encSession.close(); } catch (Throwable ignored) {}
        try { if (decSession != null) decSession.close(); } catch (Throwable ignored) {}
        try { if (env != null) env.close(); } catch (Throwable ignored) {}
        encSession = null;
        decSession = null;
        env = null;
    }
}
