# IdeaMap handover

## Baseline

- [Private repository](https://github.com/annonymooseduck/IdeaMap) · Android project at the checkout root (`.`), module `app/`. Use `git rev-parse --show-toplevel` to resolve its local path. See [project instructions](AGENTS.md).
- [v0.12.0](https://github.com/annonymooseduck/IdeaMap/tree/v0.12.0) · build **60** · `com.hinz.ideamap` · Android 10+ arm64. Version source is `app/build.gradle.kts`.
- Feature branch `gguf-empty-privacy-retry` adds the people-only recheck after a valid empty GGUF result. It is based on `main` at `884efb1`. The `v0.12.0` tag points to `3882c03`. The earlier [audio fix](https://github.com/annonymooseduck/IdeaMap/commit/3cd9abb) remains on `main` under Unreleased.
- The GGUF-only debug APK from `ebb7ce8` was installed in place on SM-S948B as build 60 with a matching signer. The linked `Downloads/Models/Qwen3-4B-Q4_K_M.gguf` remains available for cleanup and privacy.
- Local models offers Whisper and Qwen3 4B GGUF. Existing cleanup and privacy choices resolve to GGUF without changing its document grant. Older downloads and recognized caches can be removed with one confirmed action when present.

## What works

Record and transcribe locally with Whisper, review repetition suggestions or optional model cleanup, prepare a redacted preview, then approve a Gemini request. Approved requests can queue offline. Saved maps support seven layouts, source excerpts, local answers and export. Batch preparation keeps approvals separate. One recording can be merged into a saved map with review and undo. See [architecture](ARCHITECTURE.md) and [test procedures](TESTING.md).

## Evidence and limits

- The GGUF-only branch passed debug lint, both debug APK builds, and 237 of 238 discovered unit tests. Windows skipped the symbolic-link fixture. The app APK contains Whisper and GGUF libraries and no LiteRT code or library. All six native libraries passed 16 KiB alignment. The in-place update and the fictional GGUF device smoke test passed. Database, WAL, recordings, managed models, model settings and linked file identity matched before launch and after the test.
- On the GGUF-only build, the privacy workload started with 3,305 MiB available, 233 MiB above the 3,072 MiB gate, and completed five sections in 35.02 s including verification and load. Cleanup started with 5,035 MiB available, verified the GGUF in 2.14 s, loaded it in 8.78 s and processed seven sections on GPU in 34.41 s. The combined run peaked at 3,893 MiB sampled app PSS and reached 710 MiB minimum available RAM. Android reported no low-memory signal. The fictional outputs kept the expected names, place, count and negated count.
- Near-gate privacy startup on SM-S948B / Android 17, build 60: one cold Qwen3 4B GGUF session loaded with 3,351 MiB available, 279 MiB above the 3,072 MiB gate. Startup took 10.96 s including verification, with 8.71 s for model load. An earlier preflight at 2,656 MiB blocked loading. No manual RAM clearing or artificial memory pressure was used.
- During the admitted privacy run, sampled peak app PSS was 3,852 MiB, minimum available RAM was 950 MiB, and Android reported no low-memory signal. The 12-section fictional transcript completed in 62.79 s and matched all 12 expected names, with eight additional spans.
- Monitoring for the 3,072–3,584 MiB window was stopped before the synthetic cleanup test launched. Near-gate cleanup startup and memory use remain unmeasured. The privacy result is a single observation, with repeatability closer to the gate still open.
- A previous storage check found 2.66 GB for LiteRT 4B, 0.98 GB for LiteRT 1.7B and a 2.27 GB XNNPACK weights cache. The new model cache paths isolate 1.7B from 4B. Legacy cleanup is explicitly confirmed because old cache files were shared. The linked GGUF lives outside managed storage.
- A read-only wireless ADB check on build 60 found both LiteRT downloads and matching caches already absent. Total app cache was 8,761 KiB. Whisper remained installed, the 2,497,280,256-byte GGUF was present in Downloads, and both model selections were set to GGUF. This check made no phone changes and did not exercise the new storage screen.
- The model storage branch passed debug lint, debug APK assembly and 248 of 249 discovered unit tests. Windows skipped the symbolic-link fixture because it could not create a link. The model tests cover cache isolation, legacy filename matching, repeat attempts and the LiteRT storage guard.
- The people-only retry passed all 244 unit tests, debug lint, debug assembly, and 16 synthetic production scan fixtures on SM-S948B / Android 17. It recovered both missed workshop names (12/12) and kept historical recall at 25/25, with zero new false positives. Five of 27 sections retried. Two misses in the mixed holdout remain because the first result was nonempty. Database, WAL, recordings, managed models and model settings fingerprints matched before launch and after the test.
- Across the 16 scans, startup succeeded with 4,196–5,015 MiB available and took 9.76–12.07 s including model verification. Sampled peak app PSS was 3,906 MiB, minimum available RAM was 1,178 MiB, and Android reported no low-memory signal. The original fixture's two retries took 10.38 s. The first-pass prompt and 3,072 MiB gate remain unchanged. See [testing](TESTING.md).
- [Build 60](docs/V0.12.0.md) passed 237 unit tests, debug and release builds, and 16 KiB alignment for all seven packaged native libraries. The release manifest excluded the diagnostic activity. Both offline map suites passed for the audio fix. The device test used synthetic input and a linked model. Database, WAL, recording and managed model checksums matched afterward.
- On SM-S948B / Android 17, privacy started with 4,243 MiB available and took 31.75 s for five sections including load. Cleanup started with 5,820 MiB and took 2.02 s to verify, 8.04 s to load and 33.34 s to process seven sections on GPU. Peak app PSS was 3,927 MiB and minimum system availability was 2,474 MiB. No manual RAM clearing or low-memory signal.
- [Build 59 comparison](docs/GGUF_PRIVACY_59.md) ran 22 fictional tasks once per GPU engine. GGUF vs LiteRT 4B peaked at 3.83 vs 5.09 GiB PSS (24.7% lower), loaded in 8.98 vs 15.39 s and had median warm scans of 3.37 vs 3.95 s. Both found 25/25 expected entities. GGUF also hid “checklist”, LiteRT hid six extra spans. Starting RAM differed. PSS can miss GPU memory and brief peaks. PocketPal was never measured.
- `CleanupMemoryPolicy.kt` checks available RAM before loading GGUF. On SM-S948B with at least 10 GiB total, it requires 3,072 MiB. The default elsewhere is 3,584 MiB. Android low memory blocks startup. The 3,072 MiB boundary has unit coverage only.
- Early GGUF loading failed on both backends. The original error was suppressed, so the root cause is unknown. Reading the seekable provider stream directly succeeded. [Early structured scans](docs/GGUF_BENCHMARK.md) yielded strict JSON in just 1/3 cases and zero usable matches out of seven despite good direct redaction. Keep constrained generation, normalization and source validation. Review remains essential.

## Midnight & Ice redesign

- Feature branch `midnight-ice-home` starts from `main` at `654c7ba`. Stage 1 applies the Midnight & Ice palette to the Compose app. Home leads with Record, shows elapsed time while recording, and uses compact rows. Recording detail has a simpler audio player and a Recording options menu for Rename and Delete.
- Verification: 237 of 238 unit tests passed, with the Windows symbolic-link fixture skipped. Debug lint and the app and instrumentation APK builds passed. Device verification is pending.
- Stage 2 opens the naming dialog for the exact session after an explicit stop and successful save. This also handles Stop recording from the notification. If IdeaMap is backgrounded or Settings or Batch maps is open, the prompt waits until a recording screen is visible in the same app process. Dismissing keeps the default title. Failed, empty and interrupted captures do not prompt.
- Stage 2 verification: 237 of 238 unit tests passed, with the Windows symbolic-link fixture skipped. Debug lint and both debug APK builds passed. No Android test device was connected, so the new naming instrumentation test and live recording checks remain pending.
- Next stages: Map and Transcript layouts, in-place audio seeking from map sources, and the privacy review redesign.

## Device testing follow-ups

1. **If near-gate testing resumes, measure repeatability** before considering any lower threshold. Repeat privacy on longer fictional transcripts and run the deferred cleanup test if the phone naturally enters the test window. Record misses, over-redaction, corrections, numbers and negations. Test cancellation and reload.
2. **Verify retired model storage on Android.** Use the isolated-device case in [testing](TESTING.md) to check that only known retired files are removed after confirmation and the linked GGUF stays available.
3. **Expand device coverage.** Verify the separate managed GGUF download, lost document access and GPU-to-CPU fallback. Test upgrade paths and 16 KiB compatibility on more devices. The full saved-session workflow was outside the build 60 synthetic run.

The retry feature is complete locally. The near-gate privacy result is recorded above. Cleanup monitoring has ended.
