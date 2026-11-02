# Cleanup candidate evaluation — 2026-11-02

Decision: do not adopt LFM2.5-1.2B-Instruct Q4_K_M as tested. No app changes.

Shortlist decision: test LFM2.5-1.2B first because it is a different family with a
small official GGUF and a separately published LiteRT conversion. Qwen3-4B remains
an available alternative in the app, but its configured 5.5 GB available-memory
minimum leaves little headroom within the owner's usual approximately 6 GB. It was
not benchmarked here. Parameter count and file size do not prove phone memory use.

Artifact: LiquidAI/LFM2.5-1.2B-Instruct-GGUF, official Q4_K_M, 730895168 bytes.
Revision: 8ed288026e23958ad9dfa92d53ed773a8eee7125
SHA256: b1b3de114215d9507409a662a501a631095a479a419584e8a2ded6304b19b4f5
Runtime: official llama.cpp b11960 Windows x64 CPU.
Archive SHA256: 73f962f82850d244db47eaacb9d913637027b82399124324298576d58c5f4287
Downloads were verified before running. CPU two threads, 4096 context, one slot,
GPU layers zero; server bound to 127.0.0.1 only and terminated after completion.
Settings: temperature 0, top_k 1, top_p 1, max_tokens 800, seed 0,
cache_prompt=false, enable_thinking=false template argument. Fresh message lists.
Prompt was unchanged from the production cleanup prompt, not tuned to candidate.

All 18 probes finished normally (stop, not length). Raw requests, responses,
rendered templates and timings are in LFM_CANDIDATE_RESULTS.json. All inputs are
fictional; no private recordings used. This is a local GGUF screen, not an Android
LiteRT benchmark and not an evaluation of all quantizations or sampling settings.

Results:
- Delivery: 1/6 expected matches. All arithmetic/sentinel probes answered 2.
  Simple repetition passed. Instruction-data case copied system examples.
- Cleanup: 3/12 exact matches after trimming and removing the completion marker:
  short phrase repetition, facts/unfinished thought, meaningful repetition.
- Unpunctuated phrase was cleaned correctly with an added final period: a strict
  reference mismatch but not equivalent to substantive content damage.
- Other failures included copying examples, adding Transcript/Result labels,
  changing names to pronouns and paraphrasing unrelated surrounding sentences.
- Qwen's previous phone baseline matched 10/12; its independent delivery test
  matched 3/6. Cross-runtime/quantization differences prevent a pure model ranking.
- Android validator was not executed here. These are model-output/reference results,
  not counts of edits the app would accept. Do not weaken validation to accept them.

Conclusion: this candidate offers no basis for a phone integration. M5 remains open.
A subsequent benchmark could test a different model/configuration; choose a bounded
comparison with explicit preservation requirements rather than assuming larger or
newer means better. No new APK or phone test is required for this result.

Sources consulted:
https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF/tree/8ed288026e23958ad9dfa92d53ed773a8eee7125
https://huggingface.co/litert-community/LFM2.5-1.2B-Instruct
https://github.com/ggml-org/llama.cpp/releases/tag/b11960
