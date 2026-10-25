# Voice-to-Map: Project Plan

## 0. Kickoff prompt (paste this into a fresh chat or coding agent)

> I'm building a personal Android app that captures spoken thoughts, transcribes them on-device, cleans and redacts the text locally, sends the redacted text to the Gemini API in a single call per session, and renders the result as a mind map (or other layout). Read the plan below in full, then start at Milestone 1. Work one milestone at a time. After each milestone, tell me what to test on my phone before moving on. Ask me before changing any decision in section 2. Prefer simple, boring solutions and tell me when something is a guess or needs checking against current docs.

(Then paste everything below this line.)

---

## 1. Goal

Speak messily, get a clean structured map of your thinking. Built for capturing thoughts in the moment from a phone (walking, commuting), then viewing them as a mind map, concept graph, outline, or user-defined tiered layout. Personal tool first, so no backend and no multi-user concerns.

## 2. Decisions already made

| Decision | Choice |
|---|---|
| Platform | Android first (assumed, confirm). Kotlin + Jetpack Compose |
| Speech-to-text | On-device only. Whisper (tiny/base/small) or Moonshine |
| Cleanup | On-device small LLM (1-4B, 4-bit quantised) |
| Redaction | On-device, before anything leaves the phone |
| Structuring | Gemini API, own API key, free tier (about 20 requests/day) |
| Calls | **One Gemini call per recording session**, returning one JSON map |
| Privacy | Raw audio and raw transcript never leave the device. Cleaned, redacted text does |
| Data safety | Always save audio and transcript first. A failed or slow LLM step must never lose a note |
| First renderer | markmap (Markdown to mind map) in a WebView |
| Layout switching | Re-render cached JSON, no new API call |

Free-tier note: Google's terms have said unpaid-tier data may be used to improve products and reviewed by humans. Hence local redaction. Re-check current terms and rate limits before relying on them.

## 3. Architecture

```
Mic -> Audio file (saved immediately)
    -> Local STT -> Raw transcript (saved)
    -> Local cleanup LLM -> Clean text (saved)
    -> Redaction (regex + NER/LLM) -> Redacted text + placeholder map (map stays on phone)
    -> Preview screen (user approves what is sent)
    -> Queue -> Gemini (single call, JSON schema) -> Map JSON (cached)
    -> De-redact placeholders -> Render (markmap / graph / outline / template)
```

Each stage writes its output to the database, so any stage can be re-run independently.

### Suggested modules
- `audio`: recording, file storage, foreground service so recording survives screen-off
- `stt`: STT engine wrapper behind an interface (swap Whisper/Moonshine)
- `llm-local`: local model wrapper behind an interface (swap models), used for cleanup and optional NER
- `redaction`: regex rules, NER, placeholder map
- `gemini`: API client, prompt builder, JSON parsing and validation, error handling
- `queue`: pending sessions, retry with backoff, daily call counter
- `render`: JSON to Markdown/markmap, outline, graph, template layouts
- `data`: Room database, repositories
- `ui`: Compose screens

## 4. Tech suggestions (verify against current docs before committing)

- **STT**: sherpa-onnx (runs Whisper and Moonshine on Android), or whisper.cpp via JNI. Start with Whisper base or small; step down if slow.
- **Local LLM**: MediaPipe LLM Inference / LiteRT-LM, or llama.cpp (JNI wrapper). Candidate models: Qwen 1.5-3B, Gemma 3 1B/4B, Llama 3.2 1-3B, 4-bit quantised. Check RAM before loading and pick a default accordingly.
- **Constrained output**: llama.cpp grammars if you use it, otherwise ask for simple line-based output and parse it yourself.
- **NER for redaction**: a small on-device NER model, or the same local LLM with a strict prompt. Regex covers emails, phones, UK postcodes, card-like numbers, URLs.
- **Database**: Room (SQLite).
- **Network**: Retrofit or Ktor to the Gemini REST API.
- **API key**: stored in EncryptedSharedPreferences, entered by the user in settings. Never hard-coded or committed.
- **Rendering**: markmap (JS) in a WebView for v1; D3 or a graph library in a WebView for concept graphs later; Mermaid for flowcharts.
- **Model name for Gemini**: keep it configurable in settings, as model names and free-tier limits change.

## 5. Data model

```
Session: id, createdAt, audioPath, rawTranscript, cleanText, redactedText,
         placeholderMapJson, status, layoutPreference, errorMessage
Status:  RECORDED -> TRANSCRIBED -> CLEANED -> REDACTED -> APPROVED -> QUEUED -> STRUCTURED | FAILED
MapResult: id, sessionId, mapJson, geminiModel, createdAt
Node (derived from mapJson): id, label, parentId, tier, sourceSpan
UsageCounter: date, callsMade
Settings: apiKey (encrypted), geminiModel, sttModel, localLlmModel,
          requireApprovalPreview, dailyCallLimit, defaultLayout
```

## 6. Gemini JSON schema (v1)

```json
{
  "title": "string",
  "summary": "one or two sentences",
  "nodes": [
    {
      "id": "n1",
      "label": "short phrase, max ~8 words",
      "detail": "optional longer explanation",
      "tier": 0,
      "parent_id": null,
      "tags": ["optional"],
      "source_quote": "short exact quote from the input text supporting this node"
    }
  ],
  "cross_links": [
    { "from": "n3", "to": "n7", "relation": "short verb phrase", "confidence": "high|medium|low" }
  ],
  "gaps": [
    { "about_node": "n4", "question": "something mentioned but unresolved" }
  ],
  "suggested_layout": "mind_map | outline | flowchart | pros_cons | timeline | graph"
}
```

Rules to enforce in code: unique ids, every `parent_id` exists, exactly one tier-0 root, no cycles in the parent tree, `source_quote` must appear in the input (flag if not). Use Gemini's structured output (response schema) where available, then validate anyway.

## 7. Gemini prompt (v1 draft)

System:
> You turn a person's rambling spoken thoughts into a structured map. The text is transcribed speech that has been cleaned and redacted. Tokens like [PERSON_1] or [PLACE_2] are placeholders: keep them exactly as written and never guess what they stand for.

User template:
> Layout requested: {layout}. {template_tiers_if_any}
>
> Rules:
> - Use only ideas present in the text. Do not add new ideas.
> - Merge repeated points into one node. Keep distinct ideas separate even if related.
> - Labels are short. Put nuance in `detail`.
> - Every node needs a `source_quote` copied exactly from the text.
> - Add cross_links only where the speaker clearly connected ideas. Mark uncertain ones `low`.
> - List gaps: things the speaker raised but did not resolve or answer.
> - Return JSON matching the schema and nothing else.
>
> Text:
> """
> {redacted_text}
> """

For user-defined layouts, pass the tiers (for example "Problem, Causes, Solutions") and tell the model to assign each node to one of them.

## 8. Redaction design

1. Regex pass: emails, phone numbers, UK postcodes, card-like digit runs, URLs, long numbers.
2. NER pass: people, places, organisations (small NER model or local LLM).
3. Replace with indexed placeholders (`[PERSON_1]`); same entity gets the same placeholder within a session.
4. Store the placeholder map in the local database only.
5. After Gemini returns, swap placeholders back for display.
6. Preview screen shows exactly what will be sent, with approve/edit. Keep this on by default.
7. Known limit: indirect identifiers ("my landlord in my town") can slip through. The preview is the safety net.

## 9. Rate limits and queue

- One call per session. Optional "batch short notes" mode merges several recent sessions into one call.
- Local counter of calls made today (reset at midnight, and also respect any limit the API reports). Show "N calls left today".
- Retry with exponential backoff on 429/5xx. On failure keep the session in `QUEUED` and surface the error. Never delete input.
- Offline: queue and send when connectivity returns (WorkManager with a network constraint).
- Cache MapResult. Layout changes re-render from JSON. If a layout genuinely needs a new call, ask the user first.

## 10. UI screens

1. **Record**: big record button, timer, recent sessions below. Works with screen off via foreground service.
2. **Session list**: status chips (Transcribed, Queued, Done, Failed), calls-left counter.
3. **Review and approve**: cleaned text, redactions highlighted, approve/edit/send now or later.
4. **Map view**: collapsible nodes (arrows like Gemini's mind map), layout switcher, tap a node to see the transcript quote and replay the audio at that point if timestamps are available.
5. **Settings**: API key, Gemini model, STT model, local LLM model, preview toggle, daily limit.

## 11. Milestones

Test each on the phone before moving on.

1. **Skeleton and recording**: Compose app, foreground-service recorder, audio saved, session list in Room.
2. **Local STT**: transcribe saved audio with Whisper/Moonshine, show transcript. Measure speed and battery on a 1-minute and 5-minute clip. Pick the model.
3. **Gemini round trip (no redaction yet, test text only)**: settings screen for key, single call with the prompt, JSON parsed and validated, dump the result as text.
4. **Rendering**: JSON to Markdown, markmap in WebView, collapsible tiers.
5. **Local cleanup LLM**: load a small model, cleanup pass on the transcript, with a "use raw transcript" fallback if it is slow or fails. Measure RAM and speed; add model picker.
6. **Redaction and preview**: regex then NER, placeholder map, preview screen, de-redaction on render.
7. **Queue and limits**: WorkManager, backoff, daily counter, offline handling, batching.
8. **Layouts**: outline, pros/cons, flowchart (Mermaid), user-defined tiers, layout suggested by the model.
9. **Polish and extras**: node-to-audio playback, gap prompts view, export (Markdown, Mermaid, PNG), merge new sessions into an existing map.

## 12. Later ideas

- Incremental mode: new sessions merge into an existing map (needs a prompt that receives the existing JSON).
- Fully local fallback (simpler maps) for offline use.
- Edit by voice: "move X under Y".
- Paid-tier toggle if the free limit becomes a problem.
- Obsidian export.

## 13. Risks

- **Invented or wrong links**: show low-confidence edges differently, keep transcript and quotes one tap away.
- **Small-model cleanup quality**: it should only remove fillers and fix false starts, never reword meaning. Always keep the raw transcript.
- **Heat, battery and RAM**: run STT then LLM sequentially after recording, not at the same time.
- **Long rambles**: chunk by topic shift or length before cleanup; still send one combined cleaned text if it fits the context window.
- **Redaction misses**: preview screen on by default.
- **API changes**: model names, free-tier limits and terms change. Keep them in settings and re-check periodically.
- **Background recording**: Android restricts background work; use a foreground service with a notification.

## 14. Open questions to confirm at the start

1. Android only? (assumed yes)
2. Which phone and how much RAM? (decides default STT and LLM sizes)
3. Preferred language for the app: Kotlin native (assumed) or cross-platform?
4. Must the very first version include redaction, or add it at Milestone 6 as planned?
5. Is the real-time view needed, or is processing after recording stopped fine? (assumed after)