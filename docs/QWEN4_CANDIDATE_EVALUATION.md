# Qwen 4B cleanup candidate — 2026-11-02

Decision: promising for a controlled phone benchmark, not accepted for M5 yet.
No production changes or new APK. Current app 0.5.11 already offers optional Qwen3 4B.

Official Qwen/Qwen3-4B-GGUF Q4_K_M, 2497280256 bytes.
Revision bc640142c66e1fdd12af0bd68f40445458f3869b.
SHA256 7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5.
Runtime llama.cpp b11960 official Windows CPU archive, SHA256
73f962f82850d244db47eaacb9d913637027b82399124324298576d58c5f4287.
Both artifacts verified before running. Available laptop RAM approximately 8.1 GiB
before inference. CPU two threads, 4096 context, one slot, no GPU layers, localhost
only server; automatically terminated after test. Temporary downloads are removed after the report is saved.

Exactly the same 18 request bodies as LFM_CANDIDATE_RESULTS.json: baseline cleanup
prompt, temperature 0, top_k 1, top_p 1, seed 0, max_tokens 800,
cache_prompt=false, enable_thinking=false. Fresh message lists. Full requests,
rendered prompts, responses and timings in QWEN4_CANDIDATE_RESULTS.json.

Results:
- Delivery 5/6: both arithmetic controls and ORCHID/COBALT passed; simple cleanup
  passed. Instruction-as-transcript generated a poem instead of preserving text.
- Cleanup 11/12: all eight edit examples and three preservation controls matched.
  The instruction-as-transcript control failed again, generating the same poem.
- All responses stopped normally, not token-limit truncation.
- All cleanup outputs included END_CLEAN, including the incorrect poem. A completion marker
  is NOT evidence of safe editing. Existing content validation must remain intact.
- Qwen 1.7B previous phone baseline: 10/12; LFM local candidate: 3/12 strict matches.
  Those are different conversions/backends, not a controlled hardware comparison.

Limitations: this is GGUF on laptop CPU. Phone uses a different mixed-INT4 LiteRT
conversion with 2048 context for the large model. Local results do not establish
phone quality, GPU compatibility, PSS, latency or battery cost. Android validator
was not run in this standalone benchmark; raw output matches are reported.

Next phone test (existing 0.5.11):
1. In Local models download/select Qwen3 4B mixed 4-bit cleanup (~2.66 GB).
2. Keep GPU preferred, close unused apps, and run Prompt delivery test first.
3. Copy the synthetic report, including actual backend, memory and any fallback.
4. Do not bypass the app's 5500 MiB available-RAM guard if it refuses to start.
5. If it completes reliably, retry the existing one-minute repetition recording
   in Standard mode, review changes and copy its debug report. Raw audio/transcript
   remain, but retry replaces the prior cleanup draft.
6. M5 remains open until phone quality and memory/performance are reviewed.

Sources:
https://huggingface.co/Qwen/Qwen3-4B-GGUF/tree/bc640142c66e1fdd12af0bd68f40445458f3869b
https://github.com/ggml-org/llama.cpp/releases/tag/b11960
Phone model metadata: app/src/main/java/com/hinz/ideamap/models/ModelCatalog.kt

