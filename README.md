# 🤖 JARVIS Voice Assistant - Complete Tutorial Playlist (Parts 1 to 7)

[![License: Custom](https://img.shields.io/badge/License-Tech_GPTx_Attribution-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-green.svg)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.20-purple.svg)](https://kotlinlang.org)
[![Gradle](https://img.shields.io/badge/Gradle-8.9-brightgreen.svg)](https://gradle.org)
[![Releases](https://img.shields.io/badge/APK_Releases-Part_1_to_7-orange.svg)](https://github.com/levinhocall/Jarvis-os/releases)

Welcome to the official source code repository for the **JARVIS Android AI Assistant Series** by **NAZIB**!
Every part in this playlist is organized into its own self-contained, ready-to-run Android Studio project.

### Build and download the current Part 7 APK

Open [Android APK (manual) → Run workflow](https://github.com/levinhocall/Jarvis-os/actions/workflows/apk.yml) on `main`. Successful runs publish the tested APK under [GitHub Releases](https://github.com/levinhocall/Jarvis-os/releases), with source/run links and a SHA-256 checksum. You can run this yourself without a ChatGPT subscription. See the [step-by-step CI download guide](docs/CI-APK-DOWNLOAD.md).

---

## 📜 LICENSE & MANDATORY VIDEO ATTRIBUTION (MUST READ)

> [!IMPORTANT]
> **100% Mandatory Shoutout Policy:**
> If you use this source code, fork this repository, or build any video, tutorial, Reel, Short, livestream, or course based on this project, **you MUST give 100% visible and verbal credit/shoutout to NAZIB**.
>
> 1. **In Video Spoken Audio:** Explicit verbal mention: *"Credit to NAZIB for the JARVIS AI Android source code / tutorial."*
> 2. **In Description (Top 3 lines):** *"Original Project by NAZIB: https://github.com/levinhocall/Jarvis-os"*
> 3. **On-Screen Display:** Visible watermark or on-screen text crediting **NAZIB**.
> 
> Read the full legal terms in the [LICENSE](LICENSE) file. Removing attribution or failing to provide a shoutout is a direct license violation.

---

## 📲 Direct APK Downloads (Parts 1 to 7)

Don't want to compile from source right now? Pre-built APKs for Parts 1 to 7 are available in the **[GitHub Releases](https://github.com/levinhocall/Jarvis-os/releases)** section:

| Part | Name | Features Highlight | APK Download |
|---|---|---|---|
| **Part 1** | JARVIS-Part-1 | Gemini Live Bidi WebSocket, PCM Streaming, 3D Canvas Orb | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |
| **Part 2** | JARVIS-Part-2 | Vosk Offline Hotword Manager, Foreground Services | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |
| **Part 3** | JARVIS-Part-3 | Offline Wake Word, Accessibility Engine, Memory Room DB | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |
| **Part 4** | JARVIS-Part-4 | Ultra Low-Latency Audio Pipeline, Natural Barge-In | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |
| **Part 5** | JARVIS-Part-5 | WhatsApp & YouTube System Automations, UI Polish | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |
| **Part 6** | JARVIS-Part-6 | Real-time Live Screen-Sharing Vision & Reasoning | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |
| **Part 7** | JARVIS-Part-7 | Agentic Workflows, 17 Floating Overlays, Sound FX | [Download APK](https://github.com/levinhocall/Jarvis-os/releases) |

---

## 📁 Repository Structure

```
Playlist/
├── Part 1/    # Foundation: Gemini Live Bidi WebSocket, PCM Audio Streaming & Canvas Orb
├── Part 2/    # Offline Vosk Hotword Manager & Standby Background Service
├── Part 3/    # Accessibility Engine, Automation Commands & Room Memory DB
├── Part 4/    # Low-Latency Audio, Natural Turn-Taking & System Integration
├── Part 5/    # Advanced Accessibility Controls, YouTube/WhatsApp Automations & UI Polish
├── Part 6/    # Screen-Sharing Vision, Real-Time Multimodal Reasoning & Bugfixes
└── Part 7/    # Agentic Workflows, Floating Overlays, Sound FX & Production Ready Engine
```

---

## 🚀 How to Run Any Part

1. **Open in Android Studio**:
   - Open Android Studio (Ladybug / Koala or newer recommended).
   - Click **Open** and select the folder of the part you want to test (e.g. `Playlist/Part 1` or `Playlist/Part 7`).
2. **Configure Local SDK**:
   - Android Studio will automatically create `local.properties` pointing to your local Android SDK.
   - If building from command-line, copy `local.properties.example` to `local.properties` and verify your SDK path.
3. **Set Gemini API Key**:
   - Launch the app on your Android device or emulator.
   - Open **Settings** within the app and paste your Google Gemini API key.
4. **Build & Run**:
   - Run `./gradlew assembleDebug` or click **Run (Shift + F10)** in Android Studio.

---

## Project maintenance

Part 7 is the current application. Parts 1–6 retain their independent tutorial builds. See [architecture](ARCHITECTURE.md), [contributing](CONTRIBUTING.md), and [security](SECURITY.md) for build boundaries and handling of local data.

[Phase 1 status](PROJECT_STATUS.md) · [Repository audit](REPOSITORY_AUDIT.md) · [Test report](TEST_REPORT.md) · [Changelog](CHANGELOG.md) · [Open gates](ROADMAP.md)

Happy coding! Build your own JARVIS! 🎙️⚡  
*Follow & Subscribe to **NAZIB** for more AI & Android tutorials!*

