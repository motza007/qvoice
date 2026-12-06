# Privacy Policy — QVoice: Offline Thai Meeting Transcriber & AI Minutes

**Last Updated:** December 6, 2026  
**Developer:** PM.Developer  
**Package ID:** `com.pmdeveloper.qvoice`  
**Website:** `https://motza007.github.io`  
**Contact:** `pm.androids@gmail.com`

## 1. 100% On-Device Speech-to-Text Processing
QVoice uses the OpenThai2.1-ASR-Edge neural speech engine locally on your Android device via ONNX Runtime.
- Microphone recordings, imported WAV audio files, transcripts, and meeting summaries are **never uploaded** to PM.Developer servers or cloud AI APIs.
- Internet access is used strictly when you opt to download the open-weight OpenThai2.1-ASR-Edge ONNX weights from Hugging Face (`iapp/OpenThai2.1-ASR-Edge-20261205`) directly to your phone's private storage, or for Google Play Billing verification.

## 2. Permissions & Storage Access
- **Microphone (`RECORD_AUDIO`):** Used strictly while you actively press Record inside QVoice.
- **SAF Document Picker:** Used only when you select an audio file to transcribe; QVoice never requests broad storage permissions (`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE`).

## 3. In-App Purchases
- Optional lifetime Pro upgrade (`qvoice_pro_lifetime`) is processed securely by Google Play Billing.

## 4. Open-Weight Attribution
Powered by OpenThai2.1-ASR-Edge (iApp Technology), OpenThai Community License 1.0.
