# Milestone 7 phone acceptance

On 0.7.3, Samsung SM-S948B / Android 17, the user confirmed:
- Offline-queued note processed after connection returned; first attempt failed and an automatic retry succeeded.
- Names restored in the saved map.
- Daily limit prevented dispatch; raising it allowed later dispatch.
- Saved map opened offline.

Recorded 2026-11-07. Local scan testing now uses Qwen 4B; API model gemini-3.1-flash-lite.

On 0.7.4 the user also confirmed saved-map deletion works. A two-note reconnect test initially interrupted the first send with Android stop reason 11 (background restriction); the second completed. IdeaMap was not set to Unrestricted battery usage. After changing it to Unrestricted and repeating the two-note test, both completed (2026-11-07). Exact spacing was not measured from this report.

The user subsequently confirmed both remaining checks passed: cancelling an offline queued note prevented sending after reconnection; changing/saving the transcript while offline/queued prevented the old preview from sending.

Milestone 7 accepted on 2026-11-07, app 0.7.4. Keep Samsung battery usage Unrestricted for background queue operation. Retry/limit boundaries and spacing have local regression coverage; exact phone spacing was not measured. Optional combined-note batching remains deferred pending a combined preview/approval design. No deliberate exhaustion of live API retries was required.
