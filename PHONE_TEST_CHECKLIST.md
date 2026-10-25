# IdeaMap 0.2.1 — Milestone 2 phone tests

Install IdeaMap-0.2.1-debug.apk on the Samsung S26 Ultra **over the existing app**.
Do not uninstall or clear data: existing recordings should remain. The APK is larger
because Whisper base is bundled; it works without internet or a model download.

## Tests

- [ ] Upgrade preserves old recordings; playback and list deletion still work.
- [ ] Enable airplane mode, open a saved note and tap Transcribe. Text appears and remains after restarting the app.
- [ ] Record and transcribe a one-minute note. Compare text with audio, including names and the start/end.
- [ ] Repeat with a five-minute note. Check for missing/repeated words near section boundaries.
- [ ] Lock the screen or open another app during transcription; it continues with a notification.
- [ ] Stop from that notification. It may take until the current section finishes. Resume and check that saved text is not duplicated or lost.
- [ ] During a separate run, wait for some text, force-stop IdeaMap in Android Settings, then reopen. Saved text/audio remain, nothing restarts automatically, and Resume finishes the note.
- [ ] Rotate/reopen the UI during processing; progress remains consistent. Repeated taps do not start duplicate jobs.
- [ ] Recording/deletion are disabled during transcription; transcription is disabled during recording. Both become available afterward.
- [ ] Play the original audio after transcription, then verify deletion removes the session with confirmation.

## Benchmark results to send back

Run unplugged under normal phone load; keep other app use similar for both clips.
For each, report the processing time, highest sampled app memory and battery readings
shown below the transcript, plus accuracy and how warm the phone became.

| Clip | Processing time | Sampled memory MB | Battery before -> after | Accuracy / heat / issues |
|---|---|---|---|---|
| 1 minute | | | | |
| 5 minutes | | | | |

Battery percentages are coarse; a small change or zero change is not a precise energy
measurement. Sampled memory can miss peaks. Cancellation/resume accumulates saved
processing time and preserves the first battery reading, so use uninterrupted runs
for the comparison. A force-stop can lose timing for the unfinished section.

Whisper base int8 is the starting candidate. We will keep it or choose a smaller
model based on these results. Milestone 3 is not started; real notes stay local.

If installation or transcription fails, send the exact message. Do not clear data.
