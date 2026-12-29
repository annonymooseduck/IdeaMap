# IdeaMap roadmap

## Confirmed approach

Android only, Kotlin + Compose. Process after recording stops. Local STT, cleanup
and redaction come before explicit approval to send redacted text to Gemini.
Raw audio and raw transcripts stay on the phone. Each processing stage must save
its result. One Gemini call per session; layouts reuse cached map JSON.

## Milestones

- [x] 1. Reliable recording, playback, Room sessions and recovery.
- [x] 1.1. Individual recording deletion (confirmed on phone).
- [x] 1.2. Delete directly from the recording list (confirmed on phone).
- [x] 2. On-device speech-to-text; phone checklist passed. Whisper base retained (2 min audio / 6 sec processing, about 900 MB sampled memory).
- [x] 3. Synthetic-only Gemini JSON round trip; all phone tests passed on 0.3.0 with default Gemini 3.5 Flash-Lite.
- [x] 4. Offline markmap viewer and compact landscape layout; phone acceptance confirmed on 0.4.3.
- [x] 5. Local models benchmarked; reviewed repetition removal/keeping and persistent draft confirmed on 0.5.13. Automatic model cleanup remains optional and limited.
- [x] 6. Phone acceptance confirmed on 0.6.5: regex + local-model name scan, editable redactions, mandatory preview approval, explicit sends with manual failure recovery and local placeholder restoration. Approved fictional note produced a restored map using gemini-3.1-flash-lite; offline reopening confirmed.
- [x] 7. Phone acceptance confirmed on 0.7.4: offline queue/reconnect, automatic retry, daily limit, map reuse, two-note completion, cancellation and stale-preview blocking. Samsung battery usage requires Unrestricted. Optional batching deferred pending combined approval.
- [x] 8. Implemented in 0.8.0: outline, Mermaid flowchart/graph, manual pros/cons and custom tiers, sequence in cached order, suggested view and local view preferences. Automated Samsung device layout/reopen/preferences checks passed on 0.8.1; remaining broader acceptance checks pending (see V0.8.1_VERIFICATION.md).
- [x] 9. UI simplification started first at the owner's request: 0.8.2 adds focused recording tabs and Settings, with device-tested navigation. 0.9.0 adds section-level node/audio links, JSON/Markdown/Mermaid/visible-view PNG export, and locally saved open-question answers. Short-recording audio links confirmed by owner. 0.9.1 adds editable recording names and bounded local scan recovery; recording naming was checked on the phone and the owner confirmed long-note preview recovery. 0.9.3 verifies all four exports through Downloads and question-answer/resolved persistence plus Markdown inclusion. Broader owner acceptance remains pending.

Test each milestone on the phone before moving on. Hardware baseline: Samsung
S26 Ultra, Android 17, 12 GB RAM with around 6 GB usually available. Choose local
models through measurement. Verify Gemini terms, quotas and model names when
that integration is implemented; the original plan's estimates are provisional.

The [original design](VOICE_TO_MAP_PLAN.md) preserves the project proposal and
architecture. The README and this roadmap describe what is implemented now.

## Completion audit — 11 November 2026

0.9.7 completes the agreed implementation and automated/device checks. See
[V0.9.7_VERIFICATION.md](V0.9.7_VERIFICATION.md) for current evidence and the
root PHONE_TEST_CHECKLIST.md for manual acceptance. The owner explicitly deferred
both multi-note batching and incremental map merging. Earlier pending-check notes
above are historical and superseded by this audit.

## Incremental maps

0.10.0 adds one-recording merges, with separate approval for the redacted map context
and follow-up note. Changes can add branches, source excerpts, or explicit questions
and resolutions. The map keeps earlier revisions for undo. The owner confirmed
the live fictional merge on the Samsung.

0.11.0 adds separate-map batching. The batch keeps the selected recordings and
their progress. Local preparation is sequential, and each request uses the
existing per-recording approval, offline queue and retry workflow.

## Planned changes

- [x] **Adaptive recording detail.** Check Map, Transcript and Audio independently. Tabs remain the default. Checked panes stay visible on phones, with a stacked portrait layout and compact playback. Rotation remains manual. Selecting a node highlights a verified passage. The transcript shows a timestamp beside the source and remains independently scrollable. Merged maps identify the source recording. The updated layout passed on the Samsung with all three panes in portrait and landscape and a visible embedded map in both.

- [x] **Obsidian and recording export.** Choose a saved map, reviewed transcript, or both from Recording options. Transcript has a direct Obsidian shortcut and includes verified timestamps. A combined export saves one note with both sections. The Samsung test passed for all export modes, verified timestamps in saved Markdown, and disabled unavailable choices. See the [verification procedure](../TESTING.md#obsidian-export).

## Home and Recording Library

**Status:** Implemented and merged into local main. The focused phone acceptance test passed with fictional recordings. The Home and Library layout passed a separate Samsung check at 200% and a regression run at 108% on the large-text fix branch.

- **Home.** Keep Record and the five newest recordings, regardless of folder. Put Home and Library in the bottom navigation and keep a small Select action beside Recent recordings.
- **Library.** Open to one list with folders alongside unfiled recordings. Give folders a folder icon and put them first by default. Tap a folder to open it and use Back to return to the Library. Search from the Library root matches both folder and recording names across the Library. A recording result shows its folder name when filed. Searching inside a folder starts with that folder, with an option to search the whole Library.
- **Filters and sorting.** Keep these in one compact menu. Offer All items, Folders only, and Recordings only. At the Library root, Recordings only gives a flat list of recordings from all folders. Recording filters include Map ready and No map yet. Offer Newest first by default for recordings, Oldest first, Name A–Z, and Longest first.
- **Folders.** Create folders from Library and rename or delete a folder from its row menu. Each recording can be in one optional folder. New recordings appear in the Library root. To organize several at once, use Select, mark the recordings, and choose Move to folder. Choose Unfiled to return a recording to the Library root. A move keeps each recording's audio, transcript, map, and source links together. Deleting a folder returns its recordings to the Library root. Start with a single folder level.
- **Bulk delete.** Use the small Select action on Home or Library to reveal checkboxes on recording rows. Show the selected count and a Delete action only in selection mode. Confirm the count and which recordings will be removed before deleting. Leaving Select mode clears temporary selections. Apply the existing recording-deletion rules, including handling audio and links to other recordings. If a recording cannot be removed, identify it and keep it available for retry.

Acceptance checks will cover a Library with many folders and more than five recordings, opening and backing out of a folder, matching folder and recording names, the Folders only and Recordings only filters, sort and filter together, moving recordings with saved maps, folder deletion, canceling a bulk delete, and a bulk delete with one failed item. Check both Home and Library with large Android display text.
