# IdeaMap

IdeaMap is an Android app for recording voice notes and turning them into structured
maps. Transcription, optional cleanup, and preparation of a privacy preview run on
the phone. Gemini generates the map from the text you approve. Saved maps open
offline.

## Get started

1. Open **Settings → Manage local models** and download **Whisper base** for
   transcription. Download **Qwen3 4B GGUF** for privacy scans and optional cleanup,
   or link an existing verified `Qwen3-4B-Q4_K_M.gguf` file. One copy serves both
   tasks.
2. To generate maps, save your Gemini API key in **Settings → API settings & test lab**.
3. Record a note, open its **Transcript** tab, and tap **Transcribe**. Review and
   save the transcript. You can keep the original wording or use the cleanup tools.
4. In the **Map** tab, tap **Prepare private preview**. Check exactly what will be
   sent, hide any details the scan missed, then approve the request.

Use **Batch maps** to prepare several recordings for separate maps. Each preview
needs its own approval. To add one recording to a saved map, open that map and
choose **More → Add recording**.

Saved maps offer several layouts, local open-question answers, and source-audio
playback where an excerpt can be matched. Open **Recording options (⋮) → Export…**
to choose **Map**, **Reviewed transcript**, or **Map and transcript**. A map can
export to Obsidian, JSON, Markdown, Mermaid, or a PNG from a map preview. A
transcript export keeps the saved text and verified timestamps. The combined
option saves one note with separate map and transcript sections to a vault folder
you choose. The Transcript tab also offers **Export transcript to Obsidian**.

## Privacy

IdeaMap prepares the preview on your phone. Audio and the replacement key stay
local. When you approve a map request, Gemini receives the preview text, including
any identifying details left visible. Queued requests can send when you reconnect. Model downloads use HTTPS and are checked against
pinned file sizes and checksums.

Privacy scans can miss identifying details or hide too much. Review every preview
before approving it. The Gemini API key is encrypted using Android Keystore.
Clearing app data or uninstalling deletes the local recordings, maps, and settings.
The app excludes its data from Android backup.

## Build and install

IdeaMap runs on Android 10 (API 29) or later on arm64. To build it, install JDK 21
(Temurin 21.0.13.1+2 or a later security-patched build), Python 3.11+, Android SDK
Platform 36, Build Tools 35.0.0, Platform Tools, NDK 27.2.12479018, and CMake 3.22.1.
Configure the SDK in untracked `local.properties` or open the project in Android Studio.

From the project directory on Windows, run the following commands.

```powershell
$env:JAVA_HOME = 'C:\Path\To\jdk-21'
python tools/fetch_stt.py
python tools/fetch_gguf_deps.py
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Use the existing app's signing key to update in place and retain its data. Debug
builds use the configured debug key. Set `IDEAMAP_DEBUG_KEYSTORE` to reuse an
existing debug keystore if needed. Model weights are managed separately in the app.
Building requires no Gemini API key.

Run `.\gradlew.bat :app:connectedDebugAndroidTest` for device tests on a connected
arm64 phone. See the [migration report](docs/V0.12.0.md) for the opt-in GGUF inference test
and RAM measurements.

## Project documentation

- [Changelog](CHANGELOG.md)
- [Phone testing checklist](PHONE_TEST_CHECKLIST.md)
- [Roadmap](docs/ROADMAP.md)
- [Original design](docs/VOICE_TO_MAP_PLAN.md)
- [Third-party notices](THIRD_PARTY_NOTICES.md)
