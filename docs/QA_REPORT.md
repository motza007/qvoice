# QA Report — QVoice (1.0.0 / versionCode 1)
- **Device:** Samsung Galaxy S10 Lite `SM-G770F` (`adb-RF8N30L7JBE-qFTOoF._adb-tls-connect._tcp`, Android 13)
- **Engine:** Zero-API Native Vision QA + Live Device Verification (`screencap`, `logcat`, `apksigner`, `jarsigner`, `zipalign`) + Host JVM Unit Tests
- **Final Verdict:** **`PASS — READY FOR LANE B`**
- **KAIZEN-017 Product-Value Verdict:** **`PASS`** (post-fix verification)

## 1. Fixes Applied & Verified After Audit
- **[P1-BILLING FIXED]** `ProEntitlementManager.java`: `PurchasesUpdatedListener` now captures `boolean owned = handlePurchases(purchases, true);`, calls `setProCached(true)`, and notifies UI immediately (`"QVoice Pro unlocked!"`).
- **[P1-TIMER FIXED]** `MainActivity.java`: Added `heroStopLabelTv` synced alongside dock `fabLabelTv` in `onLevel`. Verified on `SM-G770F` (`docs/qa_qvoice_live_recording.png`): Hero button (`หยุด 00:03`), Sub-label (`กำลังอัดเสียง... 00:03`), and Dock FAB (`หยุด 00:03`) tick in exact lockstep.
- **[P1-SUMMARIZER FIXED]** `MeetingAnalyzer.java`: Chunked >140-char single turns cleanly, removed `"สรุป"` from `isAction` verbs so summary clauses stay in Key Summary, eliminated verbatim `[00:00]` duplication across Title/Summary/Action Items, and passed `VoicePrefs` in `rebuildEditedNote()`.
- **[P1-CARD-UX FIXED]** `MainActivity.java`, `AppLang.java`, `VoiceDocxExporter.java`: Formatted card durations cleanly (`"1 ชม. 00 นาที"`, `"5 นาที"` via `AppLang.formatDuration`), localized `.docx` durations (`ชม./นาที`), and capped card preview strings to 180 chars (verified live in `docs/qa_qvoice_final_home.png`).
- **[P1-STORE-ASSETS FIXED | KAIZEN-010]** Regenerated all 10 Play Store assets with `gen_qvoice_store_assets.py` using Figma Ice-Aqua → Periwinkle Glassmorphism aurora backdrops, real live device frames, zero clipping, and updated `.docx` + speaker copy:
  - `playstore_assets/en/{01-studio.png, 02-minutes.png, 03-import.png, 04-export.png}` (`1080x1920`)
  - `playstore_assets/th/{01-studio.png, 02-minutes.png, 03-import.png, 04-export.png}` (`1080x1920`)
  - `playstore_assets/feature_graphic_1024x500_en.png` & `feature_graphic_1024x500_th.png` (`1024x500`)
- **[P1-RELEASE & P2 POLISH FIXED]** Raised click targets to `>= 48dp` (`menuBtn`, `gearBtn`, `playBtn`, Hero CTAs, modal buttons); added distinct `res/drawable/ic_doc.xml` (`.docx`), `ic_book` (`.md`), `ic_cards` (Copy Text); tinted `SeekBar` `#614AD3`; moved `asrEngine.close()` off main thread in `onDestroy()`; added API 33+ `POST_NOTIFICATIONS` runtime request; separated Import/Transcribe/Export errors; upgraded `VoiceCardExporter` to `StaticLayout` text wrapping; aligned `162 MB` size strings.

## 2. Final Build, Policy & Verification Evidence
- **Host JVM Suite (`HostSingularityEngineTest`):** `9/9 PASS` (`MelFrontend` `71.49 ms` / 60s, 1h WAV pause scan `232.64 ms`, `LiveSegmenter`, `MeetingAnalyzer` `speakers=3 actions=2 summary=2`, stopwords, toggles, OOXML `.docx` XML validation).
- **16 KB Release Artifacts (`release_out/`):**
  - `release_out/qvoice-release.aab` (`30,552,734 B`) — `jarsigner -verify`: `jar verified.`
  - `release_out/qvoice-release.apk` (`39,199,873 B`) — `zipalign -c -P 16 4`: exit `0`; `apksigner` SHA-256 `fc09962f9bea2ad163374b4674f191652cae5cfab1e7663de25791586699bd4e` `Verifies`.
- **Policy & Icons:** `targetSdk 36`, zero `READ_MEDIA_*` / `READ_EXTERNAL_STORAGE` (SAF + MediaStore), `FOREGROUND_SERVICE_MICROPHONE`, Play Billing `8.0.0`, tactile 3D glass mic icon (`KAIZEN-020`), clean `logcat` (`AndroidRuntime:E` empty, cold launch `871 ms` on `SM-G770F`).
