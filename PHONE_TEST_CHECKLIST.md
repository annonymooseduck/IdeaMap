# IdeaMap — manual acceptance after 0.9.8

0.9.8 is installed on the Samsung phone. Automated recording recovery, migration,
key storage, navigation, first-name review, all seven layouts, answers, audio indexing,
playback and Downloads exports passed their checks. The owner previously confirmed
actual source-audio replay and an end-to-end restored map.

## 0.9.8 source and recommendation checks

- [x] Refine the existing 66-second note locally: all six nodes linked; maximum replay
  reduced from 45.2 seconds to 15.1 seconds. Transcript and map records were unchanged.
- [x] Check formatting-only quotes separately from changed wording; browser and native
  checks passed. Native playback, map recreation and exports passed on the phone.
- [ ] Listen to a refined link on your real map and judge the supporting excerpt.
  Reopen the map to load its improved index. Other older notes offer Audio → Improve audio links locally.
- [ ] Generate a new map through the reviewed-preview flow and judge its Suggested layout.
  Existing saved recommendations remain unchanged. A mind map may still be appropriate.

## Remaining manual checks

- [ ] Reboot the phone and reopen a saved recording, selected transcript, map and local
  models. Activity recreation has been tested automatically.
- [ ] Listen to the beginning and end of one new 1-minute and one 5-minute recording.
  Include screen lock and stop from the notification in normal use. These passed earlier
  owner checks; repeat once if you want final-build physical microphone acceptance.
- [ ] Review one normal personal note for missed names, indirect identifiers and
  transcript accuracy. For first-name suggestions, choose Hide or Keep visible before
  approving the full preview. A scan can still miss an entire name.
- [ ] Judge whether the resulting map preserves uncertainty and meaning. Test a source
  link on an actual passage. Existing tool-library links were owner-confirmed.
- [ ] Try your normal font size, keyboard, touch zoom/pan and any accessibility tools.
  Automated fixtures cover portrait and landscape; your preferred ergonomics need judgment.
- [ ] If you use Google Drive/another document provider, save and reopen an export there.
  All four formats have passed real save/reopen tests in the phone's Downloads provider.
- [ ] Check heat and battery during a longer unplugged session. The phone was USB-powered
  during automated checks. Keep Samsung battery mode Unrestricted for background queues.

## Deferred by agreement

Multi-note batching and merging new recordings into existing maps remain deferred.

## Known behavior

Qwen3 4B is the default privacy model and still needs careful preview review. Qwen3 1.7B
is an optional cleanup trial. Qwen3.5 2B is retired. PNG exports the visible map area with
controls. Original recordings/transcripts remain local; approved redacted previews go to Gemini.
