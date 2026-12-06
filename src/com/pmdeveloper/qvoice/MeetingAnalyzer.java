package com.pmdeveloper.qvoice;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java Meeting Minutes Extractor: splits raw speech transcripts into clean plain-text
 * summary bullets & Thai/English action items with ZERO raw JSON/Markdown artifacts (KAIZEN-016).
 */
public final class MeetingAnalyzer {
    private MeetingAnalyzer() {}

    public static VoiceModels.VoiceNote buildNote(String audioPath, int durationSec, String rawTranscript) {
        String clean = cleanText(rawTranscript);
        List<String> clauses = splitClauses(clean);

        String title = pickTitle(clauses);
        List<String> actions = new ArrayList<>();
        List<String> bullets = new ArrayList<>();

        for (String c : clauses) {
            String low = c.toLowerCase(Locale.US);
            boolean isAction = c.contains("ต้อง") || c.contains("ฝาก") || c.contains("นัด") || c.contains("ส่ง")
                    || c.contains("เช็ก") || c.contains("เตรียม") || c.contains("สรุป") || c.contains("ภายใน")
                    || low.contains("todo") || low.contains("action") || low.contains("follow up")
                    || low.contains("send") || low.contains("prepare") || low.contains("deadline") || low.contains("schedule");
            if (isAction && actions.size() < 6) {
                actions.add(limitLen(c, 96));
            } else if (bullets.size() < 6) {
                bullets.add(limitLen(c, 96));
            }
        }
        if (bullets.isEmpty() && !clean.isEmpty()) {
            bullets.add(limitLen(clean, 110));
        }

        return new VoiceModels.VoiceNote(
                "vn_" + System.currentTimeMillis(),
                title,
                audioPath,
                durationSec,
                clean,
                bullets,
                actions,
                System.currentTimeMillis()
        );
    }

    public static String cleanText(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("\\s+", " ").replace("<unk>", "").replace("<pad>", "").trim();
    }

    private static List<String> splitClauses(String text) {
        List<String> out = new ArrayList<>();
        if (text.isEmpty()) return out;
        // Split on sentence punctuation or Thai spaces when clauses are separated cleanly
        String[] parts = text.split("[\\.!\\?\\n]+|(?<=\\s{2})");
        for (String p : parts) {
            String t = p.trim();
            if (t.length() >= 4) out.add(t);
        }
        if (out.isEmpty()) {
            // Fallback chunking every ~70 chars at word boundaries
            int idx = 0;
            while (idx < text.length()) {
                int end = Math.min(text.length(), idx + 72);
                if (end < text.length()) {
                    int sp = text.lastIndexOf(' ', end);
                    if (sp > idx + 25) end = sp;
                }
                String seg = text.substring(idx, end).trim();
                if (!seg.isEmpty()) out.add(seg);
                idx = end;
            }
        }
        return out;
    }

    private static String pickTitle(List<String> clauses) {
        if (!clauses.isEmpty()) return limitLen(clauses.get(0), 46);
        String ts = new SimpleDateFormat("dd MMM HH:mm", Locale.US).format(new Date());
        return "Voice Memo · " + ts;
    }

    public static String toMarkdown(VoiceModels.VoiceNote n) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(n.title).append("\n\n");
        if (!n.summaryBullets.isEmpty()) {
            sb.append("## Key Summary\n");
            for (String b : n.summaryBullets) sb.append("- ").append(b).append('\n');
            sb.append('\n');
        }
        if (!n.actionItems.isEmpty()) {
            sb.append("## Action Items\n");
            for (String a : n.actionItems) sb.append("- [ ] ").append(a).append('\n');
            sb.append('\n');
        }
        sb.append("## Full Transcript\n").append(n.transcript).append('\n');
        return sb.toString();
    }

    private static String limitLen(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
