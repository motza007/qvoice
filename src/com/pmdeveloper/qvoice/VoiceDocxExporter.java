package com.pmdeveloper.qvoice;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java OOXML Word (.docx) Meeting Minutes Exporter (zero external libraries).
 * Builds clean Thai/EN formatted Word documents with Sarabun typography, Violet headings,
 * Keyword tags, Key Summary bullets, Action Items checklist, and Timestamped Speaker turns.
 */
public final class VoiceDocxExporter {
    private static final Pattern LINE_PREFIX = Pattern.compile("^(\\[\\d+(?::\\d{2}){1,2}\\]\\s*(?:(?:ผู้พูด|Speaker|[^\\n:]{1,28})\\s*\\d*:\\s*)?)(.*)$");

    private VoiceDocxExporter() {}

    /** Writes a valid OOXML .docx directly to any File (shared across Android app and JVM tests). */
    public static void writeDocxToFile(File outFile, VoiceModels.VoiceNote note, boolean isThai) throws Exception {
        String docXml = buildDocumentXml(note, isThai);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outFile))) {
            putEntry(zos, "[Content_Types].xml", CONTENT_TYPES_XML);
            putEntry(zos, "_rels/.rels", RELS_XML);
            putEntry(zos, "word/_rels/document.xml.rels", DOC_RELS_XML);
            putEntry(zos, "word/styles.xml", STYLES_XML);
            putEntry(zos, "word/document.xml", docXml);
            zos.finish();
        }
    }

    private static void putEntry(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        zos.write(bytes, 0, bytes.length);
        zos.closeEntry();
    }

    static String buildDocumentXml(VoiceModels.VoiceNote n, boolean isThai) {
        StringBuilder body = new StringBuilder();

        // 1. Document Title (18pt Bold Violet #4C1D95)
        body.append(paraStyled(n.title != null && !n.title.isEmpty() ? n.title : "QVoice Transcript",
                36, true, "4C1D95", 80, 120));

        // 2. Metadata Bar
        StringBuilder meta = new StringBuilder();
        meta.append(isThai ? "ความยาว: " : "Duration: ").append(fmtDur(n.durationSec, isThai));
        if (n.speakerCount > 0) {
            meta.append(isThai ? "  |  ผู้พูด: " : "  |  Speakers: ").append(n.speakerCount).append(isThai ? " คน" : "");
        }
        meta.append("  |  QVoice AI");
        body.append(paraStyled(meta.toString(), 20, false, "64748B", 0, 220));

        // 3. Keywords (if enabled / present)
        if (!n.keywords.isEmpty()) {
            body.append(paraStyled(isThai ? "คำสำคัญ (Keywords)" : "Keywords", 24, true, "0891B2", 140, 80));
            body.append(paraStyled(String.join("   •   ", n.keywords), 22, false, "1E293B", 0, 180));
        }

        // 4. Key Summary
        if (!n.summaryBullets.isEmpty()) {
            body.append(paraStyled(isThai ? "สรุปประเด็นสำคัญ" : "Key Summary", 24, true, "0F766E", 140, 80));
            for (String b : n.summaryBullets) {
                body.append(paraStyled("•  " + b, 22, false, "1E293B", 0, 80));
            }
            body.append(paraStyled("", 12, false, "1E293B", 0, 80));
        }

        // 5. Action Items
        if (!n.actionItems.isEmpty()) {
            body.append(paraStyled(isThai ? "สิ่งที่ต้องดำเนินการต่อ" : "Action Items", 24, true, "6D28D9", 140, 80));
            for (String a : n.actionItems) {
                body.append(paraStyled("☐  " + a, 22, false, "1E293B", 0, 80));
            }
            body.append(paraStyled("", 12, false, "1E293B", 0, 80));
        }

        // 6. Full Transcript (preserving paragraph turns and bolding timestamps/speakers)
        body.append(paraStyled(isThai ? "ข้อความถอดเสียงทั้งหมด" : "Full Transcript", 24, true, "4C1D95", 160, 100));
        String txt = n.transcript != null ? n.transcript.trim() : "";
        if (txt.isEmpty()) {
            body.append(paraStyled("-", 22, false, "334155", 0, 120));
        } else {
            String[] lines = txt.split("\n+");
            for (String ln : lines) {
                String clean = ln.trim();
                if (clean.isEmpty()) continue;
                Matcher m = LINE_PREFIX.matcher(clean);
                if (m.matches() && m.group(1) != null && !m.group(1).trim().isEmpty()) {
                    body.append(paraPrefixAndBody(m.group(1), m.group(2)));
                } else {
                    body.append(paraStyled(clean, 22, false, "1E293B", 0, 120));
                }
            }
        }

        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">\n"
                + "  <w:body>\n"
                + body
                + "    <w:sectPr>\n"
                + "      <w:pgSz w:w=\"11906\" w:h=\"16838\"/>\n"
                + "      <w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\"/>\n"
                + "    </w:sectPr>\n"
                + "  </w:body>\n"
                + "</w:document>\n";
    }

    private static String fmtDur(int sec, boolean isThai) {
        if (sec < 60) return sec + (isThai ? " วินาที" : "s");
        int m = sec / 60;
        int s = sec % 60;
        if (m >= 60) {
            return isThai
                    ? String.format(java.util.Locale.US, "%d ชม. %02d นาที", m / 60, m % 60)
                    : String.format(java.util.Locale.US, "%dh %02dm", m / 60, m % 60);
        }
        return isThai
                ? (s == 0 ? m + " นาที" : String.format(java.util.Locale.US, "%d นาที %02d วินาที", m, s))
                : String.format(java.util.Locale.US, "%dm %02ds", m, s);
    }

    private static String paraStyled(String text, int halfPtSize, boolean bold, String hexColor, int before, int after) {
        return "    <w:p>\n"
                + "      <w:pPr><w:spacing w:before=\"" + before + "\" w:after=\"" + after + "\" w:line=\"312\" w:lineRule=\"auto\"/></w:pPr>\n"
                + runXml(text, halfPtSize, bold, hexColor)
                + "    </w:p>\n";
    }

    private static String paraPrefixAndBody(String prefix, String rest) {
        return "    <w:p>\n"
                + "      <w:pPr><w:spacing w:before=\"40\" w:after=\"130\" w:line=\"312\" w:lineRule=\"auto\"/></w:pPr>\n"
                + runXml(prefix, 22, true, "5B21B6")
                + runXml(rest, 22, false, "1E293B")
                + "    </w:p>\n";
    }

    private static String runXml(String text, int halfPtSize, boolean bold, String hexColor) {
        return "      <w:r>\n"
                + "        <w:rPr>"
                + "<w:rFonts w:ascii=\"Sarabun\" w:hAnsi=\"Sarabun\" w:cs=\"Sarabun\"/>"
                + (bold ? "<w:b/><w:bCs/>" : "")
                + "<w:color w:val=\"" + hexColor + "\"/>"
                + "<w:sz w:val=\"" + halfPtSize + "\"/><w:szCs w:val=\"" + halfPtSize + "\"/>"
                + "</w:rPr>\n"
                + "        <w:t xml:space=\"preserve\">" + escXml(text) + "</w:t>\n"
                + "      </w:r>\n";
    }

    private static String escXml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') sb.append("&amp;");
            else if (c == '<') sb.append("&lt;");
            else if (c == '>') sb.append("&gt;");
            else if (c == '"') sb.append("&quot;");
            else if (c == '\'') sb.append("&apos;");
            else if (c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0xD7FF) || (c >= 0xE000 && c <= 0xFFFD)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static final String CONTENT_TYPES_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n"
            + "  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n"
            + "  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n"
            + "  <Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>\n"
            + "  <Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>\n"
            + "</Types>\n";

    private static final String RELS_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n"
            + "  <Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>\n"
            + "</Relationships>\n";

    private static final String DOC_RELS_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"/>\n";

    private static final String STYLES_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">\n"
            + "  <w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\">\n"
            + "    <w:name w:val=\"Normal\"/>\n"
            + "    <w:rPr><w:rFonts w:ascii=\"Sarabun\" w:hAnsi=\"Sarabun\" w:cs=\"Sarabun\"/><w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/></w:rPr>\n"
            + "  </w:style>\n"
            + "</w:styles>\n";
}
