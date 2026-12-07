# TermuxBar

**A non-rooted floating rich typing bar and voice dictation overlay for Termux on Android, powered by Shizuku input injection and optional Groq/OpenAI Whisper transcription.**

![Version](https://img.shields.io/badge/Version-v3.1--TermuxBar-0f172a?style=for-the-badge)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%E2%80%9335)-3ddc84?style=for-the-badge&logo=android&logoColor=black)
![Language](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%7C%20Shizuku-7f52ff?style=for-the-badge&logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-All%20Rights%20Reserved-52525b?style=for-the-badge)

---

## Download & Install

No GitHub Releases are published yet. You can download the source archive directly or grab the latest automated release APK artifact from **GitHub Actions**:

[![Download Source (ZIP)](https://img.shields.io/badge/Download%20Source%20(ZIP)-main-0f172a?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Zohaib-13a/TermuxBar/archive/refs/heads/main.zip)
[![GitHub Actions Builds](https://img.shields.io/badge/Actions%20APK%20Builds-TermuxBar--APK-2563eb?style=for-the-badge&logo=githubactions&logoColor=white)](https://github.com/Zohaib-13a/TermuxBar/actions)
[![View Releases](https://img.shields.io/badge/GitHub%20Releases-Check%20Builds-475569?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Zohaib-13a/TermuxBar/releases)

> **Where to get the APK:** Every push to `main` automatically builds a release APK (`TermuxBar-APK`) in the **Actions** tab (`Build TermuxBar Release APK`).

---

## About & Purpose

**TermuxBar** (`com.termuxbar.app`) brings full modern mobile keyboard ergonomics—autocorrect, glide/swipe typing (e.g., SwiftKey or Gboard), multi-line editing, and one-tap voice dictation—directly on top of **Termux** without requiring root access.

Termux's raw terminal surface intentionally disables standard Android IME text composition, making long prompts, natural-language AI CLI commands, and voice typing slow and error-prone. TermuxBar solves this by floating a minimal, keyboard-docked typing bar above Termux and injecting your finalized text (and optional Enter key) straight into the active terminal session through **Shizuku**.

---

## Features & Capabilities

- **Single-Row Floating Rich Typing Bar (`FloatingBarService`):**
  - Supports full Android IME features (`TYPE_TEXT_FLAG_AUTO_CORRECT`, `TYPE_TEXT_FLAG_CAP_SENTENCES`, multi-line editing, and keyboard `Send` action) right above your soft keyboard.
  - Includes inline controls: **Voice Dictation (`🎙`)**, **Text Input Field**, **Auto-Enter Toggle (`↵`)**, **Send**, **Collapse to Bubble (`⌄`)**, and **Direct Turn Off (`✕`)**.
- **Collapsible Draggable `>_` Floating Bubble:**
  - Collapse the bar into a compact `>_` edge pill that you can drag vertically along the screen edge; its vertical position persists across sessions (`BarPrefs`).
- **Dual Voice-to-Text Modes:**
  - **Built-in Android Speech Recognition (`VoiceProxyActivity`):** Works out of the box with selectable locales (*English US*, *English UK*, *English IN/PK*, or *Device Default*).
  - **Optional Cloud Whisper (`CloudWhisperRecorder`):** Configure a **Groq (`gsk_...`)** key for `whisper-large-v3-turbo` or an **OpenAI** key for `whisper-1` to record 16 kHz PCM WAV audio directly inside the bar with zero system popup.
- **Non-Rooted Shizuku Input Injection (`ShizukuBridge` & `TermuxInjectorService`):**
  - Binds an AIDL `UserService` (`ITermuxInjector.aidl`) through Shizuku (`dev.rikka.shizuku:api:13.1.5`) to execute `/system/bin/input` reliably without root.
- **Quick Settings Tile & Persistent Notification Controls:**
  - Toggle TermuxBar from Android's Quick Settings shade (`TermuxBarTileService`) or collapse/stop it directly from the foreground service notification.
- **Customizable Workflow Preferences (`BarPrefs`):**
  - Toggle **Auto-Enter on Send**, **Keep Bar Open After Send**, **Auto-Send After Voice**, voice language, and optional Cloud Whisper API key.

---

## Tech Stack & Project Structure

| Component | Technology |
| :--- | :--- |
| **Language & UI** | Kotlin (JVM 17), Jetpack Compose (Settings UI), Native Android `WindowManager` Overlay Views |
| **Privileged Bridge** | Shizuku API & Provider `13.1.5`, Android AIDL (`ITermuxInjector.aidl`) |
| **Voice Engines** | Android `RecognizerIntent` (`VoiceProxyActivity`), `AudioRecord` 16 kHz WAV + Groq / OpenAI Whisper REST API |
| **Build & CI** | Gradle `8.10.2`, Android SDK 35 (`minSdk 26`), GitHub Actions (`build.yml`) |

```text
TermuxBar/
├── .github/workflows/build.yml                        # Automated Release APK build workflow
├── app/
│   ├── build.gradle.kts                               # Module config (com.termuxbar.app, v3.1-TermuxBar)
│   └── src/main/
│       ├── AndroidManifest.xml                        # Overlay, Mic, FGS, Quick Settings Tile & ShizukuProvider
│       ├── aidl/com/termuxbar/app/shizuku/
│       │   └── ITermuxInjector.aidl                   # AIDL IPC contract for Shizuku UserService
│       └── java/com/termuxbar/app/
│           ├── MainActivity.kt                        # Compose setup dashboard & preferences UI
│           ├── FloatingBarService.kt                  # Foreground overlay service (dock + >_ bubble)
│           ├── TermuxBarTileService.kt                # Android Quick Settings Tile toggle
│           ├── VoiceProxyActivity.kt                  # Translucent speech-recognition bridge activity
│           ├── BarPrefs.kt                            # SharedPreferences + StateFlow settings store
│           ├── shizuku/
│           │   ├── ShizukuBridge.kt                   # Shizuku lifecycle, permission & UserService binder
│           │   └── TermuxInjectorService.kt           # Privileged /system/bin/input executor
│           └── voice/
│               └── CloudWhisperRecorder.kt            # 16 kHz PCM-to-WAV recorder & Groq/OpenAI Whisper client
└── build.gradle.kts / settings.gradle.kts
```

---

## Installation Guide

### Option A: End-User Install (APK)

1. Go to the [**Actions**](https://github.com/Zohaib-13a/TermuxBar/actions) tab, open the latest **Build TermuxBar Release APK** run, and download the `TermuxBar-APK` artifact.
2. Extract and install the `.apk` on your Android 8.0+ device.
3. Install and start [**Shizuku**](https://shizuku.rikka.app/) via Wireless Debugging or ADB.
4. Open **TermuxBar** and grant the required permissions:
   - **Display over other apps** (`SYSTEM_ALERT_WINDOW`)
   - **Shizuku permission** (for non-rooted text injection into Termux)
   - **Microphone** (`RECORD_AUDIO`) — optional, required for voice dictation
   - **Notifications** (`POST_NOTIFICATIONS`) — for foreground overlay controls

### Option B: Build from Source (Developer Setup)

**Prerequisites:** JDK 17, Android SDK (Platform 35), and Gradle 8.10.2 (or Android Studio).

```bash
# 1. Clone the repository
git clone https://github.com/Zohaib-13a/TermuxBar.git
cd TermuxBar

# 2. Build the release APK
gradle assembleRelease

# 3. Install to a connected Android device
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## Usage Guide

1. **Launch the Overlay:** Open **TermuxBar** and tap the start button—or add the **TermuxBar** tile to your Android Quick Settings panel to toggle it anytime from inside Termux.
2. **Type & Inject:** Open **Termux**, tap the floating typing bar (`Type or speak...`), write using your favorite keyboard with autocorrect/glide typing, and tap **Send** (or your keyboard's Send key).
3. **Control Auto-Enter:** Tap the **`↵`** chip directly on the floating bar to toggle whether pressing Send automatically dispatches an Enter keypress.
4. **Dictate by Voice:** Tap **`🎙`** to dictate via Android Speech Recognition—or paste a **Groq (`gsk_...`)** or **OpenAI** API key in TermuxBar settings to enable instant popup-free **Whisper** recording (tap `🎙` to start, tap again to transcribe).
5. **Minimize or Close:** Tap **`⌄`** to collapse the bar into the draggable **`>_`** edge bubble, or tap **`✕`** to turn off the overlay service completely.

---

## Contributing & License

Bug reports, feature ideas, and pull requests are welcome.

**License:** All rights reserved.
