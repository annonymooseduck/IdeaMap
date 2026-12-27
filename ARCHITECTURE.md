# Architecture

## Product flow

IdeaMap is an Android application (API 29+, arm64) for local recording and transcription, optional reviewed transcript cleanup, privacy preview, and cloud map generation. Map viewing and exports work offline. Kotlin paths below are relative to `app/src/main/java/com/hinz/ideamap/`. Start with `MainActivity.kt` and the Compose screens in `ui/`.

## Components

- `IdeaMapApp.kt` constructs the Room database, repositories, model store, Gemini settings, redaction and merge services, and performs startup recovery before background work proceeds.
- `audio/` records WAV files through a foreground service. `data/SessionRepository.kt` owns recording/session lifecycle and filesystem validation. `data/Session.kt` defines Room entities, DAOs, converters, and database version 10. Migrations are in `data/DatabaseMigrations.kt`. Schemas are checked into `app/schemas/`. After an explicit stop and successful WAV and Room finalization, the recording service publishes the saved session ID through the process-local capture state. The recording screen consumes it once and holds the naming dialog and draft in saveable UI state.
- `stt/` coordinates transcription and audio references. `WhisperEngine.kt` uses the local Whisper/sherpa-onnx runtime. Resumable progress and transcript state are persisted per session.
- `cleanup/` builds sectioned prompts, runs local cleanup, validates edits, and retains raw text. `CleanupService.kt` owns operation lifecycle. `LocalCleanupEngine.kt` and `GgufCleanupEngine.kt` implement backends. Cleanup drafts and diagnostics are kept separately from the raw transcript.
- `models/` defines the supported local model catalog, storage, integrity checks, download service and lifecycle. Model controls live in `ui/LocalModelsScreen.kt` and `ui/GgufPrivacySelector.kt`. Managed files are checked against pinned sizes and SHA-256 hashes before use. A verified linked GGUF can avoid a second stored copy.
- `redaction/` selects source text, scans and normalizes identifying spans, stores editable previews, and gates approval. `RedactionRepository.kt` owns scan/send state. Rules and exact-source matching are local. Redaction replacement mappings remain on-device. The Map tab displays the exact outgoing note separately from the local replacement key. It keeps review and confirmation in memory for the current preview revision, text and destination model. The final confirmation passes that snapshot to the existing queue approval checks.
- `queue/MapQueue.kt` persists approved work through WorkManager, rechecks the approved revision and source, and applies connectivity, retry, and daily request limits. A queued approved request may send after connectivity returns.
- `gemini/` constructs Gemini API requests and validates response contracts. `GeminiClient.kt` also has a synthetic fixture path. Production map requests use only the approved preview. `MapContract.kt` validates map structure and evidence.
- `merge/` proposes and applies changes from a separately approved recording to an existing map, keeping revisions for undo. `batch/` sequences multiple recordings while maintaining a distinct preview and approval for each.
- `render/` hosts bundled local HTML/JS map viewers, layouts, export formats, and source-audio excerpts. Rendering uses local assets. Saved maps remain available offline. The map bridge passes a selected node ID to the native source resolver. Recording detail embeds the same native map host as the full-width viewer. Source actions resolve a recording ID and matched timestamp natively, then seek recording detail's shared Audio timeline. Viewer code receives node IDs and presentation data, and recording file paths stay on the native side. The transcript verifies a unique word-for-word span before following a node. Web assets and notices are under `app/src/main/assets/mindmap/`.
- `probe/` contains debug diagnostics and opt-in synthetic GGUF workloads. Production code also depends on `probe/GgufRuntime.kt`, the privacy grammar and normalization. Only the diagnostic activity is debug-specific. Native GGUF/JNI integration is built from `app/src/main/cpp/` with CMake.

## Runtime and storage

- Room stores sessions, tests, drafts and merge revisions in `databases/ideamap.db`. WAV files live under `files/recordings/`. Managed weights use `no_backup/models/<model-id>/`. Whisper handles speech and Qwen3 4B GGUF handles cleanup and privacy. Older model-selection preferences have no effect. The persisted GGUF document URI remains in `local-models` and the linked file remains user-owned. Historical model IDs in Room still describe their original runs.
- Local models can reclaim retired model storage with confirmation. The inventory and removal target only known retired model directories, their scoped LiteRT caches, and recognized shared XNNPACK files. The action never traverses symbolic links.
- `redaction/GgufPrivacy.kt` verifies the managed GGUF first and can use an approved linked file if needed. The two supported digests differ. `app/src/main/cpp/probe.cpp` duplicates the seekable descriptor for llama.cpp. The phone supplies OpenCL. The build excludes its link stub and aligns native code for 16 KiB pages.
- Standard 4B cleanup uses 200-character chunks. Privacy uses 500-character chunks plus overlap to protect names across boundaries. GGUF uses a 2,048-token context per section and constrained JSON for names. A valid empty first result triggers one recheck for people using the same loaded session and grammar. The recheck validates every entry and adds only person names. A malformed result from either pass fails the scan. Reusing weights avoids repeated loads while fresh contexts separate prompts.

## Design decisions and invariants

1. Audio, transcripts, cleanup drafts, redaction scans, replacement keys, and saved maps are local data. Gemini receives transcript text only after the user reviews and approves the preview. Any identifying text left visible is included. Audio and the replacement key are not sent by map generation.
2. The original transcript is retained when cleanup is used. Cleanup output is validated against the source and presented for review. A completion marker alone does not establish a safe edit.
3. Redaction preview approval is revision-bound. Queueing and sending recheck the preview revision and selected source to avoid sending stale text. Each batch item requires its own approval.
4. Room schema changes require an explicit migration and exported schema update. Startup recovery marks interrupted recordings/transcriptions and reconciles queued work instead of silently discarding it.
5. Local model downloads are separate from note data. Only fully verified files become usable. Installation uses temporary files and writes the verified marker after integrity checks. GGUF linking requires persisted read access.
6. GGUF uses one native session per operation, owned by one thread and reused across sections. GPU initialization may fall back to CPU. If startup fails, the user can retry when more memory is available. Optional cleanup also allows keeping the raw transcript. Startup RAM thresholds serve as preflight guards. Build 60 lowered the SM-S948B (at least 10 GiB RAM) GGUF preflight to 3,072 MiB. See `docs/V0.12.0.md` and `docs/GGUF_PRIVACY_59.md`.
7. App backup is disabled in `AndroidManifest.xml` and backup rules. Clearing app data or uninstalling removes local app data. Network traffic is HTTPS only. The Gemini key is stored through Android Keystore-backed settings.

## Build and verification

See [testing](TESTING.md) for build, signing and device checks. Unit tests live under `app/src/test/`. Device tests under `app/src/androidTest/`. `docs/` contains milestone acceptance, feature verification, model evaluations, and phone measurements. Treat synthetic benchmark results as synthetic. They do not establish live-note privacy recall, sustained low-memory behavior, or performance on other devices.
