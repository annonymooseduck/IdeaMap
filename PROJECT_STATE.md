# IdeaMap handover

## Baseline

- [Private repository](https://github.com/annonymooseduck/IdeaMap) · Android project at the checkout root (`.`), module `app/`. Use `git rev-parse --show-toplevel` to resolve its local path. See [project instructions](AGENTS.md).
- [v0.12.0](https://github.com/annonymooseduck/IdeaMap/tree/v0.12.0) · build **60** · `com.hinz.ideamap` · Android 10+ arm64. Version source is `app/build.gradle.kts`.
- At handover, only `main` exists locally and on GitHub. Both GGUF branches were merged and removed. The tag points to `3882c03`. Latest app change [3cd9abb](https://github.com/annonymooseduck/IdeaMap/commit/3cd9abb) restricts map audio playback to grounded quotes. It was present locally in the tested APK but committed after tagging. No outstanding code edits. Use `git status -sb` to recheck.
- Last verified installation was the matching-signer debug build updated in place from 59. Both cleanup and privacy use the same linked `Downloads/Models/Qwen3-4B-Q4_K_M.gguf`. LiteRT remains selectable. No storage cleanup was performed.

## What works

Record and transcribe locally with Whisper, review repetition suggestions or optional model cleanup, prepare a redacted preview, then approve a Gemini request. Approved requests can queue offline. Saved maps support seven layouts, source excerpts, local answers and export. Batch preparation keeps approvals separate. One recording can be merged into a saved map with review and undo. See [architecture](ARCHITECTURE.md) and [test procedures](TESTING.md).

## Evidence and limits

- [Build 60](docs/V0.12.0.md) passed 237 unit tests, debug and release builds, and 16 KiB alignment for all seven packaged native libraries. The release manifest excluded the diagnostic activity. Both offline map suites passed for the audio fix. The device test used synthetic input and a linked model. Database, WAL, recording and managed model checksums matched afterward.
- On SM-S948B / Android 17, privacy started with 4,243 MiB available and took 31.75 s for five sections including load. Cleanup started with 5,820 MiB and took 2.02 s to verify, 8.04 s to load and 33.34 s to process seven sections on GPU. Peak app PSS was 3,927 MiB and minimum system availability was 2,474 MiB. No manual RAM clearing or low-memory signal.
- [Build 59 comparison](docs/GGUF_PRIVACY_59.md) ran 22 fictional tasks once per GPU engine. GGUF vs LiteRT 4B peaked at 3.83 vs 5.09 GiB PSS (24.7% lower), loaded in 8.98 vs 15.39 s and had median warm scans of 3.37 vs 3.95 s. Both found 25/25 expected entities. GGUF also hid “checklist”, LiteRT hid six extra spans. Starting RAM differed. PSS can miss GPU memory and brief peaks. PocketPal was never measured.
- `CleanupMemoryPolicy.kt` checks available RAM before loading. On SM-S948B with at least 10 GiB total, GGUF requires 3,072 MiB and LiteRT 4B requires 3,584 MiB. Elsewhere the respective defaults are 3,584 and 5,500 MiB. Android low memory blocks startup. These checks do not cap allocation. The 3,072 MiB boundary has unit coverage only.
- Early GGUF loading failed on both backends. The original error was suppressed, so the root cause is unknown. Reading the seekable provider stream directly succeeded. [Early structured scans](docs/GGUF_BENCHMARK.md) yielded strict JSON in just 1/3 cases and zero usable matches out of seven despite good direct redaction. Keep constrained generation, normalization and source validation. Review remains essential.

## Suggested next work, in priority order

1. **Measure realistic cold starts near the gate** before considering any lower threshold. Repeat on longer fictional transcripts and record misses, over-redaction, corrections, numbers and negations. Test cancellation and reload. Avoid forcing memory pressure on a personal phone.
2. **Address stale LiteRT cache.** A past storage check found about 3.84 GB app data including 2.66 GB LiteRT 4B and 0.98 GB LiteRT 1.7B, plus 2.29 GB cache dominated by a 2.27 GB XNNPACK weights file. The linked GGUF lives outside app storage. `ModelStore.remove` deletes the model directory while LiteRT uses shared `cacheDir`. Investigate model-specific cleanup that preserves other models and linked files. No deletion is authorized by this handover.
3. **Expand device coverage.** Verify the separate managed GGUF download, lost document access, GPU failure and LiteRT fallback. Test upgrade paths and 16 KiB compatibility on more devices. The full saved-session workflow was outside the build 60 synthetic run.

These are recommendations for a future task. No feature is currently in progress.
