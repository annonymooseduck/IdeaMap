# IdeaMap Milestone 1 — phone test gate

Device: Samsung S26 Ultra, Android 17, 12 GB RAM (about 6 GB available).
Install the debug APK and grant microphone and notification permissions.
Use disposable test speech first. Record results and any error text below.

- [ ] Deny microphone permission. Recording does not start; the app explains how
  to enable it. Enable permission in app settings and retry successfully.
- [ ] Record one minute, speaking at the beginning and end. Stop, open the session,
  play it, pause/resume and seek. Duration and both ends of the audio are correct.
- [ ] Record five minutes. Lock the screen for at least two minutes and then unlock.
  Stop from the notification. Listen to speech from before/during/after screen lock.
- [ ] Record while another app is visible. Return to IdeaMap and confirm the timer
  and recording continue. Stop and play the complete recording.
- [ ] Rotate while recording and return from Home. Only one recording continues.
- [ ] Tap Record/Stop repeatedly. No duplicate session/capture appears, no crash
  occurs, and the UI returns to a usable state after saving.
- [ ] Close/reopen after a normal stop. All recorded sessions and playback remain.
- [ ] Disable notifications, then record/stop inside the app successfully.
- [ ] During a disposable recording, use Android app settings → Force stop (or the
  adb command below). Reopen. The session is Interrupted, available audio plays,
  and no recording restarts automatically. Reopen again: recovery is unchanged.
- [ ] Disable microphone access during a disposable recording. The app stops or
  reports the interruption and keeps captured audio. Restore access and retry.
- [ ] During a disposable recording, let another app/call take the microphone.
  Check whether Android silences/stops capture; verify the app reports detected
  interruption and retains audio already captured.
- [ ] With airplane mode enabled, recording and playback work normally.
- [ ] Optional: on a spare test device/emulator with low storage, verify a visible
  error and retained partial recording. Do not fill your everyday phone for this.

Force-stop test (replace adb with its full path if needed):

```powershell
adb shell am force-stop com.hinz.ideamap
```

The manifest/APK audit checks no network permission and backup exclusions.
Airplane mode alone is not proof of the absence of network access.
If screen-off capture fails, note the Samsung battery setting and test once with
IdeaMap battery use set to Unrestricted; report both results before changing defaults.

## Results to send back

- APK version: 0.1.2
- Android build number:
- One-minute / five-minute playback:
- Screen lock / other app / notification stop:
- Force-stop recovery:
- Permission and microphone interruption behavior:
- Any failures, error text or unexpected battery behavior:

Milestone 2 starts only after these results have been reviewed.

## Recording deletion (0.1.1)

- [ ] Install 0.1.1 over the existing app. Existing recordings remain available.
- [ ] Open an old recording, tap Delete recording, then Cancel. It remains playable.
- [ ] Start playback, tap Delete recording, confirm. Playback stops and the recording disappears.
- [ ] Reopen the app. The deleted recording stays gone; other recordings still play.
- [ ] Delete an interrupted recording, including one with missing audio.
- [ ] While capturing, deletion is disabled. Stop/save, then delete successfully.

Install this update over the existing app; do not uninstall or clear app data.

## List deletion (0.1.2)

- [ ] From the main list, tap Delete on a recording. Details do not open.
- [ ] Cancel: the recording stays listed and playable.
- [ ] Confirm: only the chosen recording disappears, and the list stays open.
- [ ] Reopen the app: the deletion persists; other recordings still play.
- [ ] While recording, list Delete buttons are disabled; stop/save and retry.
- [ ] Delete from session details still works.

The user confirmed that deletion from details in 0.1.1 works on the phone.
