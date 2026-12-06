package com.pmdeveloper.qvoice;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Singularity Turbo On-Device OpenThai2.1-ASR-Edge Engine (ONNX Runtime Mobile 1.32.0, 16KB aligned).
 * - Adaptive big.LITTLE CPU thread affinity
 * - Zero-transpose MelFrontend.FlatFeatures + direct native FloatBuffer transfers
 * - Constant-RAM streaming pause-chunk transcription with [MM:SS] / [HH:MM:SS] paragraph timestamps
 */
public final class OpenThaiAsrEngine {
    public static final String BASE_HF_URL = "https://huggingface.co/iapp/OpenThai2.1-ASR-Edge-20261205/resolve/main/onnx/";
    public static final String FILE_ENCODER = "encoder.onnx";
    public static final String FILE_DECODER = "decoder_joint.onnx";

    private static final int BLANK_ID = 2048;
    private static final int[] DURATIONS = { 0, 1, 2, 3, 4 };
    private static final int MAX_SYMBOLS = 10;
    private static final int PRED_HIDDEN = 640;
    private static final int MAX_CHUNK_SEC = 90;

    public interface DownloadProgress {
        void onProgress(int pct, String stage);
    }

    public interface ProgressListener {
        void onProgress(int chunkIndex, int totalChunks, int pct, long elapsedMs);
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
            int cpus = Runtime.getRuntime().availableProcessors();
            int encThreads = Math.max(2, Math.min(6, cpus > 4 ? cpus - 2 : cpus));
            OrtSession.SessionOptions so = new OrtSession.SessionOptions();
            so.setIntraOpNumThreads(encThreads);
            so.setInterOpNumThreads(1);
            so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            so.setCPUArenaAllocator(false);
            so.addConfigEntry("session.intra_op.allow_spinning", "0");
            encSession = env.createSession(new File(modelsDir, FILE_ENCODER).getAbsolutePath(), so);
        }
        if (decSession == null) {
            OrtSession.SessionOptions so1 = new OrtSession.SessionOptions();
            so1.setIntraOpNumThreads(1);
            so1.setInterOpNumThreads(1);
            so1.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            so1.setCPUArenaAllocator(false);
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

    public static String formatTimestamp(int totalSec) {
        if (totalSec < 0) totalSec = 0;
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        if (h > 0) {
            return String.format(Locale.US, "[%d:%02d:%02d]", h, m, s);
        }
        return String.format(Locale.US, "[%02d:%02d]", m, s);
    }

    /** Transcribes a short (<= 6s) live microphone speech segment synchronously (thread-safe). */
    public synchronized String transcribeLiveSegment(float[] audio) throws Exception {
        ensureLoaded();
        if (audio == null || audio.length < 800) return "";
        return transcribeChunk(audio);
    }

    /** Streams a WAV file chunk-by-chunk from disk, prefixing pause paragraphs with timestamps. */
    public synchronized String transcribeWavStreaming(File wavFile, ProgressListener cb) throws Exception {
        ensureLoaded();
        VoiceRecorder.WavInfo info = VoiceRecorder.inspectWav(wavFile);
        if (info.totalFrames < 800) return "";

        List<Long> cuts = VoiceRecorder.scanPauseSplitPoints(wavFile, info, MAX_CHUNK_SEC);
        int totalChunks = Math.max(1, cuts.size() - 1);
        StringBuilder out = new StringBuilder();
        long t0Ms = System.currentTimeMillis();

        for (int i = 0; i < totalChunks; i++) {
            long startF = cuts.get(i);
            long endF = cuts.get(i + 1);
            float[] chunk = VoiceRecorder.readWavSliceAs16kMono(wavFile, info, startF, endF - startF);
            String txt = chunk.length >= 800 ? transcribeChunk(chunk) : "";
            if (!txt.isEmpty()) {
                if (out.length() > 0) out.append("\n\n");
                if (totalChunks > 1) {
                    int startSec = (int) (startF / Math.max(1, info.sampleRate));
                    out.append(formatTimestamp(startSec)).append(' ');
                }
                out.append(txt);
            }
            if (cb != null) {
                int pct = ((i + 1) * 100) / totalChunks;
                cb.onProgress(i + 1, totalChunks, pct, System.currentTimeMillis() - t0Ms);
            }
        }
        return out.toString();
    }

    /** Pause-splitting transcriber for in-memory float[] recordings of arbitrary length. */
    public synchronized String transcribe(float[] audio) throws Exception {
        ensureLoaded();
        if (audio == null || audio.length < 800) return "";
        int maxSamples = MAX_CHUNK_SEC * MelFrontend.SAMPLE_RATE;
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
                if (joined.length() > 0) joined.append("\n\n");
                int sec = pos / MelFrontend.SAMPLE_RATE;
                joined.append(formatTimestamp(sec)).append(' ').append(txt);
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
        MelFrontend.FlatFeatures feats = frontend.computeFlat(audio);
        int nFrames = feats.nFrames;

        OnnxTensor sigTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(feats.data), new long[]{ 1, MelFrontend.N_MELS, nFrames });
        OnnxTensor lenTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{ nFrames }), new long[]{ 1 });

        Map<String, OnnxTensor> encIn = new HashMap<>(4);
        encIn.put("audio_signal", sigTensor);
        encIn.put("length", lenTensor);

        float[] encFlat;
        int encDim;
        int encStrideT;
        long encLenVal;
        try (OrtSession.Result res = encSession.run(encIn)) {
            OnnxTensor encOutTensor = (OnnxTensor) res.get(0);
            long[] encShape = encOutTensor.getInfo().getShape(); // [1, 256, T]
            encDim = (int) encShape[1];
            encStrideT = (int) encShape[2];
            encFlat = new float[encDim * encStrideT];
            encOutTensor.getFloatBuffer().get(encFlat);
            long[] lenArr = (long[]) res.get(1).getValue();
            encLenVal = lenArr[0];
        } finally {
            sigTensor.close();
            lenTensor.close();
        }

        int T = (int) Math.min(encLenVal, encStrideT);
        int nd = DURATIONS.length;

        float[] h = new float[PRED_HIDDEN];
        float[] c = new float[PRED_HIDDEN];
        float[] hAlt = new float[PRED_HIDDEN];
        float[] cAlt = new float[PRED_HIDDEN];
        float[] vBuf = null;
        int[] tokArr = new int[]{ BLANK_ID };

        List<Integer> decoded = new ArrayList<>(Math.max(16, T / 3));
        float[] stepFrame = new float[encDim];
        Map<String, OnnxTensor> decIn = new HashMap<>(8);

        OnnxTensor oneT = OnnxTensor.createTensor(env, IntBuffer.wrap(new int[]{ 1 }), new long[]{ 1 });
        try {
            int t = 0;
            while (t < T) {
                for (int d = 0; d < encDim; d++) {
                    stepFrame[d] = encFlat[d * encStrideT + t];
                }
                OnnxTensor eoT = OnnxTensor.createTensor(env, FloatBuffer.wrap(stepFrame), new long[]{ 1, encDim, 1 });
                try {
                    int added = 0;
                    while (added < MAX_SYMBOLS) {
                        OnnxTensor tokT = OnnxTensor.createTensor(env, IntBuffer.wrap(tokArr), new long[]{ 1, 1 });
                        OnnxTensor hT = OnnxTensor.createTensor(env, FloatBuffer.wrap(h), new long[]{ 1, 1, PRED_HIDDEN });
                        OnnxTensor cT = OnnxTensor.createTensor(env, FloatBuffer.wrap(c), new long[]{ 1, 1, PRED_HIDDEN });

                        decIn.put("encoder_outputs", eoT);
                        decIn.put("targets", tokT);
                        decIn.put("target_length", oneT);
                        decIn.put("input_states_1", hT);
                        decIn.put("input_states_2", cT);

                        int bestTok = BLANK_ID;
                        int skip = 1;
                        try (OrtSession.Result dr = decSession.run(decIn)) {
                            FloatBuffer lb = ((OnnxTensor) dr.get(0)).getFloatBuffer();
                            int vLen = lb.remaining();
                            if (vBuf == null || vBuf.length != vLen) vBuf = new float[vLen];
                            lb.get(vBuf);

                            int vocabEnd = vLen - nd;
                            float maxV = -Float.MAX_VALUE;
                            for (int k = 0; k < vocabEnd; k++) {
                                float val = vBuf[k];
                                if (val > maxV) {
                                    maxV = val;
                                    bestTok = k;
                                }
                            }
                            int durIdx = 0;
                            float maxD = -Float.MAX_VALUE;
                            for (int di = 0; di < nd; di++) {
                                float val = vBuf[vocabEnd + di];
                                if (val > maxD) {
                                    maxD = val;
                                    durIdx = di;
                                }
                            }
                            skip = DURATIONS[durIdx];

                            if (bestTok != BLANK_ID) {
                                ((OnnxTensor) dr.get(2)).getFloatBuffer().get(hAlt);
                                ((OnnxTensor) dr.get(3)).getFloatBuffer().get(cAlt);
                                float[] tmpH = h; h = hAlt; hAlt = tmpH;
                                float[] tmpC = c; c = cAlt; cAlt = tmpC;
                                tokArr[0] = bestTok;
                            }
                        } finally {
                            tokT.close();
                            hT.close();
                            cT.close();
                        }

                        if (bestTok != BLANK_ID) {
                            decoded.add(bestTok);
                        } else if (skip == 0) {
                            added = MAX_SYMBOLS;
                            break;
                        }
                        added++;
                        t += skip;
                        if (skip != 0) break;
                    }
                    if (added >= MAX_SYMBOLS) t++;
                } finally {
                    eoT.close();
                }
            }
        } finally {
            oneT.close();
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
