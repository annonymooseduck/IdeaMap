# Structured privacy scan comparison

## Build 59 on the Galaxy SM-S948B running Android 17

Qwen3 4B GGUF Q4_K_M used 1.26 GiB less sampled peak app memory than LiteRT 4B INT4, a 24.7% reduction. Both started without manual RAM clearing and completed the same 22 synthetic tasks on GPU with a 2,048-token context. Each engine ran once, GGUF first. Android reported no low-memory event in either run.

| Measurement | GGUF | LiteRT |
| --- | ---: | ---: |
| Model load | 8.98 s | 15.39 s |
| Median structured scan after load | 3.37 s | 3.95 s |
| Whole mixed suite | 109.75 s | 110.39 s |
| Sampled peak app PSS | 3.83 GiB | 5.09 GiB |
| Available RAM before run | 3,735 MiB | 5,158 MiB |
| Lowest available RAM | 1,655 MiB | 1,849 MiB |
| Exact redaction previews | 12/13 | 11/13 |

The phone accepted all 13 structured scans from each model. Replaying the outputs through IdeaMap’s Kotlin redaction rules hid every expected entity. GGUF also hid “checklist”. LiteRT hid six ordinary phrases across two cases. Review the preview before sharing, especially for unfamiliar names and longer transcripts.

Memory was sampled every 200 ms over the full suite. PSS may omit GPU allocations and brief peaks. Starting RAM differed, so the minimum available figures do not measure model size. The median excludes model loading and the live app’s GGUF file verification. These are benchmark results on synthetic text. Live recording workflows and sustained low-memory startup were not tested.

In this experimental build, open **Settings → Manage local models → Use GGUF for privacy scans** and choose **Downloads → Models → Qwen3-4B-Q4_K_M.gguf**. This changes the privacy model independently of cleanup.

## Per-case results

Scores use exact source spans after Android parser validation when reported, with a host simulation for older reports. Rejected responses contribute zero hits. A valid response can still omit names. Strict JSON requires objects containing exactly text and kind. The host simulation accepts standard JSON and supported string entries or fences. Android may accept additional lenient JSON. Device-accepted responses the host cannot parse receive zero scored hits and are counted as unscorable below. Duplicates count repeated text spans, including conflicting types.

| Run | Applicable | Strict JSON | Text recall | Typed recall | Extra spans | Mistyped | Duplicates | Peak PSS GiB | RAM before / min MiB |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| gguf-results | 13/13 | 13/13 | 25/25 | 25/25 | 1 | 0 | 0 | 3.83 | 3735 / 1655 |
| litert-results | 13/13 | 13/13 | 25/25 | 22/25 | 6 | 3 | 4 | 5.09 | 5158 / 1849 |

## gguf-results

Device parser results 13/13. Accepted but unscorable 0.

| Case | Parser accepts | Text hits | Typed hits | Extra spans | Mistyped | Duplicates | Time s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| shipping-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 5.10 |
| budget-prodner | Yes | 2/2 | 2/2 | None | None | 0 | 3.41 |
| support-prodner | Yes | 2/2 | 2/2 | None | None | 0 | 3.90 |
| orchard-prodner | Yes | 2/2 | 2/2 | None | None | 0 | 3.32 |
| records-prodner | Yes | 2/2 | 2/2 | None | None | 0 | 2.77 |
| negative-prodner | Yes | 0/0 | 0/0 | None | None | 0 | 1.74 |
| travel-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 3.88 |
| grant-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 3.40 |
| review-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 3.37 |
| handover-prodner | Yes | 1/1 | 1/1 | checklist (ORG) | None | 0 | 3.10 |
| equipment-prodner | Yes | 1/1 | 1/1 | None | None | 0 | 2.52 |
| raincheck-prodner | Yes | 0/0 | 0/0 | None | None | 0 | 1.68 |
| rehearsal-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 3.73 |

Median scan time 3.37 s.

## litert-results

Device parser results 13/13. Accepted but unscorable 0.

| Case | Parser accepts | Text hits | Typed hits | Extra spans | Mistyped | Duplicates | Time s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| shipping-prodner | Yes | 3/3 | 1/3 | None | Alder Depot (ORG), Birch Warehouse (ORG) | 2 | 4.63 |
| budget-prodner | Yes | 2/2 | 2/2 | None | None | 0 | 2.94 |
| support-prodner | Yes | 2/2 | 1/2 | None | Cedar Annex (ORG) | 0 | 3.05 |
| orchard-prodner | Yes | 2/2 | 2/2 | None | None | 2 | 5.26 |
| records-prodner | Yes | 2/2 | 2/2 | None | None | 0 | 3.06 |
| negative-prodner | Yes | 0/0 | 0/0 | None | None | 0 | 0.83 |
| travel-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 4.12 |
| grant-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 4.19 |
| review-prodner | Yes | 3/3 | 3/3 | None | None | 0 | 4.15 |
| handover-prodner | Yes | 1/1 | 1/1 | the battery (ORG), the cable (ORG), the spare tablet (ORG) | None | 0 | 3.95 |
| equipment-prodner | Yes | 1/1 | 1/1 | None | None | 0 | 1.73 |
| raincheck-prodner | Yes | 0/0 | 0/0 | None | None | 0 | 0.87 |
| rehearsal-prodner | Yes | 3/3 | 3/3 | long one (ORG), microphones (ORG), short cable (ORG) | None | 0 | 5.40 |

Median scan time 3.95 s.
