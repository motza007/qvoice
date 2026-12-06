package com.pmdeveloper.qvoice;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Local JSON persistence for QVoice recordings, transcripts, and summaries.
 */
public final class VoiceRepository {
    private static final String FILE_NAME = "qvoice_notes.json";

    private VoiceRepository() {}

    public static synchronized List<VoiceModels.VoiceNote> list(Context ctx) {
        List<VoiceModels.VoiceNote> out = new ArrayList<>();
        try {
            File f = new File(ctx.getFilesDir(), FILE_NAME);
            if (!f.exists()) return out;
            JSONArray arr = new JSONArray(readFile(f));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                List<String> sb = new ArrayList<>();
                JSONArray sba = o.optJSONArray("summaryBullets");
                if (sba != null) for (int j = 0; j < sba.length(); j++) sb.add(sba.optString(j));

                List<String> ai = new ArrayList<>();
                JSONArray aia = o.optJSONArray("actionItems");
                if (aia != null) for (int j = 0; j < aia.length(); j++) ai.add(aia.optString(j));

                List<String> kw = new ArrayList<>();
                JSONArray kwa = o.optJSONArray("keywords");
                if (kwa != null) for (int j = 0; j < kwa.length(); j++) kw.add(kwa.optString(j));

                out.add(new VoiceModels.VoiceNote(
                        o.optString("id"),
                        o.optString("title"),
                        o.optString("audioPath", ""),
                        o.optInt("durationSec", 0),
                        o.optString("transcript", ""),
                        sb,
                        ai,
                        kw,
                        o.optInt("speakerCount", 0),
                        o.optLong("createdAt", 0L)
                ));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static synchronized void saveAll(Context ctx, List<VoiceModels.VoiceNote> notes) {
        try {
            JSONArray arr = new JSONArray();
            for (VoiceModels.VoiceNote n : notes) {
                JSONObject o = new JSONObject();
                o.put("id", n.id);
                o.put("title", n.title);
                o.put("audioPath", n.audioPath);
                o.put("durationSec", n.durationSec);
                o.put("transcript", n.transcript);
                JSONArray sba = new JSONArray();
                for (String s : n.summaryBullets) sba.put(s);
                o.put("summaryBullets", sba);
                JSONArray aia = new JSONArray();
                for (String s : n.actionItems) aia.put(s);
                o.put("actionItems", aia);
                JSONArray kwa = new JSONArray();
                for (String s : n.keywords) kwa.put(s);
                o.put("keywords", kwa);
                o.put("speakerCount", n.speakerCount);
                o.put("createdAt", n.createdAt);
                arr.put(o);
            }
            writeFile(new File(ctx.getFilesDir(), FILE_NAME), arr.toString());
        } catch (Throwable ignored) {}
    }

    public static synchronized void upsert(Context ctx, VoiceModels.VoiceNote note) {
        List<VoiceModels.VoiceNote> all = list(ctx);
        boolean found = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(note.id)) {
                all.set(i, note);
                found = true;
                break;
            }
        }
        if (!found) all.add(0, note);
        saveAll(ctx, all);
    }

    public static synchronized void delete(Context ctx, String id) {
        List<VoiceModels.VoiceNote> all = list(ctx);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id.equals(id)) {
                String p = all.get(i).audioPath;
                if (p != null && !p.isEmpty()) {
                    try { new File(p).delete(); } catch (Throwable ignored) {}
                }
                all.remove(i);
            }
        }
        saveAll(ctx, all);
    }

    private static String readFile(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int read = 0;
            while (read < buf.length) {
                int r = fis.read(buf, read, buf.length - read);
                if (r < 0) break;
                read += r;
            }
            return new String(buf, 0, read, StandardCharsets.UTF_8);
        }
    }

    private static void writeFile(File f, String content) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        }
    }
}
