# Milestone 7 phone acceptance progress

On 0.7.3, Samsung SM-S948B / Android 17, the user confirmed:
- Offline-queued note processed after connection returned; first attempt failed and an automatic retry succeeded.
- Names restored in the saved map.
- Daily limit prevented dispatch; raising it allowed later dispatch.
- Saved map opened offline.

Recorded 2026-11-07. Local scan testing now uses Qwen 4B; API model gemini-3.1-flash-lite.

On 0.7.4 the user also confirmed saved-map deletion works. A two-note reconnect test initially interrupted the first send with Android stop reason 11 (background restriction); the second completed. IdeaMap was not set to Unrestricted battery usage. After changing it to Unrestricted and repeating the two-note test, both completed (2026-11-07). Exact spacing was not measured from this report.

Remaining practical confirmation: offline cancellation and changed-transcript invalidation while queued. Duplicate/spacing policy has regression coverage; no phone timing measurement is claimed. Do not mark the whole milestone accepted from these partial results. Exhausting live server retries or deliberately causing paid failures is not required; retry policy boundaries have local regression coverage.
