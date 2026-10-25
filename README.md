# IdeaMap

Speak a thought now; turn it into a structured map later.

IdeaMap is a personal Android app being built in milestones. Version **0.1.2**
provides reliable local recording, playback, interrupted-recording recovery and
confirmed deletion. Transcription and mind maps are planned; they are not yet
implemented. Built with Kotlin, Jetpack Compose, Room and recoverable PCM WAV files.

## Current features

- Record with the screen locked or another app visible using a foreground service.
- Play and seek through saved recordings.
- Recover available audio after an interrupted recording.
- Delete individual recordings with confirmation.
- Keep all notes on the phone, with no internet permission and no cloud backup.

The initial phone checklist was completed by the project owner on a Samsung S26
Ultra running Android 17. Deletion from session details has also been confirmed on the phone. List deletion in 0.1.2 still needs verification.
See [the roadmap](docs/ROADMAP.md) and [phone testing](PHONE_TEST_CHECKLIST.md).

## Open and build

Open this folder in Android Studio, use **JDK 21** for Gradle, and install Android SDK
Platform 36, Build Tools 35.0.0 and Platform Tools. Set `sdk.dir` in the untracked
`local.properties` to your SDK directory. Android Studio can configure this automatically.

Windows PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Path\To\jdk-21'
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. Install it by opening the APK
on the phone, or enable USB debugging, authorize the PC and run:

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The Android Studio GUI is optional. Java 17 bytecode is generated with JDK 21.
Pinned versions: Gradle 8.13, AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2025.12.00,
Room 2.8.4. Minimum Android API 29; compile/target API 36. Runs on newer Android
versions through Android compatibility; physical Android 17 verification is required.

## How recording works

The UI starts a microphone foreground service while visible. The service holds a
partial wake lock for capture, writes PCM16 mono samples to app-private storage,
and syncs about once per second. It requests 16 kHz and tries 48/44.1 kHz when
initialization at 16 kHz is unsupported. The actual rate is stored with each session.

Room saves session identity before capture. On normal completion the WAV length is
finalized. On a fresh process launch, unfinished sessions have their WAV lengths
repaired from available bytes and become `INTERRUPTED`. Recovery retains complete
16-bit samples and drops at most one trailing partial sample. Missing or truncated
files produce a visible error rather than fabricated audio. Recovery is idempotent.

Audio survives app restarts, but uninstalling or clearing app storage deletes it.
Force-stop, reboot, microphone revocation or OS termination stops recording;
recording never resumes automatically. The last unsynced buffers may be lost in a
power failure, and storage hardware failures cannot be made lossless. WAV files
are capped below the format's 4 GiB limit. Low storage stops capture with an error.

There is no INTERNET permission, analytics or remote processing. Backup XML excludes
all app data from cloud backup and device transfer, in addition to `allowBackup=false`.
Audio is sandboxed by Android; this milestone does not add application-level encryption.

## Structure

- `audio`: recorder interface, foreground service, observable state and WAV repair.
- `data`: Room sessions and repository, with separate recording status.
- `ui`: record/list screen and session playback.

No STT, cleanup, redaction or Gemini code is included. Real notes remain local.
Later pipeline stages will use migrations; destructive migration is not enabled.
Follow `PHONE_TEST_CHECKLIST.md` before moving to Milestone 2.

## Tests

JVM tests exercise five-minute WAV finalization and byte preservation, stale header
recovery, partial-sample recovery, truncated files, and recording outcome rules.
The Android instrumentation test uses a real in-memory Room database to verify
normal completion, interrupted/missing-file recovery, and repeated recovery.

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

Instrumentation tests require a connected phone/emulator. Host tests do not prove
microphone behavior, Samsung power management or notification behavior.

## Version 0.1.1: recording deletion

Open a recording and choose **Delete recording**. Confirmation removes its audio
and Room entry. Cancel keeps it. Playback is released before confirmation, and
deletion is disabled during capture. File-removal failures retain the entry and
show an error; interrupted entries with missing audio can still be deleted.
No database migration is needed. Install over 0.1.0 to preserve existing notes.
The phone checklist for Milestone 1 was reported completed by the user before
this update; the deletion checks still need physical-phone verification.

## Version control and sharing

Source code, tests, the Gradle wrapper and Room schema are versioned. Build outputs,
recordings, local SDK paths and signing keys are ignored. Clone the repository,
configure your own Android SDK location, then follow the build instructions above.
To update an installed APK from the same signer, install the new version over the
existing app; uninstalling clears notes. Independently built debug APKs may use a
different signing key and cannot update the original installed build.

## Version 0.1.2: delete from the list

Each recording card now has a **Delete** button. Confirm or cancel directly from
the list without opening the recording. The same confirmation dialog and repository
protections are used by both the list and details screen. Deletion remains disabled
during capture. Install over the existing version to keep recordings.
