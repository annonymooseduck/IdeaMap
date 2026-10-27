# IdeaMap 0.4.3 — Milestone 4 phone tests

Install IdeaMap-0.4.3-debug.apk over the existing app. Do not uninstall or clear data.
Your key, recordings, transcripts and successful synthetic tests should remain.

First retest for the compact landscape layout:
- The map opens in its own screen with **Saved test**, **JSON**, **Reload** and a temporary loading status.
- The loading status disappears when ready. In landscape, the title and map controls share one row, leaving more room for the tree.
- If it fails, report the exact MAP_* error code. JSON should still show the cached result and Back should work.
- Reload should retry locally without contacting Gemini. Screenshots should work.

1. Enable airplane mode before opening IdeaMap. No new Gemini request is needed.
2. Open Gemini test lab, select a successful saved test and tap Open mind map · offline.
3. Confirm the tree fills the available space and screenshots work. Tap a label or Details to open the optional panel; Hide details closes it. Explore the map using the checks below. Repeat with your other saved example.

- [ ] The title and hierarchy match the saved JSON; the root and all expected branches are present.
- [ ] Tap a node label: its detail and source quote appear below. Any quote warning stays visible.
- [ ] Tap a branch circle or the Collapse branch button: children hide. Tap again to expand.
- [ ] Collapse reduces the view to the root and first-level branches; Expand all restores all nodes.
- [ ] Pinch to zoom, drag to pan, and Fit brings the map back into view.
- [ ] Rotate the phone. The map remains usable in portrait/landscape (view/expansion may reset).
- [ ] Summary and open questions are readable below; cross-links appear in relevant node details with confidence.
- [ ] Back returns to the saved test. JSON is unchanged and the test cannot be sent again.
- [ ] Close/restart the app while still offline and open the map again successfully.
- [ ] No map action triggers a Gemini send, browser navigation or request for another API key.
- [ ] Recording, offline transcription, playback and deletion still work after the upgrade.

Rendering uses only bundled assets and cached synthetic JSON. Real recordings and
transcripts remain local; there is still no option to send them to Gemini.
Rejected/invalid results remain inspectable as text but have no map button.

Report whether the map loads offline, gestures and branch controls work, text is
readable and rotation/back/restart behave correctly. Include any exact error text.
Milestone 5 (local cleanup) has not started.
