package com.pmdeveloper.qvoice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;

/**
 * Records 16kHz 16-bit mono PCM directly to WAV with live RMS level updates for the Studio Waveform,
 * plus clean 16-bit PCM WAV decoding into float[] for OpenThai2.1-ASR-Edge.
 */
public final class VoiceRecorder {
    public interface LevelListener {
        void onLevel(float rms01, int elapsedSec);
    }

    private volatile boolean recording = false;
    private Thread recThread;
    private File currentFile;
    private long startMs;

    public boolean isRecording() { return recording; }
    public File getCurrentFile() { return currentFile; }
    public int getElapsedSec() { return recording ? Math.max(0, (int) ((System.currentTimeMillis() - startMs) / 1000L)) : 0; }

    public synchronized void start(Context ctx, LevelListener listener) {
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
                    }
                }
                fos.flush();
                writeWavHeader(currentFile, totalAudioBytes);
            } catch (Throwable ignored) {
            } finally {
                try { ar.stop(); } catch (Throwable ignored) {}
                try { ar.release(); } catch (Throwable ignored) {}
            }
        });
        recThread.start();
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

    /** Decodes 16-bit PCM WAV (auto downmixes stereo & linearly resamples to 16kHz) to float[-1..1]. */
    public static float[] readWavAs16kMono(File wav) throws Exception {
        byte[] all;
        try (FileInputStream fis = new FileInputStream(wav)) {
            all = fis.readAllBytes();
        }
        if (all.length < 44) return new float[0];
        int channels = (all[22] & 0xFF) | ((all[23] & 0xFF) << 8);
        int sr = (all[24] & 0xFF) | ((all[25] & 0xFF) << 8) | ((all[26] & 0xFF) << 16) | ((all[27] & 0xFF) << 24);
        if (channels < 1) channels = 1;
        if (sr < 8000) sr = 16000;

        // Locate 'data' chunk robustly
        int dataOff = 44;
        for (int i = 12; i < Math.min(all.length - 8, 512); ) {
            if (all[i] == 'd' && all[i+1] == 'a' && all[i+2] == 't' && all[i+3] == 'a') {
                dataOff = i + 8;
                break;
            }
            int sz = (all[i+4] & 0xFF) | ((all[i+5] & 0xFF) << 8) | ((all[i+6] & 0xFF) << 16) | ((all[i+7] & 0xFF) << 24);
            i += 8 + Math.max(0, sz);
        }
        int frameBytes = 2 * channels;
        int nFrames = Math.max(0, (all.length - dataOff) / frameBytes);
        float[] mono = new float[nFrames];
        for (int f = 0; f < nFrames; f++) {
            float sum = 0f;
            int base = dataOff + f * frameBytes;
            for (int c = 0; c < channels; c++) {
                short s = (short) ((all[base + c * 2] & 0xFF) | (all[base + c * 2 + 1] << 8));
                sum += s / 32768.0f;
            }
            mono[f] = sum / channels;
        }
        if (sr == 16000) return mono;
        int targetLen = Math.max(1, (int) Math.round(mono.length * (16000.0 / sr)));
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
}
