# IdeaMap

Speak a thought now and turn it into a structured map later.

**0.12.0** uses Qwen3 4B GGUF by default for local cleanup and privacy scans.
Existing explicit selections are preserved. In Settings → Manage local models,
link a verified Qwen3-4B-Q4_K_M.gguf from Downloads/Models or download the pinned
model once. One copy serves both tasks. LiteRT remains selectable separately for each.
Review the exact outgoing text before sharing. See [migration notes](docs/V0.12.0.md).

**0.9.11** replaces a faint disabled preview button with a clear missing-model
explanation and **Download selected privacy model** action. Installed models show
Prepare/Rebuild normally. See [verification](docs/V0.9.11_VERIFICATION.md).

**0.9.10** keeps open questions grounded in the speaker's wording. New requests ask for
explicitly unresolved passages, and local validation omits questions whose wording is
absent from the transcript. Existing questions and answers remain intact; unsupported
older questions show a review label. See [verification](docs/V0.9.10_VERIFICATION.md).

**0.9.9** derives hierarchy levels locally from validated parent links. Incorrect numeric
tiers no longer discard an otherwise valid map. Failed requests with a retained response
offer **Recover saved result locally** on the Map tab. It revalidates and saves the
existing response without a Google request or API key; unsafe trees and changed
placeholders still fail. See [verification](docs/V0.9.9_VERIFICATION.md).

**0.9.8** removes the fixed mind-map bias from Gemini recommendations and asks for
short verbatim quotes. Quote checks tolerate formatting differences while flagging
changed wording. Audio links use a second local Whisper pass for short supporting
excerpts, normally 8–16 seconds. Older notes offer **Audio → Improve audio links locally**.
Saved transcripts and maps stay intact; recommendations change on new map requests.
See [verification](docs/V0.9.8_VERIFICATION.md).

**0.9.7** adds reviewable first-name suggestions from full person names already
detected by the privacy scan. Choose Hide or Keep visible. Privacy scans default
to Qwen3 4B independently of optional cleanup. Qwen3.5 2B is retired.

The completion audit passed 198 unit tests, both offline browser suites and nine
executed phone checks (one opt-in diagnostic skipped). See
[verification](docs/V0.9.7_VERIFICATION.md) and [manual acceptance](PHONE_TEST_CHECKLIST.md).
Open a saved map and use **More → Add recording** to merge one reviewed transcript.
Review both outgoing sections before sending, then select which proposed changes to apply.
The map keeps source audio links and supports **Undo latest merge** in the same menu.
**Batch maps** on the recordings screen prepares multiple recordings locally, one at a time,
and shows each recording’s progress. Review each privacy preview before queuing its own map.
Adding multiple recordings to the same map remains a later step.

**0.9.4** asks Gemini to choose meaningful branch depth, grouping related ideas
and using sub-branches for details, tasks or decisions without inventing categories.
This applies to newly generated maps; saved maps stay unchanged.

**0.9.3** verifies saving all four export formats through Android’s file picker and
reopening their contents. Mermaid filenames now retain `.mmd` without an added
`.txt`. Local question answers and resolved status passed the phone persistence
and Markdown-export checks. See [verification](docs/V0.9.3_VERIFICATION.md).

**0.9.1** adds **Rename** on the recordings list and recording screen. Names stay
local and can be cleared to restore the date label. Local name scans retry malformed
output with a stricter JSON prompt, then smaller overlapping sections; unverifiable
output still blocks the preview. These retries never contact Google.

0.9.0 added local audio links, exports and open-question answers. In a saved map,
tap a node then **Play source section** when a unique transcript match is available.
Existing recordings can build timing from **Audio → Build audio links locally**;
this does not replace saved transcripts or maps. Since 0.9.8, timing can use short local windows rather than the original 20–25-second
speech sections. It remains approximate, not word-level timing. New transcriptions
build this finer index automatically after saving the original transcript.

**More → Export map** offers restored JSON, Markdown (including local answers),
Mermaid and a PNG of the visible map view. Choose the destination with Android's
file picker. Exports contain restored names but no audio or replacement key.
**More → Open questions** saves answers and resolved status on this phone; it does
not modify the map or make an API request. Deleting the map removes these answers.

The simplified navigation from 0.8.2 remains: recordings have Audio, Transcript and Map tabs;
model/API configuration lives in Settings; optional cleanup experiments and debug reports
are collapsed under Advanced tools on the Transcript tab. Saved maps open directly from
the Map tab. View preferences and all seven offline layouts remain available.
Notes with no repetition suggestions offer Save unchanged transcript so they can
continue to redaction without model cleanup. Reviewed drafts appear immediately when a recording is reopened. Pattern matching
hides contacts and numbers, then the selected on-device model scans names, places
and organisations. Review the highlighted outgoing text, hide any additional phrase,
and explicitly approve the queued request. The replacement key stays local; cached maps restore
identifiers only for viewing. Models remain downloaded separately from app updates.

## Current milestone

Milestones 1 and 2 passed the owner's phone checklist on Samsung S26 Ultra / Android 17.
Reported benchmark: two minutes of audio transcribed in six seconds, about 900 MB
highest sampled app memory, no coarse battery-percentage change. Whisper base int8
remains the selected default. These are one reported run, not separate one/five-minute measurements.

Milestone 3 passed the owner's full checklist on 0.3.0 with the default gemini-3.5-flash-lite. Milestone 4 passed phone acceptance on 0.4.3. Milestone 5 reviewed repetition removal/keeping/saving/restart checks passed on 0.5.13. Model cleanup remains optional with known quality limits. Milestones 6 and 7 passed phone acceptance; see [the roadmap](docs/ROADMAP.md) for current scope. Open **Settings → API settings & test lab**, enter your own key, save settings, choose a fictional example, review its text,
and tap **Send fictional text to Google once**. A validated JSON result is saved and
displayed as text. Tap **Open mind map · offline** to view its cached hierarchy.

## Privacy and requests

INTERNET is used for explicitly requested model downloads and Gemini requests.
The synthetic test lab still accepts only built-in fictional fixtures. Recording
requests use a separate typed approved-preview boundary, with no audio, raw transcript
field or replacement key in the request. Preparing and editing a preview is local.
Every send checks the saved preview revision, displayed text and current selected
transcript before claiming the session durably. Approved recordings can queue offline. DNS failures and HTTP 429/5xx may retry up to
three total attempts, with spacing and a configurable daily limit. Uncertain/interrupted
delivery requires fresh review. Cancelling the confirmation sends nothing.

Redaction is fallible, including indirect identifiers and names split across sections.
Manual preview review is mandatory; it cannot be disabled. Extra phrases can be hidden
before approval. Changes invalidate approval. Local model failures block sending until
a new scan succeeds. Existing placeholders are reserved to avoid accidental restoration.

Gemini requests go only to https://generativelanguage.googleapis.com over TLS. Separately, explicit model downloads use pinned Hugging Face URLs and HTTPS CDN redirects, without notes, transcripts or API keys. API keys go
in the x-goog-api-key header, never the URL, result database or logs. No HTTP logging,
analytics or redirects are enabled. HTTP-client retries are disabled; the approved recording queue owns its bounded retry policy. Each saved test has
one durable READY -> SENDING claim. Success, invalid output, failure and interrupted
delivery are terminal; create a new test explicitly if another request is wanted.
Reopening results is offline. A timeout/process death can leave delivery uncertain;
reopening marks the attempt INTERRUPTED without resending. This is at-most-one
client HTTP exchange per test, not a promise of server-side exactly-once execution.
Recording queues, backoff and daily limits are implemented; the one-send rule above applies to synthetic tests.

The API key is encrypted with AES-256-GCM using Android Keystore; only ciphertext
is saved in app-private preferences. The key edit field is masked, excluded from
saved UI state, and cleared after saving; screenshots are blocked only while an unsaved key is present in the settings editor; map screenshots are allowed.
Remove key deletes its saved ciphertext. If the key becomes unreadable, remove and
re-enter it. Android Keystore is used directly instead of the proposal's suggested
EncryptedSharedPreferences library. All app data remains excluded from cloud and
device-transfer backups. Uninstalling or clearing data deletes notes and settings.

The default model is `gemini-3.5-flash-lite`, configurable by model ID. Google's
[pricing](https://ai.google.dev/gemini-api/docs/pricing) lists free-tier access as of
26 October 2026, subject to account/project availability and limits. No fixed daily
quota is assumed. A billing-enabled project may incur charges; the app does not
enable billing. Review [Google's terms](https://ai.google.dev/gemini-api/terms) for
your project; this milestone sends only fictional samples.

## Validation and storage

Structured JSON output is requested, then validated locally: types and bounds,
unique IDs, one tier-0 root, existing parents, acyclic tree, consistent tiers,
valid cross-link/gap references, supported layouts and confidence values.
Source quotes absent from the exact input are visibly flagged. Structural failures
are marked INVALID, retaining the rejected map text for inspection.

Room migration 2 -> 3 adds a separate synthetic_tests table without changing
recordings or transcripts. Each test stores fixture ID, input, model, state and
result/warnings/error. It has no recording/session foreign key. Tests can be deleted
from the list with confirmation except while sending. Saved models belong to each
test; changing settings affects newly created tests.

## Record and transcribe

Record, stop, open the note and tap Transcribe. Whisper base multilingual int8 is
downloaded once from **Local models** and then works offline. The first upgrade from a bundled-model version needs one download; subsequent app updates reuse it. PCM16 mono WAV capture requests 16 kHz and falls back
to 48/44.1 kHz. A foreground microphone service writes incrementally; recovery
repairs complete samples after interruption and never restarts capture automatically.

STT reads bounded sections (at most 25 seconds), preferring quiet boundaries. It
atomically saves raw text and its audio-frame cursor after each section. Stop waits
for the current decode; Resume continues from the last saved section. An unfinished
section is repeated after process death. The engine is released after the job;
recording and transcription cannot run together. Later local cleanup also stays
sequential. Reported processing time, sampled PSS and battery percentages are approximate.

## Build and install

A security-patched JDK 21 (Temurin 21.0.13.1+2 or a later vendor-confirmed fixed build), Python 3.11+, Android SDK Platform 36, Build Tools 35.0.0, Platform Tools, NDK 27.2.12479018 and CMake 3.22.1.
Set your SDK in untracked local.properties, or open the project in Android Studio.

```powershell
$env:JAVA_HOME = 'C:\Path\To\jdk-21'
python tools/fetch_stt.py
python tools/fetch_gguf_deps.py
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Install over the existing app using the same signing key; do not uninstall to update.
Pinned Gradle 8.13, AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2025.12.00, Room 2.8.5,
Retrofit 2.11.0 and OkHttp 4.12.0. Minimum API 29, compile/target 36, arm64-v8a only.
The build scripts fetch the sherpa runtime AAR and pinned GGUF native sources. ModelCatalog pins phone downloads by revision, size and SHA-256; model weights are excluded from the APK. LiteRT-LM 0.18.1 remains available for both tasks. Its Kotlin 2.4 stdlib metadata requires kotlin-metadata-jvm 2.4.0 on the Room annotation processor classpath. No API key is
required to build. Host network tests use a local mock server and fake keys.

`./gradlew connectedDebugAndroidTest` runs Room migration and isolated Keystore tests
on a connected arm64 device. Device tests are compiled; execution requires a phone.
Live Gemini access and device UI acceptance remain the owner's phone tests.

[Phone checklist](PHONE_TEST_CHECKLIST.md) · [Verification](docs/V0.5.3_VERIFICATION.md)
· [Roadmap](docs/ROADMAP.md) · [Original architecture](docs/VOICE_TO_MAP_PLAN.md)
· [Third-party notices](THIRD_PARTY_NOTICES.md).

## Laptop storage and sharing

Keep only the latest APK and phone guide in chat outputs. Delete superseded APKs,
scratch downloads/logs and rebuildable app/build after verification and Git push.
Keep source, one model/runtime copy, SDK, useful Gradle caches and the original
debug signing key. Git tracks source/tests/schemas/docs, excluding recordings,
keys, binaries and machine-local paths. Share the private repository by inviting
collaborators. Never commit a personal Gemini key or bake it into a shared APK.

## Offline map viewer (Milestone 4)

The saved validated JSON is converted locally to Markdown and transformed/rendered
by bundled markmap-lib/view 0.18.12 and D3 7.9.0. No renderer assets are downloaded
on the phone. Fit, Expand all and Collapse controls work without a Gemini call.
Tap a label for detail/source quote; tap its circle or the branch button to fold it.
Pinch/drag navigates the SVG. Cross-links are listed with confidence in node details;
summary and open questions are available below. Milestone 8 adds cached alternative views (see below).

The viewer takes only one saved test, revalidates it and has no Gemini client.
It does not modify the cached JSON or database schema. Back/reopen/rotation can reset
pan, zoom and expansion; saved map content remains unchanged. Rejected JSON stays in
the text view and cannot be rendered. Existing 0.3.0 successful results work as-is.

WebView serves explicitly allowlisted bundled assets through a synthetic HTTPS origin, returning
403 for everything else. Network loads, file/content access, storage, mixed content,
popups and navigation are blocked. A bounded, write-only JavaScript/native interface saves display preferences for known node IDs; it cannot send requests or change map/source data. The
page's CSP disallows network connections, images and external scripts. Model labels
become literal Markdown text, and details/quotes use textContent, never model HTML.
Bundled Markdown plugins are disabled. Runtime JSON passes as Base64, not HTML.

Renderer sources/licenses are tracked; tools/markmap-vendor.json pins archive
integrity and bundle hashes. `python tools/fetch_markmap.py` restores exact copies.
Optional browser regression: install Playwright in a temporary tools directory, set
NODE_PATH to its node_modules, and run `node tools/test_mindmap.cjs`. It uses installed
Edge headlessly, or IDEAMAP_TEST_BROWSER for another Chromium executable. No browser
download is required. Set IDEAMAP_SCREENSHOTS_DIR to capture test screenshots.

## Version 0.4.3: native map host

The map opens in a private Android activity with a native Back button, loading/error
status, Reload and saved-JSON fallback. This replaces the Compose AndroidView host
after a phone report of a completely blank screen. The renderer itself remains
bundled markmap, and the rest of the application remains Compose. No recording,
database, model, API or privacy architecture changes are involved.

The native host loads a selected cached synthetic test or approved recording map. It polls the local
page's readiness without a JavaScript bridge, reports a fixed error code on failure
or a 20-second timeout, and destroys WebView on exit/reload. Back and JSON do not depend
on renderer JavaScript. There is no extra Gemini call. Screenshots are allowed here.

Android host tests are in MindMapActivityTest: ready state, native controls, screenshot
flag, cached JSON fallback, reload/recreation and missing-data errors. Run with a
connected device; they are not substitutes for the owner's physical phone retest.

## Local models and cleanup (Milestone 5)

Open Local models, download Whisper base (161 MB) and the default cleanup candidate,
Qwen3 1.7B INT4 (977 MB). Qwen3 4B mixed INT4 (2,659 MB) is an optional larger
candidate, not a recommended default until phone comparison. Pick the model there.
Downloads are explicit foreground-service GET requests, cancellable with progress.
The client has no access to note repositories or Gemini credentials. HTTPS redirects
support Hugging Face's CDN; there are no uploads. Model files go to noBackupFilesDir,
remain across app updates and are removed by uninstall/clear data or Remove model.
The model-management screen can remove incomplete downloads too. Full verified files
are reused on retry; an interrupted partial file restarts rather than resuming bytes.
Disk space is checked; SHA-256 and exact size must match before atomic installation.
Models are checked again before use. Failed/interrupted downloads cannot be loaded.

After transcription completes, open the recording and choose Clean transcript locally.
Cleanup uses the selected GPU preference (CPU fallback) through one engine owner thread, separately from STT/recording.
Short text chunks bound context (500 characters for 1.7B, 200 for 4B); each completed
draft section is saved in Room v4's new cleanup table. Raw transcript/audio are never
overwritten. A new run starts from raw text. Interrupted work is marked on startup,
with its draft retained. Use raw transcript explicitly selects the original, retaining
any cleanup draft for comparison. Only the separate redaction and approval flow can send recording text to Gemini.

Thinking is disabled, output is capped, and a completion marker plus conservative
word-order, number/negation and length checks reject obvious rewrites/truncation.
These checks do not prove meaning preservation: compare output against raw text.
Initialization, cancellation, timeout or memory failures retain the original. Stop is
honoured after initialization; generation requests cancellation at 120 seconds per
chunk and waits for native completion before freeing memory. This is not a hard
process-kill deadline. Engine and conversation resources are closed before another
processing stage becomes available. The UI reports elapsed time, sampled PSS and
coarse battery change; available-memory thresholds are conservative starting guards,
not measured peak requirements (2,500 MiB / 5,500 MiB).

Runtime API: https://ai.google.dev/edge/litert-lm/android
Model provenance: https://huggingface.co/litert-community/Qwen3-1.7B and
https://huggingface.co/litert-community/Qwen3-4B (Apache 2.0).
Milestone 6 is implemented in 0.6.0; stop for phone acceptance before Milestone 7.

## Cleanup rejection recovery (0.5.1)

A rejected section retains its original text and processing continues. The result
is marked REVIEW, with word counts/reasons and an expandable local preview of the
first rejected response (up to 4,000 characters). Rejected text is never used as
cleaned text. Room migration 4→5 adds nullable reviewNotes/rejectedPreview fields.
The prompt includes short examples and allows unchanged text. Filler/repetition-only
reductions can exceed 50%; substantive heavy deletions, additions, reordered words,
number/negation changes and incomplete responses remain rejected. Runtime errors
and cancellation still stop the job. Exact output from the reported 24-second failure
was unavailable, so the changed prompt still requires phone testing.

## Unchanged cleanup responses (0.5.2)

The one-minute phone test on 0.5.1 completed two sections in 22 seconds, with
2,352 MB highest sampled app memory and battery 96%→96% (coarse). Both responses
were rejected for a missing end marker; counts were 96→96 and 40→40 words.
Screenshots showed the first response echoing the transcript inside quotation marks.
Word-count equality alone is insufficient, so 0.5.2 checks the entire ordered token
sequence. If it matches exactly after case/apostrophe normalization, it keeps the
original section byte-for-byte instead of using model formatting. This safe no-edit
path does not require a marker. Changed markerless text still falls back with review.
When all sections remain unchanged, the exact complete raw transcript is retained,
and the UI says no edits were returned. Models and database schema are unchanged.
The 24-second note passed on 0.5.1; 0.5.2 one-minute retest is still pending.

## Copyable diagnostics and quoted responses (0.5.3)

Each recording's Local cleanup panel has Copy debug report. It copies the full raw
transcript, cleanup input/result, all saved warnings/rejected output, states, models,
elapsed time, sampled PSS, battery figures, app version and device/Android version.
It excludes audio bytes, private file paths and Gemini settings/keys. Copying is an
explicit user action; the app sends nothing. Clipboard content is marked sensitive
to suppress Android's content preview. Reports over 100,000 UTF-16 units are split
at safe Unicode boundaries into numbered clipboard parts; paste each before the next.
There is no silent text truncation. Older runs still contain only the first saved
rejected preview (previously capped at 4,000 characters); new runs retain all rejected
sections in the existing local diagnostic field, without a schema change.

Screenshots of the longer recording showed JSON-string escapes such as literal
backslash-n being counted as words. The validator now decodes exactly one complete,
valid JSON string before checking content. Plain text escapes are untouched; malformed
or extra trailing JSON is not normalized. An end marker can be inside the JSON string
or directly after it. Changed output still needs the marker and all existing content
checks; this does not assume every flagged section is only a formatting issue.
No raw screenshot transcript or screenshots are committed. Phone quality tests remain
pending; a full pasted report makes further diagnosis possible without screenshots.


### 0.5.4 cleanup boundary update

Cleanup sections prefer sentence and paragraph boundaries within the existing size
budget, falling back to word boundaries for long sentences. Joining input sections
still reproduces every original character. Without a completion marker, only reduced
adjacent runs of yeah/um/uh/erm/er are accepted, with at least one copy retained and
every other word/run unchanged. Numbers, negation, distinct-word loss and reordering
still fail validation. No model, backend, database or privacy changes.
See [0.5.4 verification](docs/V0.5.4_VERIFICATION.md); phone quality testing is pending.


### 0.5.5 cleanup prompt and formatting experiment

Send plain transcript text instead of a JSON string. The revised prompt demonstrates
single-word and phrase repetition removal, preservation of emphasis/grammar, and
retention of unfinished thoughts. This is a prompt experiment, not demonstrated
model-quality improvement; on-phone inference comparison remains required.
All validators remain unchanged. Section assembly restores original edge whitespace
and concatenates sections without inventing paragraph breaks. Existing saved results
are unchanged until cleanup is rerun. See [verification](docs/V0.5.5_VERIFICATION.md).


### 0.5.6 synthetic cleanup diagnostics

Local cleanup includes Run synthetic cleanup test and Copy synthetic test report.
Four fixed fixtures exercise word/phrase edits and preservation controls using the
selected downloaded model and the same prompt, sampler and generation path as normal
cleanup. Exact response text is saved before normalization/validation, with callback
fragments, marker presence, validated result, elapsed time and sampled app memory.
Reports persist atomically under noBackupFilesDir, separately from Room sessions.
No session text is read or overwritten by a synthetic run. Stop and the existing
foreground service/busy guards apply. A new run replaces the previous test report.
Model quality is still unverified; see [verification](docs/V0.5.6_VERIFICATION.md).


### 0.5.7 GPU cleanup and verified disfluency edits

Cleanup prefers GPU; Local models offers a CPU toggle. Failed GPU initialization
closes the attempted engine and falls back to CPU. Generation failures retain the
normal error/raw-text behavior; CPU can be selected explicitly for retry. Existing
model downloads are reused, and STT remains CPU. Reports persist the initialized
backend and fallback note in Room schema 6, with CPU retained for historical rows.
Missing end markers no longer reject edits proven to remove only hesitation tokens
or additional adjacent copies of retained phrases up to six words. Numbers/negations,
selected meaningful repetitions and distinct content remain protected. This is still
a review aid, not a guarantee of semantic equivalence. See
[verification](docs/V0.5.7_VERIFICATION.md) for tests and pending phone benchmarks.


### 0.5.8 controlled cleanup length experiment

Synthetic suite length-position-v1 compares word/phrase repetitions alone and at
either end of an identical longer paragraph, plus two preservation controls (eight
cases). Each input is sent as one section; long inputs fit the 500-character budget.
Reports include exact input length and reference comparisons ignoring whitespace/case.
References are used only after generation, never in the request. Normal cleanup,
prompt, GPU setting, validation and model files are unchanged. Phone results are
pending; see [verification](docs/V0.5.8_VERIFICATION.md).


### 0.5.9 optional sentence cleanup trial

Local models offers Sentence-by-sentence cleanup trial, off by default. It processes
punctuation-delimited sentences separately, retaining original spacing and limiting
long/unpunctuated sections to 200 characters. It is a heuristic (abbreviations may
split), not a sentence parser. Prompt, model, GPU preference and validation are
unchanged; synthetic cases still bypass chunking. Room 7 stores sectionMode for each
run; existing results migrate to Standard. A retry replaces the saved draft, so copy
the baseline report first. See [verification](docs/V0.5.9_VERIFICATION.md).

## Milestone 6 limits and terms

Room v8 adds a redactions table with a local replacement key, source snapshot,
preview revision, persistent send-attempt timestamp and cached redacted result.
Both local scan and unknown-delivery interruptions recover explicitly on reopening.
A local name scan uses the existing selected Qwen model, GPU preference and CPU
fallback, sequentially after STT/cleanup. Notes are limited to 20,000 characters;
NER uses bounded 500-character sections. The model can miss names or over-redact.
Regex covers literal email addresses, URLs, UK postcodes, phone/card-like digit runs
and long numbers; spoken forms such as “at example dot org” need manual review.
Do not interpret completion as proof that all private information was found.

Google terms were checked 2026-11-04: https://ai.google.dev/gemini-api/terms .
They describe professional/business API use, distinguish paid/unpaid usage and include UK/EEA/Swiss data-use provisions;
they also state paid-service requirements when making API clients available to
users there. Review the terms for your account/use before sharing the app.
No billing settings are changed by IdeaMap. No quota or free allowance is assumed.
REST structured-output documentation: https://ai.google.dev/gemini-api/docs/structured-output .
The existing responseJsonSchema transport and local MapContract validation are retained.

0.6.5: manual phrase hiding can be removed individually. Saving a reviewed transcript invalidates its unsent preview. Failed/interrupted real-note sends may be explicitly reopened for fresh approval; the previous request may have consumed quota. No automatic retries or queues. Successful maps stay cached.

## Milestone 7 queue

Approved real-note maps use WorkManager 2.11.1 with a network constraint. The persisted redaction revision holds the approved text and model; work input contains only session/revision IDs. App startup reconciles queued rows after interrupted scheduling. No Room schema change is needed.

Queue attempts are serialized, at least 60 seconds apart, with a phone-local daily counter (default 20, configurable 1–500). This counts queue attempts including failures, not synthetic tests or other clients using the API key. Reservations are committed before sending; a crash may overcount. Limits are not estimates of Google quota. Day changes follow phone-local calendar date; changing the device clock can affect the local limit.

DNS lookup failures and explicit HTTP 429/5xx responses retry with backoff, at most 3 attempts per approved revision. Numeric Retry-After is honoured up to 24 hours; WorkManager scheduling can be later. Unknown-delivery interruptions, timeouts and invalid results require manual review. Waiting notes can be cancelled; an in-flight request may already be delivered. Successful results remain cached. Android force-stop suppresses background jobs until reopening. Batch short notes remains optional and deferred pending combined preview design.

New settings default to gemini-3.1-flash-lite; existing model preferences are not overwritten.

## Milestone 8: cached layouts (0.8.0)

Saved synthetic and approved recording maps support Mind map, Outline, Mermaid Flowchart, Mermaid Graph, Pros/cons grouping, Sequence (saved JSON order), and Custom tiers. Suggested selects the cached suggested_layout. Nothing calls Gemini: the renderer receives cached restored text. Graphs show parent links and explicit cross-links with confidence; hierarchy arrows are not a claim of chronology or causality.

Pros/cons begins unassigned/context; select each idea's group locally. Custom tiers supports 1–8 editable names and manual assignments (initial columns follow cached depth). Sequence shows cached node order and does not infer dates. Display state persists per saved recording/test, survives Reload/reopen and never overwrites JSON. User-defined semantic tiers cannot be inferred from the existing schema without inventing a classification; use manual local assignments.

Mermaid 12.3.0 is bundled with license, pinned npm archive integrity and SHA256. Strict mode, non-HTML labels and app-owned IDs/grammar; literal label text is assigned using textContent. No model-supplied Mermaid source, click directives, URLs or init blocks run. The new view-preference bridge accepts at most 32,000 characters, validates layouts/labels/known node IDs and drops unknown fields. It has only one annotated save method, writing a fixed private preferences key. Page navigation, frames, network and external resources remain blocked. No new Room schema, model or Android permissions.

Browser regression commands: node tools/test_mindmap.cjs and node tools/test_layouts.cjs (Playwright via NODE_PATH, installed Edge). Tests cover seven views offline, deep tree and fold controls, hostile HTML/IDs/Unicode, literal diagram labels, source details, grouping/state reload, suggestion, portrait/short landscape, zero external requests. Native bridge persistence still requires phone acceptance.
