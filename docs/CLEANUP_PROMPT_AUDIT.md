# Cleanup prompt delivery audit — 2026-10-30

Scope: IdeaMap 0.5.10, LiteRT-LM Android 0.18.1, pinned Qwen3-1.7B
79bf0667b32ae025b972e5fe555fe72ca6e8816c dynamic INT4 model.

Findings:
- IdeaMap passes systemInstruction=Contents.of(systemPrompt), then a separate user
  message. Each generation uses a fresh conversation. No custom chat template.
- Release Engine.kt creates a SYSTEM message and passes its JSON to JNI.
- JNI litertlm.cc parses that JSON into JsonPreface.messages and sets the preface.
- conversation.cc includes the preface when rendering the first user message;
  prefillPrefaceOnInit defaults false, matching our use.
- Downloaded only the first 65536 bytes of the pinned model, not weights. Its
  embedded Jinja explicitly renders the system and user roles, then assistant.
- Rendered the extracted template with synthetic sentinels using Python Jinja 3.1.6.
  Exact system/user role delimiters and non-thinking assistant prefix passed.
  This is a template check, NOT a capture of Android's native rendering/inference.

No demonstrated prompt-delivery defect. No production prompt or template changed.
0.5.10 phone comparison: baseline 10/12 expected matches, candidate 4/12.
Both generated a poem for the instruction-data control; validator rejected both.
Candidate also removed deliberate emphasis; validator rejected it. M5 remains open.

Next diagnostic: capture native rendered preface on phone and pair a simple system
instruction sentinel with its no-system control. Passing a sentinel demonstrates
influence on that case, not reliable instruction following across all transcripts.
Do not adopt the candidate or relax validation based on this audit.

Sources inspected at tag v0.18.1:
https://github.com/google-ai-edge/LiteRT-LM/blob/v0.18.1/kotlin/java/com/google/ai/edge/litertlm/Engine.kt
https://github.com/google-ai-edge/LiteRT-LM/blob/v0.18.1/kotlin/java/com/google/ai/edge/litertlm/Config.kt
https://github.com/google-ai-edge/LiteRT-LM/blob/v0.18.1/kotlin/java/com/google/ai/edge/litertlm/jni/litertlm.cc
https://github.com/google-ai-edge/LiteRT-LM/blob/v0.18.1/runtime/conversation/conversation.cc
https://github.com/google-ai-edge/LiteRT-LM/blob/v0.18.1/runtime/conversation/prompt_utils.cc
