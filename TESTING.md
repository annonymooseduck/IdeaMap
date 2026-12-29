# Testing and safe updates

## Build from the checkout root

Use PowerShell 7, JDK 21, Python 3.11+, Android SDK 36, Build Tools 35.0.0, Platform Tools, NDK 27.2.12479018 and CMake 3.22.1. Set `JAVA_HOME`, `ANDROID_HOME` and put Platform Tools on PATH. Use local SDK configuration per [README](README.md). Before building an update, use the original debug keystore. Gradle accepts its path via `IDEAMAP_DEBUG_KEYSTORE`. Never commit signing material.

```powershell
python tools/fetch_stt.py
python tools/fetch_gguf_deps.py
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
.\gradlew.bat :app:assembleRelease
```

Fetch scripts verify pinned inputs. Gradle 8.13 can use `--offline` once dependencies are cached. Limit parallelism with `--max-workers=2` if needed. The unsigned release output is for packaging checks. The installed test app uses debug signing. No Gemini key is needed. With Node.js, Playwright and Edge available, run both offline suites against loopback. Set `NODE_PATH` if Playwright is installed outside the repo.

```powershell
node tools/test_mindmap.cjs
node tools/test_layouts.cjs
```

## Midnight & Ice Home and recording detail

On an isolated Android test device, open Home under the normal app theme. Confirm that Record is visible immediately, including with a large display font. Start and stop a fictional recording. Check the live indicator, elapsed time, Stop recording, and the saved row. Check compact rows for a named recording, an unnamed recording, a long title, and interrupted work. Open a row and verify Audio, Transcript, Map, Rename and Delete from Recording options, and Android Back. Check that the system bar icons remain legible.

For Stage 2, stop a fictional recording from Home and confirm **Name recording** opens after **Saving…** finishes. Enter a name and check the matching row and detail after reopening the app. On a second capture, dismiss the prompt and verify the recording can still be played and renamed from **Recording options**. Repeat by stopping from the notification with IdeaMap in the background. Reopen IdeaMap and confirm the prompt appears once. Recreate the activity with the prompt open and check the entered text is retained. An interrupted or failed capture should show its existing error and leave naming manual.

NavigationTest.savedRecordingPromptsOnceAndKeepsTheEnteredNameAcrossRecreation uses a silent WAV fixture to verify the dialog, rotation, name persistence and one-time delivery on an isolated device. The manual recording check also exercises the microphone service and notification stop.

NavigationTest.focusedTabsSettingsAndReviewedDraft covers moving between Home, Settings, and recording detail on an isolated fixture, including renaming from Recording options.

For Stage 3, open Transcript for a fictional new recording, a paused transcription and a complete transcription. Check that Transcribe or Resume transcription is reachable when available, errors and partial text are visible, and a long original transcript can expand and collapse. Save a reviewed draft and verify Continue to map appears alongside the saved selection. Compare a changed draft, switch tabs and recreate the activity. On Map, verify Go to transcript before review, Prepare private preview or GGUF setup after review, and Open map first on a saved fixture. Check that viewing the tab never scans, approves or queues automatically. Use fictional fixtures to check retry, queued cancellation and saved-map actions without making a cloud request.

## Home and Recording Library

Once a matching test APK is installed on an authorized idle phone, run the focused Library test. It creates six silent WAV fixtures and removes its own recordings and folders at the end.

~~~powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.ui.RecordingLibraryPhoneTest#organizesAndDeletesFictionalRecordings' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
~~~

- Run the debug unit suite for Library search, item and status filters, sort order, and partial failure with a retry in confirmed bulk deletion. The Android MigrationTest opens a populated version 1 database, upgrades to the current schema, checks transactional folder moves and verifies that deleting a folder preserves the recording, transcript and privacy draft.
- On an authorized phone, use at least six fictional recordings and several folders. Verify that Home shows five newest across folders and Library shows folders beside unfiled recordings. Switch with the bottom destinations, confirm Library retains its position, and check that selection actions take the bottom area during Select. Check Library-wide and folder-scoped search, Folders only, Recordings only, and sorting with a map-status filter.
- Move a fictional recording with a saved map into a folder and open it from Home and Library. Rename and delete the folder and reopen the same recording from Library root. Check recording and folder paths in search results. From Home and Library, cancel a bulk delete, then confirm a deletion of fictional recordings and check the count and remaining rows. Repeat the navigation and selection checks at the maximum text size available on the phone. Confirm the full IdeaMap title and Record are visible before scrolling. Search for a long fictional name and check that the query, folder name and recording title wrap. In a bulk-delete confirmation with overflowing content, check that the scroll hint appears, scroll to the second recording, and verify Cancel and Delete remain reachable. Restore the original Android text size afterward.

## Adaptive recording detail and shared timeline

On a fictional saved recording, open Split view and check Map, Transcript and Audio. Use Apply and verify all three are visible. Verify Map and Transcript stack in portrait, and manually rotate to put Map beside Transcript with compact playback beneath Transcript. On a wide screen, check all three columns. Reopen the picker, deselect panes and verify their choices survive manual rotation. Repeat with large text. Check that a map node is visible inside the embedded viewport on opening and after rotation. Check independent scrolling, full-width map access, and retained audio position.

Select a node and verify the transcript scrolls to its highlighted passage and shows the timestamp beside it. Scroll independently to read the surrounding text. Select an ambiguous or ungrounded node and check that the transcript keeps its scroll position. In a merged map, confirm the source recording label and try the original recording and a follow-up. Use Show in Audio for forward and backward jumps while paused and while playing. Exercise visible and hidden Audio, returning to Map, missing audio, and resolved answers. Verify that only one recording plays.

Focus a node in Map, then remove Map and enable both Transcript and Audio through Split view. Reopen Map and repeat. In a short split viewport, swipe within long node notes and reach Show in Audio. Use Map type and Full-width map. The fictional phone fixture checks three focused transitions, a touch swipe, and the full-width round trip. After saving a transcript selection, verify the transcript starts without a pinned tool shortcut. Scroll to Show advanced tools to reach repetition review, local cleanup and debug reporting. With timed fictional audio and the Transcript and Audio panes open, play across two passages and seek forward and backward. Verify the current passage is highlighted, silent gaps have no highlight, and a physical swipe inside Transcript stops automatic movement while playback continues. Tap Resume following audio and verify the current passage returns. Repeat with merged source audio and with a recording missing verified timing. Test naming focus, Skip, rotation, and save failure. Scroll a long privacy preview and check that the review and approval controls remain reachable. Repeat privacy editing and explicit final confirmation from the split Map pane.

RecordingSplitPhoneTest.followsPlaybackAndResumesAfterManualScroll verifies the marked passage during playback, a physical swipe that pauses following across a passage change, and Resume following audio returning to the current passage. The fictional RecordingSplitPhoneTest.followsBaseAndMergedSourcesIntoMainAudio case exercises the recording-detail screen, all two-pane pairings, the compact three-pane phone layout in portrait and landscape, visible embedded map nodes in both orientations, checkbox persistence, and the shared timeline. It verifies both picker choices and preserves paused or playing intent as applicable. Run it after the in-place update checks.

```powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.ui.RecordingSplitPhoneTest#followsBaseAndMergedSourcesIntoMainAudio' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
```

### Sentence-level playback

Run the sentence alignment, audio index and transcript playback timing unit tests. They use fictional text and PCM, with a deterministic decoder to verify measured boundaries, text matching, legacy rows, gaps, cancellations and a fine passage that crosses the end of a sentence-timed section.

On an authorized Android device, run the saved-index fixture first.

~~~powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.ui.RecordingSplitPhoneTest#followsSentencesInsideOneSectionAndResumesAfterManualScroll' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
~~~

For local Whisper verification, use a short fictional recording with two clearly spoken sentences of different lengths and a deliberate pause between them. Transcribe it and play or seek in the Transcript and Audio split. Check that the correct sentence is highlighted, the pause has no highlight, a swipe suspends automatic scrolling, and Resume following audio returns to the active sentence. Repeat with a continuous passage where sentence checking fails and confirm passage following still works. Open an older recording with short links and use **Audio → Improve transcript timing locally**. Cancel once, then retry. Confirm the saved transcript and map remain available. The seeded instrumentation fixture verifies playback and does not measure recognition accuracy or alignment coverage.

## Obsidian export

On an authorized Android test device, open a fictional recording with a saved map, a local map answer, and a saved reviewed transcript. Include a timed passage and a reviewed edit that cannot be matched to timing. Choose **Recording options (⋮) → Export… → Map → Choose format → Obsidian · Markdown note**. Pick a scratch folder in the test vault. Compare the note with regular Markdown export and confirm it keeps the map hierarchy, source excerpts, and local answer. Cancel one folder pick and export again. Verify duplicate saves preserve the first file.

Use the **Export transcript to Obsidian** shortcut in Transcript and the **Reviewed transcript** option in Recording options. Check the original wording of the saved selection, a timestamp beside the timed passage, and the edited passage without a timestamp. Choose **Map and transcript** and verify both named sections appear in one Markdown note. Try a recording with only a map, only a reviewed transcript, and neither, and check that unavailable choices are disabled. Try map JSON, Markdown, Mermaid, and **PNG · visible view** from Recording options. In the PNG preview, adjust the view and use **Save PNG**. Check that recorded maps in either viewer have no Export map item.

The Android 12+ fixture uses the real system folder picker in a generated Documents folder. It checks cancellation, duplicate map exports, reviewed transcript from the menu and Transcript shortcut, combined export, verified timestamps in the saved Markdown bytes, and disabled choices for missing export sources. It removes its fictional recordings and notes.

~~~powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.render.ObsidianExportDeviceTest' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
~~~

## Privacy review

Use a fictional preview with a name replacement and a second appearance of the first name. Confirm the exact outgoing note is readable and placeholders are highlighted. Open the local replacement key, hide another phrase, and restore a manual replacement. Confirm each edit produces a new preview that requires fresh approval. Before completing review, after changing the selected transcript, and after editing or changing the destination model, check that an old confirmation cannot queue the note. Cancel a confirmation and verify the preview stays available. Check that sent and queued notes are read-only and still offer their relevant actions.

PrivacyReviewDeviceTest.approvalRequiresTheCurrentExactPreview verifies initial approval, cancel, revision and destination-model changes, and the exact confirmation snapshot with a fake callback. The callback stays in the test harness.

```powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.ui.PrivacyReviewDeviceTest#approvalRequiresTheCurrentExactPreview' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
```

## In-place map source audio

On a fictional saved map, use Play source section for a uniquely matched quote. Check that the map and selected node stay visible, playback starts at the matched offset, and the scrubber covers only the excerpt. Pause and seek, resume, let playback reach its approximate endpoint, then replay and close the player. Verify that backgrounding and reloading stop playback. With a fictional merged map, choose between matched source recordings and try playback from a resolved answer. An ungrounded or ambiguous quote should offer no playback.

MapSourceSeekingDeviceTest.matchedSourceSeeksWithoutLeavingTheMap uses a silent 10-second WAV and a grounded 2–7-second excerpt in a fictional saved map. It exercises the viewer bridge, pause, seeking, replay, and background release. Run this single test on an authorized phone after the update checks below.

```powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.render.MapSourceSeekingDeviceTest#matchedSourceSeeksWithoutLeavingTheMap' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
```

Require OK (1 test). The fixture cleans up its own saved map, audio and viewer preferences.

MapMergeDeviceTest.appliesOneRecordingWithTwoSourcesAndRestoresTheOriginalAfterUndo exercises both recordings in the source picker and playback for a resolved answer, with three different excerpt ranges. The fixture applies and undoes a fictional merge locally and removes both recordings afterward.

```powershell
adb -s $device shell am instrument -w -r -e class 'com.hinz.ideamap.merge.MapMergeDeviceTest#appliesOneRecordingWithTwoSourcesAndRestoresTheOriginalAfterUndo' com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
```

## Pair and select the phone

Use trusted Wi-Fi. Check `adb devices -l` first. If necessary, use Android **Developer options → Wireless debugging → Pair device with pairing code**. Enter the code only at the local interactive prompt. Use the separate connection port on the main Wireless debugging screen. Ports can change. Skip pairing if already authorized.

```powershell
adb pair (Read-Host 'Pairing address and port')
adb connect (Read-Host 'Connection address and port')
adb devices -l
$device = Read-Host 'Authorized device serial from adb devices'
adb -s $device shell getprop ro.product.model
adb -s $device shell dumpsys package com.hinz.ideamap | Select-String 'versionCode=|versionName='
```

## Verify before updating

Confirm the target is idle with no recording, active processing, download or queued send about to run. Check package `com.hinz.ideamap`, nondecreasing version code and matching signer. The temporary copy below contains only the installed base APK. Stop on any command failure, missing digest or signer mismatch. Locate the original signing key if necessary. Never uninstall, clear data or downgrade to work around a failure.

```powershell
$bt = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0'
$apk = 'app\build\outputs\apk\debug\app-debug.apk'
$test = 'app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'
& "$bt\aapt.exe" dump badging $apk | Select-String '^package:'
$installed = adb -s $device shell pm path com.hinz.ideamap | Where-Object { $_ -match '/base\.apk$' } | Select-Object -First 1
if (!$installed) { throw 'Installed APK unavailable' }
$base = New-TemporaryFile
adb -s $device pull ($installed -replace '^package:', '') $base.FullName
foreach ($file in $base.FullName, $apk, $test) {
    & "$bt\apksigner.bat" verify --print-certs $file | Select-String 'certificate SHA-256 digest'
    if ($LASTEXITCODE) { throw 'Signature verification failed' }
}
& "$bt\zipalign.exe" -c -P 16 -v 4 $apk
```

Compare all three signer digests before proceeding. For native changes also inspect ELF alignment. Expect each LOAD alignment to be at least 0x4000. Check both variants by substituting release artifact paths. Verify the APK contains `libideamap_gguf.so` and excludes the OpenCL stub. The release manifest must omit `GgufProbeActivity`.

```powershell
$readelf = Join-Path $env:ANDROID_HOME 'ndk\27.2.12479018\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
Get-ChildItem 'app\build\intermediates\merged_native_libs\debug\mergeDebugNativeLibs\out\lib\arm64-v8a\*.so' | ForEach-Object {
    $_.Name
    & $readelf -lW $_.FullName | Select-String 'LOAD'
}
& "$bt\aapt.exe" list $apk | Select-String '^lib/'
```

## Preserve data and test

For an authorized debug update, compare on-device hashes before installation and again before first launch. The WAL may be absent. A checkpoint or migration can change database bytes, so investigate differences before assuming loss. Fingerprints are checks, not backups. Android backup is disabled. Keep hashes private.

```powershell
$check = 'run-as com.hinz.ideamap sh -c "find files/recordings no_backup/models -type f -exec sha256sum {} \\; | sort | sha256sum; sha256sum databases/ideamap.db; if test -f databases/ideamap.db-wal; then sha256sum databases/ideamap.db-wal; fi"'
adb -s $device shell $check
adb -s $device install -r $apk
if ($LASTEXITCODE) { throw 'Update failed' }
adb -s $device shell $check
adb -s $device shell am start -W -n com.hinz.ideamap/.MainActivity
```

Check the version and model selections after launch. Keep real content on the phone. For the opt-in test, link the verified GGUF or use its managed download in **Settings → Manage local models**. Install the matching test APK and run only the fictional workload on an idle device.

```powershell
adb -s $device install -r -t $test
adb -s $device shell am instrument -w -r -e ggufMigration true -e class com.hinz.ideamap.GgufMigrationDeviceTest com.hinz.ideamap.test/androidx.test.runner.AndroidJUnitRunner
```

Require the measurement bundle and `OK (1 test)`. Compare startup checks, available RAM, peak PSS, low-memory flags and timings with [build 60](docs/V0.12.0.md). The optional [benchmark](docs/GGUF_BENCHMARK.md) requires `-PideamapGgufProbe=true` on debug builds. Its timings do not establish normal startup eligibility.

The phone-testing workspace also contains the GGUF empty-result regression suite in
`gguf-cold-start/`. Configure `IDEAMAP_COLD_START_TEST_SOURCE` to point to its
`src` directory and add `-I <path-to-cold-start.init.gradle>` to the debug
instrumentation build. After the signer and idle checks above, use
`.\Run-GgufColdStart.ps1 -Adb <adb.exe> -Mode privacy -PrivacyDiagnostic production -PrivacyFixture retry-suite -ReportPath <path>`.
This runs the production scan on 16 fictional transcripts. Require 16 passing
fixture summaries, five retries in the expected sections, no added false positives,
and `OK (1 test)`. The unit suite covers malformed responses and cancellation.

Reserve `.\gradlew.bat :app:connectedDebugAndroidTest` for an isolated test device. The full suite and install lifecycle can affect app data. Review the [manual checklist](PHONE_TEST_CHECKLIST.md) before broader checks. Cloud tests require separate authorization.

## Local model storage

Run `.\gradlew.bat :app:testDebugUnitTest --tests com.hinz.ideamap.models.RetiredModelStorageTest` for the retired-file allowlist and repeated cleanup. On an isolated upgrade device, start with an old LiteRT preference and linked GGUF. After upgrading, verify that Local models shows Whisper and Qwen3 4B GGUF, and that both cleanup and privacy use the existing GGUF link. Confirm that a failed preview can be retried and still requires approval. Seed fictional retired downloads, a scoped LiteRT cache, a recognized top-level XNNPACK file and an unrelated export file. Cancel the retired-file confirmation once and verify the fixtures remain. Confirm it and verify that the retired files are gone and the export, supported models and link remain available. Inspect the APK for the required Whisper and GGUF native libraries.
