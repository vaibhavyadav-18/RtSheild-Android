# RtShield-Android — Project Status & User Flow

## Overview

**RtShield** (Real-Time Shield) is an Android app that **detects phone scams in real-time** by listening to the user's microphone during calls, converting speech to text, and running an on-device **DistilBERT NLP model** (via TensorFlow Lite) to classify the speech as safe or scam.

| Property | Value |
|---|---|
| **Package** | `com.example.scamdetector` |
| **Gradle Project Name** | `ScamDetector` |
| **Language** | Kotlin |
| **Min SDK** | 24 (Android 7.0) |
| **Target SDK** | 35 |
| **ML Framework** | TensorFlow Lite 2.17 + Select TF Ops |
| **Model** | DistilBERT (fine-tuned for binary scam classification) |
| **Git Commits** | 1 — `Initial commit with scam detection model (LFS)` |

---

## Architecture

```mermaid
graph TD
    A["MainActivity"] -->|"Start/Stop"| B["ScamDetectionService"]
    B -->|"Android SpeechRecognizer"| C["Speech-to-Text"]
    C -->|"Transcribed text"| D["WordPieceTokenizer"]
    D -->|"input_ids + attention_mask"| E["ScamPredictor (TFLite)"]
    E -->|"scam probability ≥ 0.60"| F["OverlayActivity (Scam Alert!)"]
    E -->|"result broadcast"| A
    B -->|"Foreground Notification"| G["Persistent Notification"]
    
    style A fill:#1a237e,color:#fff
    style B fill:#0d47a1,color:#fff
    style F fill:#c62828,color:#fff
    style E fill:#1b5e20,color:#fff
```

---

## Source Files

| File | Role |
|---|---|
| [MainActivity.kt](file:///d:/sanketr/project/RtSheild-Android/app/src/main/java/com/example/scamdetector/MainActivity.kt) | Main dashboard — toggle service, display stats, scan history |
| [ScamDetectionService.kt](file:///d:/sanketr/project/RtSheild-Android/app/src/main/java/com/example/scamdetector/ScamDetectionService.kt) | Foreground service — microphone listener + analysis pipeline |
| [ScamPredictor.kt](file:///d:/sanketr/project/RtSheild-Android/app/src/main/java/com/example/scamdetector/ScamPredictor.kt) | TFLite inference engine — loads model, runs softmax, returns scam probability |
| [WordPieceTokenizer.kt](file:///d:/sanketr/project/RtSheild-Android/app/src/main/java/com/example/scamdetector/WordPieceTokenizer.kt) | Custom WordPiece tokenizer — converts text to BERT token IDs |
| [OverlayActivity.kt](file:///d:/sanketr/project/RtSheild-Android/app/src/main/java/com/example/scamdetector/OverlayActivity.kt) | Red floating alert banner — shown when scam is detected |
| [train_local.py](file:///d:/sanketr/project/RtSheild-Android/train_local.py) | Python training script — fine-tunes DistilBERT, exports to TFLite |

---

## ML Pipeline

```mermaid
flowchart LR
    A["SMS Spam Dataset\n(UCI Archive)"] --> B["+ Synthetic Scam\nPhrases (22)"]
    B --> C["+ Safe Phrases (8)"]
    C --> D["DistilBERT\nFine-tuning\n(3 epochs)"]
    D --> E["TFLite Conversion\n(Select TF Ops)"]
    E --> F["scam_model.tflite\n(~67 MB in assets)"]
```

- **Training data**: UCI SMS Spam Collection (~5.5K messages) + 22 synthetic scam phrases + 8 safe phrases
- **Model**: `distilbert-base-uncased` with binary classification head
- **Tokenization**: WordPiece with max length 128
- **Threshold**: `scamProb >= 0.60` triggers a threat alert
- **Class weights**: Heavily weighted toward scam class (`1.5× ratio`) to reduce false negatives

---

## User Flow

```mermaid
flowchart TD
    Start(["User opens app"]) --> Dashboard["Dashboard Screen\n• Shield icon (grey)\n• Stats: Scans / Threats / Uptime\n• History list (empty)"]
    
    Dashboard -->|"Taps 'ACTIVATE SHIELD'"| PermCheck{"All permissions\ngranted?"}
    
    PermCheck -->|"No"| ReqPerm["Request permissions:\n• RECORD_AUDIO\n• POST_NOTIFICATIONS\n• SYSTEM_ALERT_WINDOW"]
    ReqPerm --> PermCheck
    
    PermCheck -->|"Yes"| StartSvc["Start ScamDetectionService\n(Foreground Service)"]
    
    StartSvc --> ActiveUI["Dashboard updates:\n• Shield turns GREEN\n• Pulse animation starts\n• Title: 'Shield Active'\n• Uptime timer begins"]
    
    ActiveUI --> Listen["Service listens via\nSpeechRecognizer"]
    
    Listen -->|"Speech recognized"| Analyze["Tokenize text → Run TFLite model"]
    
    Analyze -->|"probability < 0.60"| Safe["✅ Logged as SAFE\n• Scan count +1\n• Entry in history"]
    Analyze -->|"probability ≥ 0.60"| Threat["🚨 SCAM DETECTED\n• Threat count +1\n• Vibrate alert\n• Red overlay banner"]
    
    Safe --> Listen
    Threat --> Overlay["OverlayActivity\n• Slides down from top\n• Shows confidence %\n• Shows detected text\n• 'DISMISS' button"]
    Overlay -->|"User dismisses"| Listen
    
    ActiveUI -->|"Taps 'DEACTIVATE SHIELD'"| StopSvc["Stop service\n• Shield turns grey\n• Animations stop"]
    StopSvc --> Dashboard

    style Start fill:#263238,color:#fff
    style Threat fill:#c62828,color:#fff
    style Safe fill:#1b5e20,color:#fff
    style Overlay fill:#c62828,color:#fff
    style ActiveUI fill:#0d47a1,color:#fff
```

### Step-by-step

1. **Launch** → `MainActivity` shows the dashboard with a shield icon, stats (scans/threats/uptime), and scan history
2. **Activate** → User taps "ACTIVATE SHIELD" button
3. **Permissions** → App requests microphone, notification, and overlay permissions if not already granted
4. **Foreground Service** → `ScamDetectionService` starts as a foreground service with a persistent notification
5. **Listening Loop** → Android's `SpeechRecognizer` continuously listens to the microphone (auto-restarts on errors/silence)
6. **Analysis** → Each recognized phrase is tokenized (WordPiece) and fed through the TFLite DistilBERT model
7. **Safe Result** → If probability < 60%, the scan is logged in history as safe
8. **Scam Detected** → If probability ≥ 60%:
   - Phone vibrates with a distinct pattern
   - `OverlayActivity` slides down as a red alert banner showing confidence % and detected text
   - Threat counter increments
9. **Dismiss** → User taps "DISMISS" on the overlay banner to close it
10. **Deactivate** → User taps "DEACTIVATE SHIELD" to stop monitoring; service is destroyed, animations stop

---

## Current Project Status

### ✅ What's Done
- Full Android app structure with Kotlin
- DistilBERT model training pipeline ([train_local.py](file:///d:/sanketr/project/RtSheild-Android/train_local.py))
- On-device TFLite inference engine with softmax output
- Custom WordPiece tokenizer for Android
- Real-time speech recognition via foreground service
- Scam alert overlay with slide-in animation + vibration
- Dashboard with live stats (scan count, threat count, uptime timer)
- Scan history with persistent storage (SharedPreferences / JSON)
- Dark theme UI with gradient background, glassmorphic cards, pulse animations
- Crash logging (both global crash handler and model-load error broadcast)

### ⚠️ Gaps & Issues

| Issue | Severity | Details |
|---|---|---|
| **No unit/integration tests** | Medium | Zero test coverage across all components |
| **No ProGuard/R8 rules** | Low | `minifyEnabled false` — no obfuscation for release builds |
| **Large APK size** | High | `scam_model.tflite` is **~67 MB** in assets — APK will be very large |
| **Multiple model copies** | Cleanup | 3 copies of the model exist: `root/`, `original/`, `madefromscratch/`, and `app/src/main/assets/` |
| **SpeechRecognizer limitation** | High | Android's `SpeechRecognizer` may require internet (Google's implementation), can't listen during calls on most devices, and has speech timeout limits |
| **Deprecated API usage** | Low | `getRunningServices()` is deprecated for service detection |
| **No onboarding** | Medium | User is dropped straight into dashboard with no explanation |
| **Single commit** | Info | Only 1 Git commit — no development history |
| **Hardcoded threshold** | Low | Scam threshold `0.60` is hardcoded — not user-configurable |
| **LocalBroadcastManager deprecated** | Low | `localbroadcastmanager` is deprecated — should migrate to a Flow or LiveData pattern |
