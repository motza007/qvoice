package com.pmdeveloper.qvoice;

import java.text.BreakIterator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java Smart Meeting Minutes Extractor:
 * - Preserves turn newlines ([MM:SS] Speaker N: ...) instead of flattening transcripts
 * - Uses Thai BreakIterator + TF/Entity scoring to extract top Keywords & Key Summary bullets
 * - Captures Action Items with speaker + timestamp context (ZERO JSON/Markdown noise)
 */
public final class MeetingAnalyzer {
    private static final Pattern SPK_PAT = Pattern.compile("(?:ผู้พูด|Speaker)\\s+(\\d+)");
    private static final Pattern PREFIX_PAT = Pattern.compile("^(\\[\\d+(?::\\d{2}){1,2}\\]\\s*(?:(?:ผู้พูด|Speaker)\\s+\\d+:\\s*)?)");

    private static final Set<String> STOPWORDS = new HashSet<>(Arrays.asList(
            "ครับ", "ค่ะ", "นะ", "นะคะ", "นะครับ", "นะฮะ", "ฮะ", "เออ", "อ่า", "อือ", "คือ", "ก็",
            "แล้ว", "และ", "หรือ", "แต่", "ว่า", "ที่", "ใน", "ของ", "ได้", "มี", "เป็น", "จะ", "ไม่",
            "ให้", "ไป", "มา", "อยู่", "นี้", "นั้น", "อัน", "คน", "ตัว", "มัน", "เขา", "เรา", "ผม", "คุณ", "พี่",
            "กัน", "เลย", "ด้วย", "จาก", "กับ", "บน", "แบบ", "อย่าง", "อะไร", "ยังไง", "ทำไม", "ไหม", "หรอ", "เหรอ",
            "สิ", "เนาะ", "เนี่ย", "เนี่", "อะ", "จ้ะ", "ใช่", "โอเค", "จริง", "ๆ", "มาก", "หน่อย", "อีก", "ขึ้น", "ลง",
            "ออก", "เข้า", "ตอน", "วัน", "นี้แหละ", "ตรง", "ยัง", "แค่", "ถ้า", "เพราะ", "เมื่อ", "ซึ่ง", "โดย", "ผู้พูด",
            "บอก", "ไม่รู้", "ต้อง", "กลับ", "พูด", "รู้", "คิด", "เห็น", "เอา", "ทำ", "ใช้", "ดู", "ฟัง", "ถาม", "ตอบ",
            "เรื่อง", "แบบนี้", "ตรงนี้", "อันนี้", "ตอนนั้น", "วันนี้", "ก็เลย", "แล้วก็", "จริงๆ", "เหมือน", "ประมาณ",
            "รู้สึก", "อาจจะ", "ไม่ได้", "ไม่มี", "ไม่ใช่", "ได้ไหม", "เท่าไหร่", "ครับผม", "โอ้โห", "เฮ้ย", "เอ่อ", "อ๋อ",
            "อืม", "จริงจริง", "คนอื่น", "บางคน",
            "the", "and", "for", "that", "this", "with", "you", "are", "was", "have", "from", "not", "speaker"
    ));

    private MeetingAnalyzer() {}

    public static VoiceModels.VoiceNote buildNote(String audioPath, int durationSec, String rawTranscript) {
        return buildNote(audioPath, durationSec, rawTranscript, true, true);
    }

    public static VoiceModels.VoiceNote buildNote(
            String audioPath, int durationSec, String rawTranscript, boolean enableSummary, boolean filterFillers) {
        String clean = cleanPreservingLines(rawTranscript);
        if (filterFillers) clean = stripFillerWords(clean);
        List<String> turns = splitTurns(clean);

        int speakerCount = countSpeakers(clean);
        List<String> keywords = enableSummary ? extractKeywords(clean, 7) : Collections.emptyList();
        List<String> actions = new ArrayList<>();
        List<String> candidateBullets = new ArrayList<>();

        if (enableSummary) {
            for (String turn : turns) {
                String low = turn.toLowerCase(Locale.US);
                boolean isAction = turn.contains("ต้อง") || turn.contains("ฝาก") || turn.contains("นัด")
                        || turn.contains("ส่ง") || turn.contains("เช็ก") || turn.contains("เตรียม")
                        || turn.contains("ภายใน") || turn.contains("ช่วย")
                        || turn.contains("วางแผน") || turn.contains("ตรวจสอบ")
                        || low.contains("todo") || low.contains("action") || low.contains("follow up")
                        || low.contains("send") || low.contains("prepare") || low.contains("deadline") || low.contains("schedule");
                if (isAction && actions.size() < 6) {
                    actions.add(limitLen(turn, 108));
                } else {
                    candidateBullets.add(turn);
                }
            }
        }

        List<String> bullets = enableSummary ? selectTopBullets(candidateBullets, keywords, 5) : Collections.emptyList();
        if (enableSummary && bullets.isEmpty() && turns.size() > 1) {
            for (String cand : turns) {
                String cleanCand = limitLen(PREFIX_PAT.matcher(cand).replaceFirst("").trim(), 108);
                if (!cleanCand.isEmpty() && !actions.contains(limitLen(cand, 108))) {
                    bullets = Collections.singletonList(cleanCand);
                    break;
                }
            }
        }

        String title = pickTitle(turns, keywords);

        return new VoiceModels.VoiceNote(
                "vn_" + System.currentTimeMillis(),
                title,
                audioPath,
                durationSec,
                clean,
                bullets,
                actions,
                keywords,
                speakerCount,
                System.currentTimeMillis()
        );
    }

    /** Removes common spoken Thai filler interjections while keeping line structure & meaning intact. */
    public static String stripFillerWords(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String[] fillers = {
                "เอ่อ", "อ่า", "อือ", "อืม", "อ๋อ", "นะฮะ", "เนี่ย", "อ่ะ", "เงี้ย", "โอ้โห", "เฮ้ย"
        };
        String[] lines = raw.split("\n+");
        StringBuilder out = new StringBuilder();
        for (String ln : lines) {
            String s = ln;
            for (String fl : fillers) {
                s = s.replace(fl, " ");
            }
            s = s.replaceAll("(?<=\\s|^)เออ(?=\\s|$)", " ");
            s = s.replaceAll("[ \\t]+", " ").trim();
            if (!s.isEmpty()) {
                if (out.length() > 0) out.append("\n\n");
                out.append(s);
            }
        }
        return out.toString();
    }

    /** Recomputes keywords, summary, actions, and speaker count after manual title/transcript edits. */
    public static VoiceModels.VoiceNote rebuildEditedNote(VoiceModels.VoiceNote orig, String newTitle, String newTranscript) {
        return rebuildEditedNote(orig, newTitle, newTranscript, true, false);
    }

    public static VoiceModels.VoiceNote rebuildEditedNote(
            VoiceModels.VoiceNote orig, String newTitle, String newTranscript, boolean enableSummary, boolean filterFillers) {
        VoiceModels.VoiceNote rebuilt = buildNote(orig.audioPath, orig.durationSec, newTranscript, enableSummary, filterFillers);
        String title = (newTitle != null && !newTitle.trim().isEmpty()) ? newTitle.trim() : rebuilt.title;
        return new VoiceModels.VoiceNote(
                orig.id,
                title,
                orig.audioPath,
                orig.durationSec,
                rebuilt.transcript,
                rebuilt.summaryBullets,
                rebuilt.actionItems,
                rebuilt.keywords,
                rebuilt.speakerCount,
                orig.createdAt
        );
    }

    /** Cleans spaces inside lines while preserving multi-turn paragraph breaks (\n\n). */
    public static String cleanPreservingLines(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replace("\r\n", "\n").replace("<unk>", "").replace("<pad>", "");
        String[] lines = cleaned.split("\n+");
        StringBuilder sb = new StringBuilder();
        for (String ln : lines) {
            String t = ln.replaceAll("[ \\t]+", " ").trim();
            if (!t.isEmpty()) {
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(t);
            }
        }
        return sb.toString();
    }

    public static String cleanText(String raw) {
        return cleanPreservingLines(raw);
    }

    private static List<String> splitTurns(String text) {
        List<String> out = new ArrayList<>();
        if (text.isEmpty()) return out;
        String[] blocks = text.split("\n+");
        for (String b : blocks) {
            String t = b.trim();
            if (t.length() > 140) {
                int idx = 0;
                while (idx < t.length()) {
                    int end = Math.min(t.length(), idx + 100);
                    if (end < t.length()) {
                        int sp = t.lastIndexOf(' ', end);
                        if (sp > idx + 35) end = sp;
                    }
                    String seg = t.substring(idx, end).trim();
                    if (seg.length() >= 4) out.add(seg);
                    idx = end;
                }
            } else if (t.length() >= 4) {
                out.add(t);
            }
        }
        return out;
    }

    public static int countSpeakers(String text) {
        if (text == null || text.isEmpty()) return 0;
        Set<Integer> ids = new HashSet<>();
        Matcher m = SPK_PAT.matcher(text);
        while (m.find()) {
            try {
                ids.add(Integer.parseInt(m.group(1)));
            } catch (NumberFormatException ignored) {}
        }
        return ids.size();
    }

    public static List<String> extractKeywords(String text, int maxCount) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;

        String body = text.replaceAll("\\[\\d+(?::\\d{2}){1,2}\\]", " ")
                .replaceAll("(?:ผู้พูด|Speaker)\\s+\\d+:", " ");

        Map<String, Double> score = new HashMap<>();
        BreakIterator bi = BreakIterator.getWordInstance(new Locale("th", "TH"));
        bi.setText(body);
        int start = bi.first();
        for (int end = bi.next(); end != BreakIterator.DONE; start = end, end = bi.next()) {
            String w = body.substring(start, end).trim();
            if (w.length() < 3) continue;
            String low = w.toLowerCase(Locale.US);
            if (STOPWORDS.contains(low)) continue;

            boolean hasLetterOrDigit = false;
            boolean hasThai = false;
            boolean isNum = true;
            for (int i = 0; i < w.length(); i++) {
                char ch = w.charAt(i);
                if (Character.isLetterOrDigit(ch)) hasLetterOrDigit = true;
                if (ch >= '\u0E00' && ch <= '\u0E7F') hasThai = true;
                if (!Character.isDigit(ch) && ch != '.' && ch != ',' && ch != '%') isNum = false;
            }
            if (!hasLetterOrDigit || (isNum && w.length() < 2)) continue;
            if (hasThai && w.length() < 4) continue;
            char lastChar = w.charAt(w.length() - 1);
            if (hasThai && w.length() < 5 && (lastChar == '\u0E31' || lastChar == '\u0E34' || lastChar == '\u0E35'
                    || lastChar == '\u0E36' || lastChar == '\u0E37' || (lastChar >= '\u0E47' && lastChar <= '\u0E4C'))) {
                continue; // skip trailing broken tone/diacritic fragment
            }

            double weight = isNum ? 1.8 : (w.length() >= 6 ? 1.5 : 1.0);
            score.put(w, score.getOrDefault(w, 0.0) + weight);
        }

        List<Map.Entry<String, Double>> ranked = new ArrayList<>(score.entrySet());
        ranked.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));

        for (Map.Entry<String, Double> e : ranked) {
            if (e.getValue() < 1.8 && out.size() >= 3) break;
            boolean dupSub = false;
            for (String existing : out) {
                if (existing.equalsIgnoreCase(e.getKey()) || existing.contains(e.getKey())) {
                    dupSub = true;
                    break;
                }
            }
            if (!dupSub) {
                out.add(e.getKey());
                if (out.size() >= maxCount) break;
            }
        }
        return out;
    }

    private static List<String> selectTopBullets(List<String> turns, List<String> keywords, int maxBullets) {
        List<String> out = new ArrayList<>();
        if (turns.isEmpty()) return out;
        if (turns.size() <= maxBullets) {
            for (String t : turns) out.add(limitLen(t, 108));
            return out;
        }
        // Score each turn by keyword density & sample evenly across timeline
        List<int[]> scored = new ArrayList<>();
        for (int i = 0; i < turns.size(); i++) {
            String t = turns.get(i);
            int hits = 0;
            for (String kw : keywords) {
                if (t.contains(kw)) hits += 2;
            }
            if (t.length() >= 25) hits++;
            scored.add(new int[]{ i, hits });
        }
        scored.sort((a, b) -> Integer.compare(b[1], a[1]));
        List<Integer> chosenIdx = new ArrayList<>();
        for (int i = 0; i < Math.min(maxBullets, scored.size()); i++) {
            chosenIdx.add(scored.get(i)[0]);
        }
        Collections.sort(chosenIdx);
        for (int idx : chosenIdx) {
            out.add(limitLen(turns.get(idx), 108));
        }
        return out;
    }

    private static String pickTitle(List<String> turns, List<String> keywords) {
        if (!turns.isEmpty()) {
            String first = PREFIX_PAT.matcher(turns.get(0)).replaceFirst("").trim();
            if (!first.isEmpty()) return limitLen(first, 46);
        }
        if (!keywords.isEmpty()) return limitLen(String.join(" · ", keywords), 46);
        String ts = new SimpleDateFormat("dd MMM HH:mm", Locale.US).format(new Date());
        return "Voice Memo · " + ts;
    }

    public static String toMarkdown(VoiceModels.VoiceNote n) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(n.title).append("\n\n");
        if (n.speakerCount > 0 || n.durationSec > 0) {
            sb.append("- **Duration:** ").append(n.durationSec).append(" sec");
            if (n.speakerCount > 0) sb.append(" · **Speakers:** ").append(n.speakerCount);
            sb.append("\n\n");
        }
        if (!n.keywords.isEmpty()) {
            sb.append("## Keywords\n");
            sb.append(String.join(" · ", n.keywords)).append("\n\n");
        }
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
