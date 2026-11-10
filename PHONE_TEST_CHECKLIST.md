## 0.9.4 — meaningful map branches

Newly generated maps now ask Gemini to choose a useful depth, group related ideas,
and use sub-branches for details/tasks/decisions without inventing categories.
The 30-node limit remains. Existing saved maps do not change.

Optional quality check: approve a new fictional note containing a project, two
work areas and specific tasks under each. Check that sub-branches reflect the note;
a simple note should still remain simple. No automatic send is performed by the update.

## 0.9.3 — exports and open questions

Automated Samsung checks passed: answer/resolved persistence across screen recreation,
actual save/reopen of JSON, Markdown, Mermaid and PNG in Downloads, and cancelled-export cleanup.
Mermaid now keeps the .mmd extension. No personal note was sent to Google.

To use: saved map → More → Open questions (answers save automatically), or
More → Export map → Choose format. Markdown includes your answers; PNG captures
only the visible view. Other document providers have not been checked.

## 0.9.2 — cleanup markers and comparison

- Transcript defaults to reviewed repetition suggestions; optional Qwen cleanup remains under Advanced tools.
- Compare original and saved draft shows both complete texts. Older drafts with changed/missing bracketed markers show a warning; existing drafts are not overwritten.
- New model cleanup rejects changed/missing audio markers, including [inaudible], [Music] and [Applause].
- Check the existing 5:15 draft warning and comparison. No cleanup rerun or Google request is required.

## 0.9.1 — recording names and local scan recovery

Phone checks pending: the phone was unplugged during implementation.

1. Install over the existing app. Recordings, transcripts, maps and downloaded models
   should remain. Tap **Rename** on the list or recording screen, enter a name and
   **Save name**. Reopen the app; the name should remain. Clear it to restore the date.
2. Open the 5:15 recording, select the intended saved transcript, and prepare the
   private preview again. A malformed local-model reply now gets a local format retry
   and, if needed, smaller overlapping sections. No Google request is made by this step.
3. Review the preview normally. If it still fails, copy its error/debug report; the
   message now identifies the failing section. Invalid results are never silently skipped.

## 0.9.0 — audio links, export and open questions

Install over the existing app; downloaded models and saved recordings stay in place.
No new Google request is needed to use these features on an existing map.

1. For an older recording, open Audio and tap **Build audio links locally**. After it
   finishes, open its saved map. Select a node with a verbatim source quote, then
   **Play source section**. Check that the right passage is audible. Pause/resume,
   replay and Close should work; leaving the app stops playback.
2. Sections are usually 20–25 seconds. Repeated/ambiguous quotes and rewritten
   quotes may have no link. New transcriptions create timing automatically.
3. Map → **More → Export map**: choose JSON, Markdown, Mermaid or PNG, then a
   destination. Exports contain restored names. PNG includes only the visible
   WebView; Fit the map first when appropriate. Audio/private keys are excluded.
4. **More → Open questions**: enter an answer and mark it Resolved. Close/reopen
   the map to confirm persistence. Markdown export includes the answer. No request
   is sent and the cached map itself stays unchanged.
5. Question answers belong to this saved map. Deleting it also removes its answers.
   Multi-note batching remains deferred.

## 0.8.2 — simpler screens

- Home: recording button and your recordings; configuration is under Settings.
- Recording: Audio for playback/deletion, Transcript for review/save, Map for privacy preview and saved maps.
- Transcript → Advanced tools & debug report retains report copying and optional model experiments.
- Settings → Manage local models, API settings & test lab, and daily sending limit.
- Long original transcripts and saved drafts can be expanded to read in full.
- Approval still requires reviewing the outgoing preview; changing tabs does not approve or send anything.

## 0.8.1 — automated device checks completed

2026-11-08: all seven layouts in portrait/landscape, node details, Reload, Activity recreation and edited view preferences passed on the Samsung phone through ADB. Fixed hidden-map resizing that caused MAP_SCRIPT during reopening. See docs/V0.8.1_VERIFICATION.md for exact coverage and remaining limits. These checks do not need another round of user screenshots.

# IdeaMap 0.8.0 — Milestone 8 phone tests

Install over the existing app. Reuse existing saved maps; no recording or API call is required. Local models, recordings and queue settings must remain.

1. Open an existing saved recording map. Enable airplane mode. Use the Layout dropdown to select Mind map, Outline, Flowchart, Graph, Pros / cons, Sequence and Custom tiers. The controls row scrolls horizontally on narrow screens.
2. Mind map: Fit, Expand all, Collapse, node/branch taps, pinch/pan still work. Native Back, JSON and Reload remain visible.
3. Outline: collapse/expand branches and tap labels for details/quotes. Flowchart/Graph: pinch/pan, Fit, tap a node; cross-links (when present) show dashed arrows and confidence. Parent arrows show hierarchy, not necessarily time.
4. Pros/cons: initial nodes are unassigned/context. Assign one to Pros and another to Cons, then change one back. Every node should remain accessible.
5. Custom tiers: Edit tier names, enter Problem / Causes / Solutions on separate lines, Apply tiers. Move nodes using their Group selectors. Rename or reduce tiers; no nodes should disappear.
6. Sequence: ideas appear in saved JSON order; no dates or chronological inference. Suggested chooses the map's cached suggested_layout.
7. Set tiers or groups, tap Reload, close/reopen and rotate: selected layout, tier labels and assignments should persist for that map. Other maps must keep separate preferences. Pan/zoom/fold position may reset.
8. Test portrait, landscape and split-screen. Main content must not become a thin strip or blank screen. Scroll horizontal controls to reach Details. Detail panel overlays at most 45% of the viewer.
9. JSON must be unchanged by layout/group edits. Old restored names must remain correct. Airplane-mode viewing and switches must work. Google usage and local queue counter must not increase.
10. Open a saved synthetic test map as well. No new request is needed. Existing map deletion/re-map and recording list still work.

Report any failure with app version, layout, orientation and a screenshot if useful. Milestone 8 remains pending until phone results.

---
Earlier checklist follows for regression reference.

Samsung phone note (confirmed 2026-11-07): set IdeaMap App info > Battery to Unrestricted / allow background usage for queue tests. With restricted background execution, Android stopped a send with worker reason 11; both queued notes succeeded after changing this setting. Android can still defer jobs; this does not guarantee delivery under every power condition.

0.7.4 retest: queue two fictional notes offline using Qwen 4B, reconnect without closing the app, and check both complete. There is a 10-second stable-network gate plus spacing/backoff. If interrupted, copy its worker stop reason. On a successful recording, test Delete saved map (cancel first, then confirm); transcript/audio/key must remain. Review and approve again to re-map. Deleting alone must make no API request.

# IdeaMap 0.7.4 — Milestone 7 phone tests

Install over the existing app. Existing recordings, downloaded models and offline maps must remain.
Keep gemini-3.1-flash-lite selected; existing custom preferences are preserved.

1. Use a new fictional garden note. Save unchanged/reviewed transcript, prepare and inspect redactions.
2. Enable airplane mode BEFORE approving. Approve and queue. Confirm QUEUED and the exact preview, close/reopen app; it must remain queued with no call.
3. Cancel it while offline. Reconnect: no request should occur. Prepare and approve again to send.
4. Retest reconnect after DNS failure: use Qwen 4B for the local scan. Queue another fictional note offline, close the app normally, restore connectivity and wait. Android may defer background work; reopening should show eventual saved map. Do not force-stop for this test.
5. Open the map offline and confirm restored names. Opening/reloading must not send again.
6. Set daily queue limit to 1. After one queued attempt today, queue another fictional note: it must wait. Raise the limit to 20; WorkManager may wait until its next scheduled retry. Counter includes failed attempts, uses phone-local midnight and is not Google's project-wide quota. Synthetic tests are outside this counter.
7. Queue two fictional notes: calls must be serialized and at least 60 seconds apart. Repeated approval taps must not duplicate an approved revision.
8. While offline/queued, save a different reviewed transcript. Old approval must be invalidated; reconnecting must not send the old preview. Rebuild/review/approve anew.
9. For a DNS lookup failure or actual 429/5xx response, observe waiting/retry status and no more than 3 attempts per approval. A numeric Retry-After must delay retries when longer. Timings are minimums; Android may schedule later.
10. Timeouts, interrupted/uncertain delivery, invalid map, 4xx other than 429 require explicit review; no automatic repeat. Force-stop requires manual reopening; interrupted sends must not silently restart.
11. Copy debug report for failures using fictional data. Check previous saved maps still work.

Batching remains optional and deferred: combining notes needs a combined preview and approval. No new models or recordings are bundled.

---
Previous milestone checklist retained below for regression reference.

# IdeaMap 0.6.5 — redaction and approval

Install over the existing app with no uninstall or data clearing. Check that old
recordings, transcripts and saved maps remain. Milestone 4 passed on 0.4.3.

## First retest: Milestone 6 (use a fictional note first)

1. Install 0.6.5 over the existing app. Open the previous recording and confirm its
   saved draft is visible without copying a report; recordings/models should remain.
2. Record a short fictional note: “Maya Finch is planning a garden with Northbridge
   Club in Riverton. Maya Finch will bring chairs. We need to decide who waters it.”
   Transcribe, then save a reviewed draft. If there are no suggestions, tap
   **Save unchanged transcript** and confirm its saved message appears.
   **Prepare private preview** should now be available with an installed local model.
3. Select a downloaded local model (retest Qwen 1.7B, then Qwen 4B if RAM
   permits). Tap Prepare private preview. This runs entirely on the phone. Check
   people, places and organisations are replaced and repeated names share a token.
4. Inspect the local replacement key. In the outgoing preview, type an exact remaining
   phrase into Additional name or phrase to hide; tap Hide every occurrence. Confirm
   the phrase is replaced, the field clears and approval is reset. No network send yet.
5. Close/reopen the recording and app: preview and replacement key must persist.
   Edit/re-save the cleanup draft: the old preview must be marked stale and sending
   blocked until rebuilt. Return to the fictional note for the send test.
6. Review every word of the preview, check the approval box, and open the send dialog.
   Cancel it first: status must remain PREVIEW with no recorded send attempt.
7. Review the linked Google terms for your account/use first (current terms describe
   professional/business API use and paid services for API clients made available to
   UK/EEA/Swiss users). With your own configured key/model, approve the fictional preview again
   and tap Send once now. Confirm it saves a map. Repeated taps/reopening must not
   make another call. Failed/interrupted sends offer Review for another attempt. Reopening review must not send; require fresh approval. Successful sends remain locked.
8. Open saved map offline and rotate. Names should be restored in labels/details
   where Gemini retained the placeholders; the cached response remains redacted.
   Reloading/viewing the map must make no new request.
9. Try stopping a local name scan or reopening after interruption: show a local scan
   error/rebuild action; no send should occur. Existing audio/transcript stay intact.
10. Copy debug report for results or failures. It includes raw transcript, draft and
    outgoing preview, so use the fictional note when sharing diagnostics.

Also verify a fictional note containing literal email/phone/postcode/URL text when
transcription produces those forms. Spoken “at/dot” forms may need manual hiding.
Regex/NER can miss indirect identifiers or over-redact; review is always required.
No real note was sent by the developer. Milestone 7 remains on hold for these results.

## Previous retest: short versus long synthetic inputs

- Open any recording → Local cleanup, keep Qwen 1.7B and GPU selected.
- Tap Run synthetic cleanup test. Wait for all eight cases to finish.
- Tap Copy synthetic test report and paste into the chat. For multipart copies,
  paste each part before copying the next. No new recording is required.
- Confirm suite length-position-v1 and Actual backend: GPU in the report.
- Compare each short case with its long/beginning and long/end partners. They use
  identical repetition text and identical surrounding context, moved as a block.
- The report includes character counts, exact responses, reference output/match and
  validation outcomes. Reference edits are not sent to Qwen. A reference mismatch
  is diagnostic evidence, not automatic proof the model response is wrong.
- Verify the two preservation controls and that your recording results are unchanged.
- M5 remains open; this experiment does not change normal cleanup behavior.

## Previous retest: GPU and verified repetition edits

- Install over the existing app. Saved recordings and old cleanup results should remain;
  old reports correctly retain CPU as their historical backend.
- GPU cleanup is on by default. Keep Qwen 1.7B selected and run the synthetic test.
- Copy its report. Check Actual backend: GPU (or CPU with a fallback explanation).
- The word/phrase fixtures should accept the same valid outputs even without a marker.
  The facts/unfinished-thought and meaningful-repetition controls should stay intact.
- Retry the one-minute recording and copy its normal debug report; inspect all edits.
- Optional comparison: Local models → switch Use GPU for cleanup off, rerun the same
  synthetic test and copy its report. Turn GPU back on after comparison.
- First GPU initialization may be slower because of compilation/cache creation.
- If GPU inference fails after initialization, select CPU and retry; partial/raw data
  remains. Automatic fallback is limited to initialization, not mid-generation retries.
- Model files are reused; Whisper still uses CPU. No speed/quality gate is passed
  until actual phone results are reviewed.

## Previous retest: synthetic cleanup diagnostics

- Install over the current app, then open any recording and its Local cleanup panel.
- Keep Qwen 1.7B selected. Tap **Run synthetic cleanup test**. No new recording needed.
- Wait for all four cases to finish, then tap **Copy synthetic test report** and paste
  into the chat. This is separate from the recording's Copy debug report button.
- Confirm the recording's transcript and saved cleanup result remain unchanged.
- Reopen the app and confirm the synthetic report is still available to copy.
- Check Stop during a test; the report should show STOPPED and preserve completed
  cases. A process-killed run retains its last saved checkpoint, marked RUNNING with
  an interruption explanation rather than claiming completion. It never auto-restarts.
- Record/STT/model download/cleanup must remain mutually exclusive during the test.
- Synthetic reports include raw response fragments and JSON-escaped output before
  normalization, the completion marker and validation outcome. No real notes sent.
- This diagnostic does not change cleanup prompting or validation. M5 remains open.

## Previous retest for useful edits and section formatting

- Retry cleanup on the existing one-minute repetition recording; copy its report.
- Check whether repeated words/phrases are reduced while facts remain intact.
- Retry the longer note; section boundaries must not add blank lines or break a
  continued sentence into a new paragraph. Original paragraph breaks should remain.
- Optional synthetic spoken fixture: "Um we need need chairs, chairs, chairs for
  the room. The next step the next step the next step is to call Maya. Bring twelve
  chairs, not twenty. But I am". Check the raw transcription first, then cleanup.
- A second control: "It was very, very important. I had had enough." Repetition
  that conveys emphasis or grammar should remain. Review all edits manually.
- Prompt efficacy has NOT been verified by unit tests; this phone comparison is
  required. Models and CPU backend unchanged; M5 remains open.

## Previous retest for sentence boundaries and repetitions

- Retry cleanup on the existing five-minute recording, then copy the debug report.
- Section counts may change: sentence/paragraph boundaries are now preferred.
- Confirm no distinct words disappear, including unfinished sentence endings.
- A missing completion marker permits only reducing adjacent copies of yeah/um/uh/erm/er,
  retaining at least one copy of each run. Other missing-word changes remain flagged.
- Repeat a short personal voice note to check practical cleanup quality.
- CPU processing and downloaded models are unchanged. M5 quality gate remains open.

## Previous retest for copy report and escaped text

- Open the five-minute recording. Under Local cleanup, tap **Copy debug report**.
  Paste into a text field/chat and check raw text, result, warnings and benchmarks.
  The report includes your transcript: paste only a note you want to share.
- Retry cleanup, then copy again. New runs retain every rejected section; older
  results cannot recover rejected outputs that were never saved.
- A JSON-quoted unchanged response with escaped newlines should no longer trigger
  an extra-word warning. Changed text can still be flagged for review.
- Check normal clipboard confirmation, Unicode and paragraph breaks. If a report
  is unusually large, paste each numbered part before copying the next part.
- Downloaded models remain installed; no additional model download is needed.

## Previous retest for missing completion marker

- Retry the same one-minute note. A word-for-word echo should keep the original
  transcript without a missing-marker warning and show “no edits returned”.
- Your previously downloaded models should still be installed.
- Check the complete ending of the note and original paragraph formatting.
- Try a filler-heavy note too: cleanup should remove fillers or clearly flag a
  rejected edit. An unchanged result alone does not demonstrate cleanup quality.
- Report any remaining section warning; then continue the five-minute benchmark.

## Previous cleanup-rejection checks

- Previously downloaded models must remain installed; no redownload is needed.
- Retry cleanup on the same 24-second note.
- If a section is rejected, its original text must remain in the review result.
  Tap **Inspect rejected output** to see what Qwen returned locally.
- Report the reason and word counts, and whether Qwen added commentary or removed
  meaningful content. There is no need to share private note text.
- Check a filler-heavy note and one containing numbers/negation. The original
  transcript must remain unchanged; the result/diagnostics must survive restart.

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

0.6.5 retest: remove a manually hidden phrase, then hide a corrected phrase. Save the reviewed transcript again; the old preview must require rebuilding. Test offline failure, reopen review, reconnect and explicitly approve again.
