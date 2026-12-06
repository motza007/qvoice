package com.pmdeveloper.qvoice;

import java.util.ArrayList;
import java.util.List;

/**
 * Data model for QVoice recorded/transcribed meetings, extracted keywords, speakers, and action items.
 */
public final class VoiceModels {
    private VoiceModels() {}

    public static class VoiceNote {
        public String id;
        public String title;
        public String audioPath;
        public int durationSec;
        public String transcript;
        public List<String> summaryBullets = new ArrayList<>();
        public List<String> actionItems = new ArrayList<>();
        public List<String> keywords = new ArrayList<>();
        public int speakerCount;
        public long createdAt;

        public VoiceNote() {}

        public VoiceNote(String id, String title, String audioPath, int durationSec,
                         String transcript, List<String> summaryBullets, List<String> actionItems, long createdAt) {
            this(id, title, audioPath, durationSec, transcript, summaryBullets, actionItems, null, 0, createdAt);
        }

        public VoiceNote(String id, String title, String audioPath, int durationSec,
                         String transcript, List<String> summaryBullets, List<String> actionItems,
                         List<String> keywords, int speakerCount, long createdAt) {
            this.id = id;
            this.title = title;
            this.audioPath = audioPath != null ? audioPath : "";
            this.durationSec = Math.max(0, durationSec);
            this.transcript = transcript != null ? transcript : "";
            if (summaryBullets != null) this.summaryBullets.addAll(summaryBullets);
            if (actionItems != null) this.actionItems.addAll(actionItems);
            if (keywords != null) this.keywords.addAll(keywords);
            this.speakerCount = Math.max(0, speakerCount);
            this.createdAt = createdAt;
        }
    }
}
