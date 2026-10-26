# IdeaMap 0.3.0 — Milestone 3 phone tests

Install IdeaMap-0.3.0-debug.apk over your existing app. Do not uninstall or clear data.
Existing recordings and transcripts should remain. This version enables internet
access only for the explicit synthetic Gemini test flow.

## Setup on the phone

1. Create/view your own Gemini key at https://aistudio.google.com/apikey.
   Use a project with free-tier quota; do not enable billing for this test. The app
   cannot guarantee free usage for a billing-enabled project. Do not post the key in chat.
2. Open IdeaMap -> Gemini test lab. Enter the key and tap Save settings.
   The default model is gemini-3.5-flash-lite. If unavailable for your account,
   enter an available text Gemini model ID and save before creating a new test.
3. Choose Fictional community garden. Review the built-in text, then tap
   Send fictional text to Google once. Keep the app open until it finishes.

## Acceptance checks

- [ ] The garden test reaches SUCCEEDED and shows saved map JSON with a title,
      summary, nodes, cross_links, gaps and suggested_layout. Report any quote warnings.
- [ ] Tap Send repeatedly: one test creates only one request; no automatic repeat occurs.
- [ ] Rotate during a send; it continues without starting another request.
- [ ] Restart the app, open Saved tests and inspect the result in airplane mode.
      Cached results remain available and do not need a new request.
- [ ] Try the fictional robot example. Confirm placeholders such as [PERSON_1]
      remain placeholders and the map reflects the supplied text.
- [ ] Create a new test offline and send. It shows an error, preserves the input,
      and does not automatically resend when connectivity returns.
- [ ] If you stop the app during a send, reopening shows INTERRUPTED when unfinished.
      Delivery may be uncertain; the app does not resend that test. A very fast
      request may already have completed before force-stop.
- [ ] Save an invalid key and create/send a new test: access fails clearly.
      Restore the correct key. Remove key clears it and disables Send until saved again.
- [ ] Delete a saved synthetic test from its list; recordings are unaffected.
- [ ] Confirm recording, offline transcription, playback and list deletion still work.
- [ ] No screen offers to send an actual recording or transcript to Gemini.

Each new test can use quota once. Failed/invalid/interrupted tests are terminal;
another attempt requires an explicitly created new test. Model changes apply to
new tests, not the saved test currently selected. There is no free-text test input.

Send back: app version, model used, whether the garden/robot tests succeeded,
any warning/error text, and whether restart/offline checks passed. Do not send your
API key. Map rendering is Milestone 4 and has not started.
