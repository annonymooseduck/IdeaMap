# Milestone 6 phone acceptance

User confirmed on Samsung SM-S948B, Android 17, app 0.6.5:
- Local Qwen 1.7B name scan, unchanged-transcript selection and manual hiding/removal work.
- Transcript save invalidation and explicit failed-send recovery work.
- Fictional Robot Workshop and the approved fictional garden note succeed with gemini-3.1-flash-lite.
- Restored map includes Mya Finch, North Bridge Club and Riverton and preserves the unresolved watering question.
- Saved map displays after airplane mode, closing and reopening the app.

Repeated gemini-3.5-flash-lite requests returned HTTP 503 UNAVAILABLE for both synthetic and approved-note paths. Switching the user's selected model to gemini-3.1-flash-lite succeeded. The compiled default has not yet changed.

Milestone 6 accepted. Milestone 7 (offline queue, retries and request limits) remains pending; automatic retries/queues are not implemented.
