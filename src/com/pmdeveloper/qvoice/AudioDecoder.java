package com.pmdeveloper.qvoice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Universal streaming audio decoder (MP3, M4A, AAC, OGG, FLAC, WAV -> 16kHz 16-bit mono PCM WAV).
 * Keeps RAM flat even on 1-2 hour recordings by streaming decoded blocks directly to disk.
 */
public final class AudioDecoder {
    private static final int TARGET_SR = 16000;

    private AudioDecoder() {}

    public static void decodeTo16kMonoWav(Context ctx, Uri uri, File outWav) throws Exception {
        File parent = outWav.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();

        File tmpSrc = null;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot open selected audio");

            // Read initial header probe (up to 4 KB) to check uncompressed 16-bit PCM WAV fast-path
            byte[] probe = new byte[4096];
            int probeLen = 0;
            while (probeLen < probe.length) {
                int r = in.read(probe, probeLen, probe.length - probeLen);
                if (r <= 0) break;
                probeLen += r;
            }

            if (tryStreamWavFastPath(probe, probeLen, in, outWav)) {
                return;
            }

            // Compressed format (MP3/M4A/AAC/OGG/FLAC) -> spill to temp cache file for MediaExtractor
            tmpSrc = new File(ctx.getCacheDir(), "qvoice_dec_" + System.currentTimeMillis() + ".bin");
            try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(tmpSrc), 65536)) {
                if (probeLen > 0) bos.write(probe, 0, probeLen);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                bos.flush();
            }
        }

        try {
            decodeWithMediaCodec(tmpSrc, outWav);
        } finally {
            if (tmpSrc != null && tmpSrc.exists()) tmpSrc.delete();
        }
    }

    private static boolean tryStreamWavFastPath(byte[] probe, int probeLen, InputStream tail, File outWav) throws Exception {
        if (probeLen < 44) return false;
        if (probe[0] != 'R' || probe[1] != 'I' || probe[2] != 'F' || probe[3] != 'F') return false;
        if (probe[8] != 'W' || probe[9] != 'A' || probe[10] != 'V' || probe[11] != 'E') return false;

        int audioFmt = -1, channels = 0, sampleRate = 0, bitsPerSample = 0;
        int dataStart = -1;
        int pos = 12;
        while (pos + 8 <= probeLen) {
            String cid = new String(probe, pos, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int csz = u32le(probe, pos + 4);
            int body = pos + 8;
            if ("fmt ".equals(cid) && body + 16 <= probeLen) {
                audioFmt = u16le(probe, body);
                channels = u16le(probe, body + 2);
                sampleRate = u32le(probe, body + 4);
                bitsPerSample = u16le(probe, body + 14);
            } else if ("data".equals(cid)) {
                dataStart = body;
                break;
            }
            if (csz < 0) return false;
            pos = body + csz + (csz & 1);
        }
        if (audioFmt != 1 || bitsPerSample != 16 || channels < 1 || sampleRate < 8000 || dataStart < 0) {
            return false;
        }

        // Fast pass-through if already 16kHz 16-bit mono PCM WAV
        if (sampleRate == TARGET_SR && channels == 1) {
            long totalAudioBytes = 0;
            try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outWav), 65536)) {
                bos.write(new byte[44]);
                int headAvail = Math.max(0, probeLen - dataStart);
                if (headAvail > 0) {
                    int even = headAvail & ~1;
                    bos.write(probe, dataStart, even);
                    totalAudioBytes += even;
                }
                byte[] buf = new byte[65536];
                int n;
                while ((n = tail.read(buf)) > 0) {
                    int even = n & ~1;
                    if (even > 0) {
                        bos.write(buf, 0, even);
                        totalAudioBytes += even;
                    }
                }
                bos.flush();
            }
            finalizeWavHeader(outWav, totalAudioBytes);
            return true;
        }

        // Streaming downmix & linear resample for non-16kHz or stereo PCM WAV
        int frameBytes = 2 * channels;
        double step = (double) sampleRate / TARGET_SR;
        StreamingResampler resampler = new StreamingResampler(step);
        long totalAudioBytes = 0;
        byte[] leftover = new byte[frameBytes];
        int leftCount = 0;

        try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outWav), 65536)) {
            bos.write(new byte[44]);
            byte[] ioBuf = new byte[65536];
            // Process remaining probe data first
            if (probeLen > dataStart) {
                totalAudioBytes += pumpPcm16Bytes(probe, dataStart, probeLen - dataStart, channels, frameBytes, leftover, new int[]{ leftCount }, resampler, bos);
                leftCount = resampler.tmpLeftover;
            }
            int n;
            while ((n = tail.read(ioBuf)) > 0) {
                totalAudioBytes += pumpPcm16Bytes(ioBuf, 0, n, channels, frameBytes, leftover, new int[]{ leftCount }, resampler, bos);
                leftCount = resampler.tmpLeftover;
            }
            bos.flush();
        }
        finalizeWavHeader(outWav, totalAudioBytes);
        return true;
    }

    private static long pumpPcm16Bytes(
            byte[] src, int off, int len, int channels, int frameBytes,
            byte[] leftover, int[] leftCountRef, StreamingResampler resampler, BufferedOutputStream bos) throws Exception {
        int left = leftCountRef[0];
        int i = off;
        int end = off + len;
        long written = 0;

        while (left > 0 && i < end) {
            leftover[left++] = src[i++];
            if (left == frameBytes) {
                written += resampler.pushFrame(pcm16MonoSample(leftover, 0, channels), bos);
                left = 0;
            }
        }
        while (i + frameBytes <= end) {
            written += resampler.pushFrame(pcm16MonoSample(src, i, channels), bos);
            i += frameBytes;
        }
        while (i < end) {
            leftover[left++] = src[i++];
        }
        leftCountRef[0] = left;
        resampler.tmpLeftover = left;
        return written;
    }

    private static float pcm16MonoSample(byte[] buf, int off, int channels) {
        if (channels == 1) {
            short s = (short) ((buf[off] & 0xFF) | (buf[off + 1] << 8));
            return s / 32768.0f;
        }
        float sum = 0f;
        for (int c = 0; c < channels; c++) {
            int p = off + c * 2;
            short s = (short) ((buf[p] & 0xFF) | (buf[p + 1] << 8));
            sum += s;
        }
        return (sum / channels) / 32768.0f;
    }

    private static void decodeWithMediaCodec(File srcFile, File outWav) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(srcFile.getAbsolutePath());
            int trackIdx = -1;
            MediaFormat trackFmt = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat fmt = extractor.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIdx = i;
                    trackFmt = fmt;
                    break;
                }
            }
            if (trackIdx < 0 || trackFmt == null) {
                throw new IllegalStateException("No audio track found in file");
            }
            extractor.selectTrack(trackIdx);
            String mime = trackFmt.getString(MediaFormat.KEY_MIME);
            int srcSr = trackFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? trackFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int srcCh = trackFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? trackFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            int pcmEnc = trackFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) ? trackFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(trackFmt, null, null, 0);
            codec.start();

            StreamingResampler resampler = new StreamingResampler((double) srcSr / TARGET_SR);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            long totalAudioBytes = 0;

            try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outWav), 65536)) {
                bos.write(new byte[44]);
                while (!outputDone) {
                    if (!inputDone) {
                        int inIdx = codec.dequeueInputBuffer(10000);
                        if (inIdx >= 0) {
                            ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                            int sampleSize = extractor.readSampleData(inBuf, 0);
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.getSampleTime(), 0);
                                extractor.advance();
                            }
                        }
                    }

                    int outIdx = codec.dequeueOutputBuffer(info, 10000);
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = codec.getOutputFormat();
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcSr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEnc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        resampler.setStep((double) srcSr / TARGET_SR);
                    } else if (outIdx >= 0) {
                        ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            ByteBuffer le = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN);
                            if (pcmEnc == AudioFormat.ENCODING_PCM_FLOAT) {
                                int nFrames = info.size / (4 * Math.max(1, srcCh));
                                for (int f = 0; f < nFrames; f++) {
                                    float sum = 0f;
                                    for (int c = 0; c < srcCh; c++) sum += le.getFloat();
                                    totalAudioBytes += resampler.pushFrame(sum / srcCh, bos);
                                }
                            } else {
                                int nFrames = info.size / (2 * Math.max(1, srcCh));
                                for (int f = 0; f < nFrames; f++) {
                                    float sum = 0f;
                                    for (int c = 0; c < srcCh; c++) sum += le.getShort();
                                    totalAudioBytes += resampler.pushFrame((sum / srcCh) / 32768.0f, bos);
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true;
                        }
                    }
                }
                bos.flush();
            }
            finalizeWavHeader(outWav, totalAudioBytes);
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) {}
            try { extractor.release(); } catch (Throwable ignored) {}
        }
    }

    private static final class StreamingResampler {
        private double step;
        private double srcPos = 0.0;
        private long srcIndex = -1;
        private float prevSample = 0f;
        private final byte[] out2 = new byte[2];
        int tmpLeftover = 0;

        StreamingResampler(double step) {
            this.step = step;
        }

        void setStep(double step) {
            this.step = step;
        }

        int pushFrame(float curSample, BufferedOutputStream bos) throws Exception {
            srcIndex++;
            if (srcIndex == 0) {
                prevSample = curSample;
                return emitShort(curSample, bos);
            }
            int written = 0;
            while (srcPos + step <= srcIndex) {
                srcPos += step;
                float frac = (float) (srcPos - (srcIndex - 1));
                if (frac < 0f) frac = 0f;
                if (frac > 1f) frac = 1f;
                float interp = prevSample * (1f - frac) + curSample * frac;
                written += emitShort(interp, bos);
            }
            prevSample = curSample;
            return written;
        }

        private int emitShort(float v, BufferedOutputStream bos) throws Exception {
            if (v > 1f) v = 1f;
            else if (v < -1f) v = -1f;
            short s = (short) Math.round(v * 32767.0f);
            out2[0] = (byte) (s & 0xFF);
            out2[1] = (byte) ((s >> 8) & 0xFF);
            bos.write(out2, 0, 2);
            return 2;
        }
    }

    private static void finalizeWavHeader(File wav, long audioBytes) throws Exception {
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

    private static int u16le(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static int u32le(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }
}
