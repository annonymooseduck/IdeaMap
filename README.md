# IdeaMap

Speak a thought now; turn it into a structured map later.

Version **0.2.1** records, plays and deletes local voice notes, and transcribes saved
audio on the phone with Whisper base. Kotlin, Jetpack Compose, Room and sherpa-onnx.
Milestone 1 and list deletion were confirmed on the owner's Samsung S26 Ultra
(Android 17). Milestone 2 is implemented; phone benchmarks and acceptance remain pending.

## Use

Record a note, stop recording, open it and tap **Transcribe**. The model is included;
no download, account or connection is needed on the phone. Text appears as sections
finish. Stop from the app or notification, then **Resume transcription** to continue.
Select transcript text to copy it. Delete from the recording list or details with confirmation.

Install updates over the existing app to preserve notes. Do not uninstall or clear
storage. Debug APK updates must use the same signing key. Audio and transcripts
are app-private and excluded from cloud/device-transfer backups. There is no
INTERNET permission, analytics, Gemini integration or cleanup model in this version.

## Build

Use JDK 21, Python 3.11+, Android SDK Platform 36, Build Tools 35.0.0 and Platform
Tools. Set your SDK path in untracked `local.properties` (`sdk.dir=...`), or open the
project in Android Studio. The GUI is optional.

```powershell
$env:JAVA_HOME = 'C:\Path\To\jdk-21'
python tools/fetch_stt.py
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The fetch script downloads and checks pinned runtime/model files (about 200 MB).
They are build inputs ignored by Git; the resulting APK includes the model.
Gradle 8.13, AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2025.12.00 and Room 2.8.4 are
pinned. Minimum API 29, compile/target 36, Java 17 bytecode. This APK targets
**arm64-v8a phones**; x86 emulators are not supported by this build configuration.
See [third-party notices](THIRD_PARTY_NOTICES.md).

## Recording and recovery

A microphone foreground service writes PCM16 mono WAV incrementally to private
storage, requesting 16 kHz with 48/44.1 kHz fallbacks. Room creates the session first
and stores its actual sample rate. Capture syncs about once per second. Normal stop
finalizes the WAV; reopening after process termination repairs its header from the
available complete samples and marks the session INTERRUPTED. Capture never restarts
automatically. Missing files and low storage produce visible errors. Uninstalling or
clearing app data removes notes; hardware failure and unsynced buffers can lose audio.

## Local transcription

The `stt` package exposes a replaceable SpeechEngine interface. Whisper base
multilingual int8 is the initial benchmark candidate, with automatic language detection.
The CPU uses up to four threads. One native engine is loaded for the active job and
released afterward. Recording and transcription cannot run together.

Audio is read in bounded sections of at most 25 seconds, preferring a low-energy
boundary near the end. Original sample rates are passed to the engine for resampling.
Each completed section atomically saves raw text and its exact audio-frame cursor.
Cancellation waits for the current native decode; saved progress can be resumed.
After process termination, RUNNING becomes INTERRUPTED on reopening. The current
unsaved section must be decoded again; saved sections are not appended twice.
Section boundaries can affect recognition quality, and Whisper may misrecognize words
or invent text in background noise. Review raw text before relying on it.

Transcription runs in a foreground service with progress/Stop notification and a
bounded, renewed wake lock. API 35+ uses mediaProcessing; older supported versions
use dataSync for local file processing. Android time limits can interrupt long jobs.
Room migration 1 -> 2 adds separate transcription state without replacing existing
recordings. Deletion is blocked during active work.

Processing time, highest sampled app PSS memory and coarse battery percentages are
shown below the text. These are diagnostics, not precise energy or peak-memory measurements.
Choose the final model after the one-minute/five-minute phone benchmarks; the phone
usually has about 6 GB free despite its 12 GB total. Later STT and cleanup stay sequential.

## Verification and milestone gate

[Phone checklist](PHONE_TEST_CHECKLIST.md) · [0.2.1 verification](docs/V0.2.1_VERIFICATION.md)
· [roadmap](docs/ROADMAP.md) · [original architecture](docs/VOICE_TO_MAP_PLAN.md).

Host tests cover WAV recovery, recording/transcription state, chunk boundaries,
checkpoint/resume and failure preservation. Instrumentation tests exercise Room and
the migration on Android; run `./gradlew connectedDebugAndroidTest` with a connected
arm64 device. Do not advance to Milestone 3 until phone results are reviewed.
Milestone 3 uses synthetic text only; real notes remain local until Milestone 6.

## Version control and laptop storage

The private GitHub repository stores source, tests, schemas, dependency hashes and
instructions. It excludes APKs, recordings, models, runtime binaries, local SDK paths
and signing keys. Share access by inviting collaborators; private links require access.

Keep only the latest verified APK and phone guide in this chat's outputs folder.
Remove superseded APKs, temporary downloads/logs and rebuildable app/build output
after packaging and pushing. Keep the working source, one copy of model/runtime inputs,
Android SDK, useful Gradle caches and the original debug signing key. Git history
preserves earlier source versions; no duplicate source ZIPs are needed.

## Version 0.2.1

Fixes Android rejecting transcription startup with foreground service type NONE.
Uses the native typed startForeground API so mediaProcessing reaches Android unchanged.
Install over the existing app and retry Transcribe; no data reset is needed.
