# IdeaMap changelog

Selected changes and verification notes, newest first.

## Unreleased

- Recording options offers **Export…** for the map, reviewed transcript, or both. Export transcripts with verified timestamps to an Obsidian vault folder from either the menu or the Transcript tab. The combined export saves one note with separate map and transcript sections. Map export formats are available under Recording options.

- Transcript playback follows individual sentences where local audio checks verify their timing. Other parts of the recording keep passage following. Older recordings can check for sentence timing through the Audio tab.

- Home keeps the full IdeaMap title when header actions wrap. At larger text sizes, Library queries, folder names and recording titles can wrap. Bulk delete shows a scroll hint when its confirmation content exceeds the available space.

- Transcript follows recorded audio. It scrolls to and highlights the timed passage during playback and after seeking. Scrolling manually pauses the movement, and Resume following audio returns to the playing passage.

- Transcript gives the text more vertical space. Map selection still scrolls to and highlights the source, with the time beside the passage. Advanced tools opens from the bottom of the transcript.

- Switching away from Map releases the embedded viewer's focus before applying the pane layout. In a split, Map type and Full-width map share a row, and selected-node notes scroll separately. The map fits the smaller canvas automatically. The redundant Suggested control has been removed from the viewer.
- After the transcript has a saved selection, repetition review and local cleanup move under Advanced tools. The saved draft and Continue to map stay available.

- Home and Library have bottom navigation. Recording detail lets you check which panes to show. On phones, all three can stay open with a compact audio player. On narrower screens the map and transcript stack, and turning the phone manually puts them side by side when there is room. The embedded map fits itself again if its saved position would leave the pane blank.

- Home shows the five newest recordings and opens a dedicated Library. Find folders and recordings by name, filter and sort the list, and move recordings into folders. Use Select on Home or Library to delete several recordings with one confirmation. Deleting a folder returns its recordings to the Library root.

- Recording detail offers adaptive split layouts for Map, Transcript, and Audio. Selecting a map node highlights its verified transcript passage. Show in Audio jumps the shared recording timeline to the matching passage, including sources from merged recordings.
- The saved-map viewer uses Midnight & Ice with a responsive tree. Transcript adds timestamps where audio links support them and keeps review tools at the top. The naming prompt focuses the field and offers Skip. Privacy review keeps approval next to the independently scrolling outgoing note.

- Privacy review separates the exact outgoing note, controls for hiding more text, and approval. The local replacement key stays collapsed until opened. Changes to the preview or destination model require a fresh review.

- Play source section now opens a player beneath the map. Seek within the matched excerpt, pause, or replay while keeping the selected map node in view.

- Recording detail gives the original transcript and the saved selection their own sections, with Continue to map next to the selected draft. The Map tab puts the next action up front, including Open map for saved maps.

- Stopping a recording opens a naming prompt after the audio saves. Dismiss it to keep the default title, or rename the recording later from Recording options.

- Midnight & Ice gives the app a navy palette with an ice-blue Record button, a live recording timer, and compact recording rows. Recording detail groups Rename and Delete in a menu and simplifies audio controls.

- Whisper and Qwen3 4B GGUF are the two available local models. GGUF handles both cleanup and privacy scans. Local models shows downloaded storage and can remove leftover model files and recognized caches from older versions after confirmation.

- GGUF privacy scanning rechecks a section once for people when its first result
  is a valid empty list. Other sections keep their first-pass results.

- Show **Play source section** only when an audio match exists and the quote is
  grounded in the source transcript or a verified merged recording. Both offline
  map suites passed. [Audio fix](https://github.com/annonymooseduck/IdeaMap/commit/3cd9abb)

## v0.12.0

- Qwen3 4B GGUF is the default for cleanup and privacy scanning. Existing supported
  model choices are preserved. Use one verified download or link an existing file.
  LiteRT remains available for either task.
- GGUF reuses one loaded model across transcript sections. On SM-S948B phones with
  at least 10 GiB total RAM, startup now checks for 3,072 MiB available for GGUF.
  The updated cutoff passed unit tests. A real startup at that exact amount remains
  unverified. [Migration and phone verification](docs/V0.12.0.md)
- The earlier experimental build 59 added opt-in GGUF privacy scans and measured
  a 24.7% reduction in sampled peak app memory against LiteRT 4B on the same phone.
  [Build 59 benchmark](docs/GGUF_PRIVACY_59.md)

## v0.11.0

- Added **Batch maps** to prepare multiple recordings locally, one at a time. Each
  recording has its own progress and privacy approval before it queues for a map.
  [Batch workflow](docs/ROADMAP.md#incremental-maps)

## v0.10.0

- Added one-recording merges in saved maps, with a review of the outgoing map
  context and follow-up note. The map keeps source audio links and supports
  **Undo latest merge**. [Merge workflow](docs/ROADMAP.md#incremental-maps)

## v0.9

| Version | Changes |
| --- | --- |
| 0.9.11 | Explained missing privacy models and added a download action. [Verification](docs/V0.9.11_VERIFICATION.md) |
| 0.9.10 | Grounded new open questions in the speaker's wording and flagged unsupported legacy suggestions. [Verification](docs/V0.9.10_VERIFICATION.md) |
| 0.9.9 | Derived hierarchy levels from parent links and added local recovery of retained responses. [Verification](docs/V0.9.9_VERIFICATION.md) |
| 0.9.8 | Improved recommended layouts and shortened source-audio excerpts through a second local timing pass. [Verification](docs/V0.9.8_VERIFICATION.md) |
| 0.9.7 | Added reviewable first-name redaction suggestions and retired the Qwen3.5 2B trial. [Verification](docs/V0.9.7_VERIFICATION.md) |
| 0.9.6 | Separated the model choices for cleanup and privacy scans. Privacy scanning defaulted to Qwen3 4B. |
| 0.9.5 | Added an optional Qwen3.5 2B local model trial. |
| 0.9.4 | Asked Gemini to group related details using meaningful sub-branches. [Verification](docs/V0.9.4_VERIFICATION.md) |
| 0.9.3 | Verified all four export formats, preserved the Mermaid extension, and checked persistence and Markdown export of local answers. [Verification](docs/V0.9.3_VERIFICATION.md) |
| 0.9.2 | Protected audio markers and exposed comparisons for saved cleanup drafts. [Verification](docs/V0.9.2_VERIFICATION.md) |
| 0.9.1 | Added editable recording names and bounded retries for malformed local name scans. [Verification](docs/V0.9.1_VERIFICATION.md) |
| 0.9.0 | Added source-audio links, map export, and locally saved answers to open questions. [Verification](docs/V0.9.0_VERIFICATION.md) |

## v0.8

- Added seven offline layouts and saved view preferences. v0.8.2 reorganized
  recordings into **Audio**, **Transcript**, and **Map** tabs and moved model
  and API settings into **Settings**.
  [Layout verification](docs/V0.8.0_VERIFICATION.md) · [Navigation verification](docs/V0.8.2_VERIFICATION.md)

## v0.7

- Added offline queues for approved maps, bounded retries, a configurable
  daily limit, and cancellation. [Phone acceptance](docs/MILESTONE_7_ACCEPTANCE.md)

## v0.6

- Added on-device regex and model-assisted redaction, editable privacy previews,
  explicit approval, and local restoration of redacted identifiers.
  [Phone acceptance](docs/MILESTONE_6_ACCEPTANCE.md)

## v0.5

- Added local transcript cleanup with review and original-text retention. Follow-up
  builds improved section boundaries, accepted verified hesitation edits, added
  GPU cleanup and diagnostics, and introduced a reviewed repetition workflow.

| Version | Changes |
| --- | --- |
| 0.5.13 | Verified the reviewed repetition workflow on the phone. [Verification](docs/V0.5.13_VERIFICATION.md) |
| 0.5.9 | Added an optional sentence-by-sentence cleanup trial. [Verification](docs/V0.5.9_VERIFICATION.md) |
| 0.5.8 | Added synthetic tests for cleanup length and repetition placement. [Verification](docs/V0.5.8_VERIFICATION.md) |
| 0.5.7 | Added GPU cleanup with CPU fallback and validation for limited disfluency edits. [Verification](docs/V0.5.7_VERIFICATION.md) |
| 0.5.6 | Added synthetic cleanup reports. [Verification](docs/V0.5.6_VERIFICATION.md) |
| 0.5.5 | Updated the cleanup prompt and preserved original spacing at section edges. [Verification](docs/V0.5.5_VERIFICATION.md) |
| 0.5.4 | Preferred sentence or paragraph boundaries when sectioning transcripts. [Verification](docs/V0.5.4_VERIFICATION.md) |
| 0.5.3 | Added copyable diagnostics and normalized quoted model responses for validation. [Verification](docs/V0.5.3_VERIFICATION.md) |
| 0.5.2 | Preserved the exact original text when the model returned no substantive edits. [Verification](docs/V0.5.2_VERIFICATION.md) |
| 0.5.1 | Improved recovery after validation rejected a cleanup draft. [Verification](docs/V0.5.1_VERIFICATION.md) |

## v0.1 to v0.4

- Added recording, playback, and recovery in v0.1, then offline Whisper
  transcription in v0.2. [Roadmap](docs/ROADMAP.md#milestones)
- v0.3 added the Gemini settings and fictional-text test lab with local response
  validation. [Verification](docs/V0.3.0_VERIFICATION.md)
- v0.4 added offline map viewing, including a native map host and blank-screen
  recovery in v0.4.3. [Verification](docs/V0.4.3_VERIFICATION.md)
