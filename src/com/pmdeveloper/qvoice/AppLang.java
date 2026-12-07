package com.pmdeveloper.qvoice;

import android.content.Context;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 1-tap EN/TH localization dictionary for QVoice Offline Thai/EN Meeting Transcriber.
 */
public final class AppLang {
    private static final String PREFS = "qvoice_lang_prefs";
    private static final String KEY_LANG = "app_lang";
    public static final String EN = "en";
    public static final String TH = "th";

    private static volatile String cachedLang = null;
    private static final Map<String, String> EN_TO_TH;

    static {
        Map<String, String> m = new HashMap<>();
        m.put("Free %d/5 today", "ฟรีวันนี้ %d/5");
        m.put("Pro Active", "Pro พร้อมใช้งาน");
        m.put("Studio", "ห้องอัดเสียง");
        m.put("Record", "อัดเสียง");
        m.put("Stop %02d:%02d", "หยุด %02d:%02d");
        m.put("Library", "คลังเทป");

        m.put("AI ENGINE STATUS", "สถานะโมเดล AI ถอดเสียง");
        m.put("OpenThai2.1-ASR-Edge Ready (Offline 100%)", "OpenThai2.1 + Silero VAD พร้อมใช้งาน 100%");
        m.put("Download AI Model (134 MB · Wi-Fi)", "โหลดโมเดล AI (162 MB · ฟรี)");
        m.put("Downloading OpenThai2.1... %d%%", "กำลังดาวน์โหลดโมเดล AI... %d%%");
        m.put("Upgrade Speakers (+28 MB)", "อัปเกรดแยกผู้พูด (+28 MB)");
        m.put("Tap Record or Import Audio to transcribe confidential meetings locally.", "กดอัดเสียง หรือนำเข้า MP3/M4A/WAV — ถอดเสียงไทยในเครื่อง 100%");
        m.put("Import Audio", "นำเข้าไฟล์เสียง");
        m.put("Recording... %02d:%02d", "กำลังอัดเสียง... %02d:%02d");
        m.put("LIVE CAPTION · ON-DEVICE", "ถอดเสียงสด · ออฟไลน์ 100%");
        m.put("Listening... speak near mic for live captions", "กำลังฟัง... พูดใกล้ไมค์ ข้อความจะขึ้นสดทันที");
        m.put("Transcribing locally on CPU...", "กำลังถอดเสียงด้วย AI บน CPU เครื่อง...");
        m.put("Preparing audio...", "กำลังแปลงไฟล์เสียงเป็น 16 kHz...");
        m.put("Transcribing %d%% (%d/%d)...", "กำลังถอดเสียง %d%% (%d/%d ท่อน)...");

        m.put("No recordings yet — tap + Record or Import Audio", "ยังไม่มีบันทึกเสียง — แตะ + อัดเสียง หรือ นำเข้าไฟล์เสียง");
        m.put("Search transcripts or action items...", "ค้นหาคำถอดเสียงหรือรายการต้องทำ...");
        m.put("%s · %d action items", "%s · งานต้องทำ %d ข้อ");
        m.put("%d speakers · %s · %d actions", "ผู้พูด %d คน · %s · งาน %d ข้อ");

        m.put("Meeting Transcript", "บทถอดเสียงการประชุม");
        m.put("KEYWORDS", "คำสำคัญ (KEYWORDS)");
        m.put("KEY SUMMARY", "สรุปประเด็นสำคัญ");
        m.put("ACTION ITEMS", "สิ่งที่ต้องดำเนินการต่อ");
        m.put("FULL TRANSCRIPT", "ข้อความถอดเสียงทั้งหมด");
        m.put("Rename Speakers", "ตั้งชื่อผู้พูด");
        m.put("Speaker %d", "ผู้พูด %d");
        m.put("Custom name...", "ใส่ชื่อจริง...");
        m.put("Save Names", "บันทึกชื่อผู้พูด");
        m.put("Speakers updated!", "อัปเดตชื่อผู้พูดเรียบร้อยแล้ว!");
        m.put("Edit Text", "แก้ไขข้อความ");
        m.put("Edit Title & Transcript", "แก้ไขหัวข้อและข้อความ");
        m.put("Title", "หัวข้อบันทึกเสียง");
        m.put("Save Changes", "บันทึกการแก้ไข");
        m.put("Saved!", "บันทึกเรียบร้อยแล้ว!");
        m.put("Play Audio", "เล่นเสียง");
        m.put("Transcription Settings", "ตั้งค่าการถอดเสียง");
        m.put("Summary & Keywords", "สรุปประเด็น & คำสำคัญ");
        m.put("Remove Filler Words", "ตัดคำติดปาก (เออ, อ่า, นะฮะ)");
        m.put("Separate Speakers", "แยกผู้พูด (ผู้พูด 1, 2)");
        m.put("Turn off to keep every spoken word as plain text", "ปิดเพื่อแสดงทุกคำพูดเป็นข้อความล้วนต่อเนื่อง");
        m.put("Export .docx", "ส่งออก .docx");
        m.put("Done", "เสร็จสิ้น");
        m.put("Copy Text", "คัดลอกข้อความ");
        m.put("Share Minutes (LINE)", "แชร์ภาพสรุป (LINE)");
        m.put("Export .md", "ส่งออก .md");
        m.put("Copied!", "คัดลอกเรียบร้อยแล้ว");
        m.put("Delete", "ลบ");
        m.put("Close", "ปิด");

        m.put("More & Settings", "เมนูเพิ่มเติม & ตั้งค่า");
        m.put("Switch to Pearl Glass Light", "สลับเป็นธีม Pearl Glass (สว่าง)");
        m.put("Switch to Midnight Violet Studio", "สลับเป็นธีม Midnight Studio (มืด)");
        m.put("Language: English -> ไทย", "Language: English -> ไทย");
        m.put("ภาษา: ไทย -> English", "ภาษา: ไทย -> English");
        m.put("Unlock QVoice Pro (%s Lifetime)", "ปลดล็อก QVoice Pro (%s ตลอดชีพ)");
        m.put("QVoice Pro Active (Unlimited)", "QVoice Pro ใช้งานอยู่ (ไม่จำกัด)");
        m.put("Restore Purchase", "กู้คืนสิทธิ์การซื้อ (Restore Purchase)");
        m.put("Install / Refresh AI Model (162 MB)", "ติดตั้ง / อัปเดตโมเดล OpenThai2.1 (162 MB)");
        m.put("Audio & transcripts never leave your phone. Download runs directly from iApp OpenThai HuggingFace.", "เสียงและรายงานประชุมทั้งหมดประมวลผลในเครื่อง 100% ไม่เคยส่งขึ้นคลาวด์");

        m.put("Unlock QVoice Pro (%s · One-Time)", "ปลดล็อก QVoice Pro (%s · จ่ายครั้งเดียว)");
        m.put("Private boardroom AI on CPU — unlimited meeting transcriptions, LINE summary cards & Markdown reports with zero monthly fees.", "ผู้ช่วยถอดเทปประชุมส่วนตัว — ถอดเสียงยาวไม่จำกัด ส่งออกการ์ดสรุปเข้า LINE และ Markdown ไม่ง้อรายเดือน");
        m.put("Unlimited offline OpenThai2.1 CPU speech-to-text", "ถอดเสียงภาษาไทยออฟไลน์ด้วย OpenThai2.1 ไม่จำกัด");
        m.put("Long-meeting pause chunking (<0.5 GB RAM)", "รองรับไฟล์ประชุมยาว 1–2 ชั่วโมง อัตโนมัติบน RAM ต่ำ");
        m.put("100% private audio — zero cloud uploads, zero subscriptions", "เสียงลับองค์กรไม่หลุดออกนอกเครื่อง ไร้ค่ารายเดือน");
        m.put("Buy Lifetime Pro (%s)", "ซื้อสิทธิ์ Pro ตลอดชีพ (%s)");

        m.put("Download required to run offline transcription (OpenThai2.1-ASR-Edge, 162 MB). Download now?", "ต้องดาวน์โหลดโมเดล OpenThai2.1 (162 MB) ลงเครื่องครั้งแรกก่อนเริ่มถอดเสียง ดาวน์โหลดเลยไหมครับ?");
        m.put("Download Now", "ดาวน์โหลดเลย");
        m.put("Cancel", "ยกเลิก");
        m.put("AI model downloaded and ready!", "โหลดโมเดล OpenThai2.1 สำเร็จ พร้อมถอดเสียงออฟไลน์แล้ว!");
        m.put("Download failed: %s", "ดาวน์โหลดไม่สำเร็จ: %s");
        m.put("Microphone permission is required to record", "ต้องอนุญาตใช้ไมโครโฟนเพื่ออัดเสียง");
        m.put("Daily free limit (5/5) reached — Unlock Pro for unlimited transcriptions", "ใช้สิทธิ์ฟรีครบ 5 ครั้งวันนี้แล้ว — ปลดล็อก Pro เพื่อถอดเสียงไม่จำกัด");
        m.put("Checking Play Store...", "กำลังตรวจสอบ Play Store...");
        m.put("Play Store unavailable offline — check connection to buy or restore", "ไม่สามารถเชื่อมต่อ Play Store ได้ — กรุณาเช็กอินเทอร์เน็ตเพื่อซื้อหรือกู้คืนสิทธิ์");
        m.put("QVoice Pro unlocked!", "ปลดล็อก QVoice Pro เรียบร้อยแล้ว!");
        m.put("Watch Ad for +2 Free Credits", "ดูโฆษณาสั้น รับเพิ่ม +2 ครั้งฟรี");
        m.put("Earned +2 free credits!", "รับสิทธิ์เพิ่มฟรี +2 ครั้งแล้ว!");
        m.put("Ad loading... please try again in a moment", "กำลังโหลดโฆษณา กรุณาลองอีกครั้งสักครู่");
        m.put("Pro license restored!", "กู้คืนสิทธิ์ Pro เรียบร้อยแล้ว!");
        m.put("No previous purchase found for this Google account", "ไม่พบประวัติการสั่งซื้อในบัญชี Google นี้");
        m.put("Import failed: %s", "นำเข้าไฟล์เสียงไม่สำเร็จ: %s");
        m.put("Transcription failed: %s", "ถอดเสียงไม่สำเร็จ: %s");
        m.put("Export failed: %s", "ส่งออกไม่สำเร็จ: %s");
        m.put("Recording saved (tap Download Model to transcribe offline)", "บันทึกไฟล์เสียงแล้ว (กดดาวน์โหลดโมเดล AI เพื่อถอดข้อความออฟไลน์ได้ทันที)");
        EN_TO_TH = Collections.unmodifiableMap(m);
    }

    private AppLang() {}

    public static String get(Context ctx) {
        if (cachedLang != null) return cachedLang;
        if (ctx != null) {
            String saved = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANG, null);
            if (EN.equals(saved) || TH.equals(saved)) {
                cachedLang = saved;
                return cachedLang;
            }
        }
        String sys = Locale.getDefault().getLanguage();
        cachedLang = "th".equalsIgnoreCase(sys) ? TH : EN;
        return cachedLang;
    }

    public static boolean isThai(Context ctx) { return TH.equals(get(ctx)); }

    public static void toggle(Context ctx) {
        String next = isThai(ctx) ? EN : TH;
        cachedLang = next;
        if (ctx != null) {
            ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LANG, next).apply();
        }
    }

    public static String t(Context ctx, String en) {
        if (en == null) return "";
        if (!isThai(ctx)) return en;
        String mapped = EN_TO_TH.get(en);
        return mapped != null ? mapped : en;
    }

    public static String tf(Context ctx, String enFmt, Object... args) {
        return String.format(isThai(ctx) ? Locale.forLanguageTag("th-TH") : Locale.US, t(ctx, enFmt), args);
    }

    public static String formatDuration(Context ctx, int sec) {
        boolean th = isThai(ctx);
        int s = Math.max(0, sec);
        if (s < 60) return s + (th ? " วินาที" : "s");
        int m = s / 60;
        int remS = s % 60;
        if (m < 60) {
            return th
                    ? (remS == 0 ? m + " นาที" : m + " นาที " + remS + " วิ.")
                    : String.format(Locale.US, "%dm %02ds", m, remS);
        }
        int h = m / 60;
        int remM = m % 60;
        return th
                ? String.format(Locale.US, "%d ชม. %02d นาที", h, remM)
                : String.format(Locale.US, "%dh %02dm", h, remM);
    }
}
