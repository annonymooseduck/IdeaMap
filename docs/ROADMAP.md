# IdeaMap roadmap

## Confirmed approach

Android only, Kotlin + Compose. Process after recording stops. Local STT, cleanup
and redaction come before explicit approval to send redacted text to Gemini.
Raw audio and raw transcripts stay on the phone. Each processing stage must save
its result. One Gemini call per session; layouts reuse cached map JSON.

## Milestones

- [x] 1. Reliable recording, playback, Room sessions and recovery.
- [x] 1.1. Individual recording deletion (confirmed on phone).
- [x] 1.2. Delete directly from the recording list (confirmed on phone).
- [ ] 2. On-device speech-to-text implemented in 0.2.0; phone benchmarks and final model choice pending.
- [ ] 3. Gemini JSON round trip using synthetic test text only.
- [ ] 4. Mind-map rendering with bundled markmap in a WebView.
- [ ] 5. Local cleanup model, fallback and phone benchmarks.
- [ ] 6. Local redaction, placeholder restoration and approval preview.
- [ ] 7. Offline queue, retries and request limits.
- [ ] 8. Additional layouts from cached results.
- [ ] 9. Node/audio links, export and polish.

Test each milestone on the phone before moving on. Hardware baseline: Samsung
S26 Ultra, Android 17, 12 GB RAM with around 6 GB usually available. Choose local
models through measurement. Verify Gemini terms, quotas and model names when
that integration is implemented; the original plan's estimates are provisional.

The [original design](VOICE_TO_MAP_PLAN.md) preserves the project proposal and
architecture. The README and this roadmap describe what is implemented now.
