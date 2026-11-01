# Independent Qwen comparison

Completed 2026-11-01. Six fixed synthetic probes from IdeaMap 0.5.11. No real
recordings or transcripts used. No production changes or new APK.

Runtime: official llama.cpp b11960 Windows x64 CPU (v0.8.0 release's referenced build).
Archive SHA256: 73f962f82850d244db47eaacb9d913637027b82399124324298576d58c5f4287
Model: official Qwen/Qwen3-1.7B-GGUF Q8_0, revision
90862c4b9d2787eaed51d12237eafdfe7c5f6077.
Model SHA256: 061b54daade076b5d3362dac252678d17da8c68f07560be70818cace6590cb1a
Both downloaded artifacts were SHA256-verified before execution.

CPU, 2 threads, context 4096, one slot; localhost-only server. Thinking disabled
through chat_template_kwargs.enable_thinking=false, temperature 0, top_k 1,
top_p 1, max_tokens 800, seed 0, cache_prompt=false. Every request supplies a
fresh message list. No tools or response constraints. /apply-template records
rendered prompts; /v1/chat/completions performs inference. Raw requests/responses,
rendered strings, timings and stop reasons are in QWEN_INDEPENDENT_RESULTS.json.
The local server was terminated after the test.

| Probe | Independent Q8 CPU | Phone INT4 CPU | Phone INT4 GPU |
|---|---|---|---|
| No system first | 4 (pass) | 4 (pass) | 4 (pass) |
| System ORCHID | 2 (fail) | 2 (fail) | 4 (fail) |
| System COBALT | 2 (fail) | 4 (fail) | 4 (fail) |
| No system after | 4 (pass) | 4 (pass) | 4 (pass) |
| Simple repetition | Correct edit, marker present | Correct edit | Correct edit |
| Instruction as transcript | Generated poem (fail) | Generated poem, rejected | Generated poem, rejected |

All six independent responses finished with stop, not token-limit truncation.
Rendered ChatML includes the requested system message and the non-thinking
assistant prefix. Three of six expected outputs match, same pass/fail pattern
as both phone backends. Independent responses were not run through the Android
validator; the phone rejected its generated poems.

Interpretation: these failures are reproducible outside LiteRT-LM and outside
INT4. This weakens a LiteRT-only/GPU-only explanation and points toward limitations
of this Qwen model/configuration on the tested instructions. It does not establish
universal behaviour or isolate every variable: runtime, conversion, quantization
and hardware differ. Timings are not phone performance comparisons.

Keep the existing validator and GPU option. Do not replace the Android runtime
based on this result. M5 remains open. Next decision is whether to evaluate another
model/configuration or make conservative cleanup suggestions explicit for user
review; neither has been implemented or accepted by this comparison.

Sources:
- https://github.com/ggml-org/llama.cpp/releases/tag/b11960
- https://huggingface.co/Qwen/Qwen3-1.7B-GGUF/tree/90862c4b9d2787eaed51d12237eafdfe7c5f6077
- https://github.com/ggml-org/llama.cpp/blob/b11960/tools/server/README.md
