package com.pmdeveloper.qvoice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/**
 * Records 16kHz 16-bit mono PCM directly to WAV with live RMS level updates,
 * and provides constant-memory streaming inspection, pause-split scanning, and slicing
 * so 1-2 hour recordings decode safely with tiny RAM overhead.
 */
public final class VoiceRecorder {
    public interface LevelListener {
        void onLevel(float rms01, int elapsedSec);
    }

    public interface SegmentListener {
        void onSpeechSegment(float[] pcm16k, int startSec);
    }

    public static final class WavInfo {
        public final int sampleRate;
        public final int channels;
        public final long dataOffset;
        public final long totalFrames;
        public final int durationSec;

        public WavInfo(int sampleRate, int channels, long dataOffset, long totalFrames, int durationSec) {
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.dataOffset = dataOffset;
            this.totalFrames = totalFrames;
            this.durationSec = durationSec;
        }
    }

    private volatile boolean recording = false;
    private Thread recThread;
    private File currentFile;
    private long startMs;

    public boolean isRecording() { return recording; }
    public File getCurrentFile() { return currentFile; }
    public int getElapsedSec() { return recording ? Math.max(0, (int) ((System.currentTimeMillis() - startMs) / 1000L)) : 0; }

    public synchronized void start(Context ctx, LevelListener listener) {
        start(ctx, listener, null);
    }

    public synchronized void start(Context ctx, LevelListener listener, SegmentListener segListener) {
        if (recording) return;
        File dir = new File(ctx.getFilesDir(), "recordings");
        if (!dir.exists()) dir.mkdirs();
        currentFile = new File(dir, "rec_" + System.currentTimeMillis() + ".wav");
        recording = true;
        startMs = System.currentTimeMillis();

        recThread = new Thread(() -> {
            int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf * 2, 4096);
            AudioRecord ar = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            byte[] buf = new byte[bufSize];
            long totalAudioBytes = 0;
            LiveSegmenter segmenter = segListener != null ? new LiveSegmenter() : null;
            try (FileOutputStream fos = new FileOutputStream(currentFile)) {
                fos.write(new byte[44]); // WAV header placeholder
                ar.startRecording();
                while (recording) {
                    int n = ar.read(buf, 0, buf.length);
                    if (n > 0) {
                        fos.write(buf, 0, n);
                        totalAudioBytes += n;
                        if (listener != null) {
                            double sumSq = 0.0;
                            int samples = n / 2;
                            for (int i = 0; i < n - 1; i += 2) {
                                short s = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                                sumSq += s * s;
                            }
                            float rms = (float) Math.min(1.0, Math.sqrt(sumSq / Math.max(1, samples)) / 12000.0);
                            listener.onLevel(rms, (int) ((System.currentTimeMillis() - startMs) / 1000L));
                        }
                        if (segmenter != null) {
                            segmenter.feedPcm16(buf, n, segListener);
                        }
                    }
                }
                fos.flush();
                writeWavHeader(currentFile, totalAudioBytes);
            } catch (Throwable ignored) {
            } finally {
                if (segmenter != null) segmenter.flush(segListener);
                try { ar.stop(); } catch (Throwable ignored) {}
                try { ar.release(); } catch (Throwable ignored) {}
            }
        });
        recThread.start();
    }

    /**
     * Real-time 16kHz VAD pause segmenter: keeps a 0.25s silence pre-roll,
     * detects speech RMS >= 0.022, and emits <= 6.0s segments cleanly at >= 0.55s pauses.
     */
    public static final class LiveSegmenter {
        private static final int SR = 16000;
        private static final int FRAME = 800; // 50ms micro-frame
        private static final int PRE_ROLL = 4000; // 0.25s
        private static final int MAX_SAMPLES = 96000; // 6.0s
        private static final int MIN_PAUSE = 8800; // 0.55s
        private static final int MIN_EMIT = 16000; // 1.0s
        private static final int MIN_FLUSH = 4800; // 0.3s
        private static final float SPEECH_RMS = 0.022f;

        private final float[] preRoll = new float[PRE_ROLL];
        private int preRollPos = 0;
        private int preRollCount = 0;

        private final float[] segBuf = new float[MAX_SAMPLES];
        private int segLen = 0;
        private boolean inSpeech = false;
        private int quietSamples = 0;
        private long totalSamples = 0;
        private long segStartSample = 0;

        private final float[] block = new float[FRAME];
        private int blockPos = 0;

        public void feedPcm16(byte[] buf, int byteLen, SegmentListener cb) {
            int n = byteLen - (byteLen & 1);
            for (int i = 0; i < n; i += 2) {
                short s = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                block[blockPos++] = s / 32768.0f;
                if (blockPos == FRAME) {
                    processFrame(block, FRAME, cb);
                    blockPos = 0;
                }
            }
        }

        public void feedFloats(float[] samples, int count, SegmentListener cb) {
            for (int i = 0; i < count; i++) {
                block[blockPos++] = samples[i];
                if (blockPos == FRAME) {
                    processFrame(block, FRAME, cb);
                    blockPos = 0;
                }
            }
        }

        private void processFrame(float[] f, int len, SegmentListener cb) {
            double sq = 0.0;
            for (int i = 0; i < len; i++) sq += f[i] * f[i];
            float rms = (float) Math.sqrt(sq / Math.max(1, len));
            boolean voiced = rms >= SPEECH_RMS;

            if (!inSpeech) {
                if (voiced) {
                    inSpeech = true;
                    int rollCopy = Math.min(preRollCount, PRE_ROLL);
                    segStartSample = Math.max(0L, totalSamples - rollCopy);
                    segLen = 0;
                    int startIdx = (preRollPos - rollCopy + PRE_ROLL) % PRE_ROLL;
                    for (int i = 0; i < rollCopy && segLen < MAX_SAMPLES; i++) {
                        segBuf[segLen++] = preRoll[(startIdx + i) % PRE_ROLL];
                    }
                    appendFrame(f, len, cb);
                    quietSamples = 0;
                } else {
                    for (int i = 0; i < len; i++) {
                        preRoll[preRollPos] = f[i];
                        preRollPos = (preRollPos + 1) % PRE_ROLL;
                        if (preRollCount < PRE_ROLL) preRollCount++;
                    }
                }
            } else {
                appendFrame(f, len, cb);
                if (voiced) quietSamples = 0;
                else quietSamples += len;

                if (inSpeech && quietSamples >= MIN_PAUSE && segLen >= MIN_EMIT) {
                    emitCurrent(cb);
                    inSpeech = false;
                    quietSamples = 0;
                    preRollCount = 0;
                    preRollPos = 0;
                }
            }
            totalSamples += len;
        }

        private void appendFrame(float[] f, int len, SegmentListener cb) {
            int rem = MAX_SAMPLES - segLen;
            int take = Math.min(len, rem);
            System.arraycopy(f, 0, segBuf, segLen, take);
            segLen += take;
            if (segLen >= MAX_SAMPLES) {
                emitCurrent(cb);
                segStartSample = totalSamples + take;
                int left = len - take;
                if (left > 0) {
                    System.arraycopy(f, take, segBuf, 0, left);
                    segLen = left;
                }
            }
        }

        private void emitCurrent(SegmentListener cb) {
            if (segLen > 0 && cb != null) {
                float[] copy = new float[segLen];
                System.arraycopy(segBuf, 0, copy, 0, segLen);
                cb.onSpeechSegment(copy, (int) (segStartSample / SR));
            }
            segLen = 0;
        }

        public void flush(SegmentListener cb) {
            if (blockPos > 0) {
                processFrame(block, blockPos, cb);
                blockPos = 0;
            }
            if (inSpeech && segLen >= MIN_FLUSH) {
                emitCurrent(cb);
            }
            inSpeech = false;
            segLen = 0;
            quietSamples = 0;
        }
    }

    public synchronized File stop() {
        recording = false;
        if (recThread != null) {
            try { recThread.join(1500); } catch (InterruptedException ignored) {}
            recThread = null;
        }
        return currentFile;
    }

    private static void writeWavHeader(File wav, long audioBytes) throws Exception {
        long byteRate = 16000L * 2L;
        long totalDataLen = audioBytes + 36L;
        byte[] h = new byte[44];
        h[0]='R'; h[1]='I'; h[2]='F'; h[3]='F';
        h[4]=(byte)(totalDataLen & 0xff); h[5]=(byte)((totalDataLen>>8)&0xff);
        h[6]=(byte)((totalDataLen>>16)&0xff); h[7]=(byte)((totalDataLen>>24)&0xff);
        h[8]='W'; h[9]='A'; h[10]='V'; h[11]='E';
        h[12]='f'; h[13]='m'; h[14]='t'; h[15]=' ';
        h[16]=16; h[20]=1; h[22]=1;
        h[24]=(byte)(16000 & 0xff); h[25]=(byte)((16000>>8)&0xff);
        h[28]=(byte)(byteRate & 0xff); h[29]=(byte)((byteRate>>8)&0xff);
        h[32]=2; h[34]=16;
        h[36]='d'; h[37]='a'; h[38]='t'; h[39]='a';
        h[40]=(byte)(audioBytes & 0xff); h[41]=(byte)((audioBytes>>8)&0xff);
        h[42]=(byte)((audioBytes>>16)&0xff); h[43]=(byte)((audioBytes>>24)&0xff);
        try (RandomAccessFile raf = new RandomAccessFile(wav, "rw")) {
            raf.seek(0);
            raf.write(h);
        }
    }

    /** Inspects WAV header (<= 4 KB read) without loading audio payload into memory. */
    public static WavInfo inspectWav(File wav) throws Exception {
        long fileLen = wav.length();
        if (fileLen < 44) return new WavInfo(16000, 1, 44, 0, 0);
        int hdrLen = (int) Math.min(4096L, fileLen);
        byte[] hdr = new byte[hdrLen];
        try (RandomAccessFile raf = new RandomAccessFile(wav, "r")) {
            raf.readFully(hdr);
        }
        int channels = (hdr[22] & 0xFF) | ((hdr[23] & 0xFF) << 8);
        int sr = (hdr[24] & 0xFF) | ((hdr[25] & 0xFF) << 8) | ((hdr[26] & 0xFF) << 16) | ((hdr[27] & 0xFF) << 24);
        if (channels < 1) channels = 1;
        if (sr < 8000) sr = 16000;

        long dataOffset = 44;
        long dataBytes = Math.max(0L, fileLen - 44L);
        for (int i = 12; i < hdrLen - 8; ) {
            int sz = (hdr[i+4] & 0xFF) | ((hdr[i+5] & 0xFF) << 8) | ((hdr[i+6] & 0xFF) << 16) | ((hdr[i+7] & 0xFF) << 24);
            if (hdr[i] == 'd' && hdr[i+1] == 'a' && hdr[i+2] == 't' && hdr[i+3] == 'a') {
                dataOffset = i + 8L;
                long avail = Math.max(0L, fileLen - dataOffset);
                dataBytes = (sz > 0 && sz <= avail) ? sz : avail;
                break;
            }
            if (sz < 0) break;
            i += 8 + sz + (sz & 1);
        }
        int frameBytes = 2 * channels;
        long totalFrames = dataBytes / frameBytes;
        int durSec = Math.max(0, (int) (totalFrames / sr));
        return new WavInfo(sr, channels, dataOffset, totalFrames, durSec);
    }

    /**
     * Streams WAV in 64 KB buffers to compute 200ms RMS blocks and find quiet pause cut frames
     * every <= maxChunkSec, returning [0, cut1, cut2, ..., totalFrames].
     */
    public static List<Long> scanPauseSplitPoints(File wav, WavInfo info, int maxChunkSec) throws Exception {
        List<Long> cuts = new ArrayList<>();
        cuts.add(0L);
        long maxFrames = (long) maxChunkSec * info.sampleRate;
        if (info.totalFrames <= maxFrames) {
            cuts.add(info.totalFrames);
            return cuts;
        }

        // Compute mean square energy per 200ms block while streaming sequentially from disk
        int blockFrames = Math.max(1, info.sampleRate / 5); // 200ms
        int nBlocks = (int) ((info.totalFrames + blockFrames - 1) / blockFrames);
        float[] blockRms = new float[nBlocks];

        int frameBytes = 2 * info.channels;
        byte[] buf = new byte[(65536 / frameBytes) * frameBytes];
        try (RandomAccessFile raf = new RandomAccessFile(wav, "r")) {
            raf.seek(info.dataOffset);
            long remBytes = info.totalFrames * frameBytes;
            long frameCursor = 0;
            int curBlock = 0;
            double blockSq = 0.0;
            long blockCount = 0;

            while (remBytes > 0) {
                int toRead = (int) Math.min(buf.length, remBytes);
                int n = raf.read(buf, 0, toRead);
                if (n <= 0) break;
                int usable = n - (n % frameBytes);
                for (int off = 0; off < usable; off += frameBytes) {
                    float mono = 0f;
                    for (int c = 0; c < info.channels; c++) {
                        short s = (short) ((buf[off + c * 2] & 0xFF) | (buf[off + c * 2 + 1] << 8));
                        mono += s / 32768.0f;
                    }
                    mono /= info.channels;
                    blockSq += mono * mono;
                    blockCount++;
                    frameCursor++;
                    if (blockCount == blockFrames && curBlock < nBlocks) {
                        blockRms[curBlock++] = (float) Math.sqrt(blockSq / blockCount);
                        blockSq = 0.0;
                        blockCount = 0;
                    }
                }
                remBytes -= n;
            }
            if (blockCount > 0 && curBlock < nBlocks) {
                blockRms[curBlock] = (float) Math.sqrt(blockSq / blockCount);
            }
        }

        int maxBlocks = Math.max(10, (int) (maxFrames / blockFrames));
        int minBlocks = Math.max(5, (int) (maxBlocks * 0.65));
        int posBlock = 0;
        while (nBlocks - posBlock > maxBlocks) {
            int lo = posBlock + minBlocks;
            int hi = Math.min(nBlocks - 1, posBlock + maxBlocks);
            int bestB = hi;
            float minRms = Float.MAX_VALUE;
            for (int b = lo; b <= hi; b++) {
                if (blockRms[b] < minRms) {
                    minRms = blockRms[b];
                    bestB = b;
                }
            }
            long cutFrame = Math.min(info.totalFrames, (long) bestB * blockFrames);
            cuts.add(cutFrame);
            posBlock = bestB;
        }
        cuts.add(info.totalFrames);
        return cuts;
    }

    /** Reads only [startFrame .. startFrame + frameCount) from disk and returns 16kHz mono float[-1..1]. */
    public static float[] readWavSliceAs16kMono(File wav, WavInfo info, long startFrame, long frameCount) throws Exception {
        if (frameCount <= 0 || startFrame >= info.totalFrames) return new float[0];
        long count = Math.min(frameCount, info.totalFrames - startFrame);
        int nFrames = (int) count;
        int frameBytes = 2 * info.channels;
        float[] mono = new float[nFrames];
        byte[] buf = new byte[(65536 / frameBytes) * frameBytes];

        try (RandomAccessFile raf = new RandomAccessFile(wav, "r")) {
            raf.seek(info.dataOffset + startFrame * frameBytes);
            long remBytes = count * frameBytes;
            int outIdx = 0;
            while (remBytes > 0 && outIdx < nFrames) {
                int toRead = (int) Math.min(buf.length, remBytes);
                int n = raf.read(buf, 0, toRead);
                if (n <= 0) break;
                int usable = n - (n % frameBytes);
                for (int off = 0; off < usable && outIdx < nFrames; off += frameBytes) {
                    float sum = 0f;
                    for (int c = 0; c < info.channels; c++) {
                        short s = (short) ((buf[off + c * 2] & 0xFF) | (buf[off + c * 2 + 1] << 8));
                        sum += s / 32768.0f;
                    }
                    mono[outIdx++] = sum / info.channels;
                }
                remBytes -= n;
            }
        }

        if (info.sampleRate == 16000) return mono;
        int targetLen = Math.max(1, (int) Math.round(mono.length * (16000.0 / info.sampleRate)));
        float[] resampled = new float[targetLen];
        double ratio = (double) (mono.length - 1) / Math.max(1, targetLen - 1);
        for (int i = 0; i < targetLen; i++) {
            double srcPos = i * ratio;
            int i0 = (int) srcPos;
            int i1 = Math.min(mono.length - 1, i0 + 1);
            float frac = (float) (srcPos - i0);
            resampled[i] = mono[i0] * (1f - frac) + mono[i1] * frac;
        }
        return resampled;
    }

    /** Convenience full-file reader built on streaming slice loader. */
    public static float[] readWavAs16kMono(File wav) throws Exception {
        WavInfo info = inspectWav(wav);
        return readWavSliceAs16kMono(wav, info, 0L, info.totalFrames);
    }
}
