# IdeaMap 0.5.0 — models and local cleanup

Install over the existing app with no uninstall or data clearing. Check that old
recordings, transcripts and saved maps remain. Milestone 4 passed on 0.4.3.

## One-time model setup

- Open **Local models**. On Wi-Fi, download **Whisper base (161 MB)** and
  **Qwen3 1.7B 4-bit (977 MB)**. Keep 1.7B selected. 4B is optional, not needed initially.
- Check progress and notification; try cancel/retry and briefly losing connectivity.
  Incomplete files must not show as ready. Verified complete files are kept on retry.
- Close/reopen the app. Installed models must remain. Lock the screen while downloading.
- In airplane mode, record/transcribe a short note and open an existing map.
- Removing a model must leave recordings/transcripts/maps intact; that processing step
  should request a download while raw text/playback remain usable. Redownload to continue.
- Installing the same APK over itself should retain downloaded models (no new download).

## Cleanup quality and reliability

- Use completed 1-minute and 5-minute transcripts. Tap **Clean transcript locally**.
  Verify this works in airplane mode. Compare every cleaned section with the original:
  fillers/repeats may go; names, numbers, negation, order and meaning must remain.
- Report model name, recording length, displayed cleanup time, highest sampled memory,
  coarse battery change, perceived heat and any meaning changes or error message.
- Try a note with numbers and negation (e.g. “12 chairs, not 20”), false starts and repeats.
  Conservative checks may reject a rewrite; raw transcript must remain intact.
- Stop during cleanup, including model loading. It may wait for native initialization
  or cancellation completion. Choose **Use raw transcript** after stopping.
- Rotate, lock the phone and leave the app while cleaning; reopen the result.
- Force-stop during cleanup then reopen: original audio/text and completed draft sections
  must survive, with interrupted status. Retry starts from raw; no silent rerun.
- Repeated taps must not start overlapping models/recording. Deletion is disabled during
  processing. After completion, deleting a recording also deletes its cleanup draft.
- Failed cleanup/low memory must leave raw text and audio usable. If 1.7B quality is poor,
  optionally compare 4B (2,659 MB), with extra free memory; it is not yet phone-benchmarked.

Real text is still local. There is no real-note Gemini send action. Stop at this
milestone and report results before Milestone 6 redaction/approval work starts.
