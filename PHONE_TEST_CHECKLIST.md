# IdeaMap — manual acceptance after 0.9.11

0.9.11 is installed on the Samsung phone. Automated recording recovery, migration,
key storage, navigation, first-name review, all seven layouts, answers, audio indexing,
playback and Downloads exports passed their checks. The owner previously confirmed
actual source-audio replay and an end-to-end restored map.

## 0.9.11 missing privacy-model state

- [x] Missing/incomplete selected models show an explicit download action. Installed
  models show Prepare/Rebuild. Switching models after a simulated RAM failure and
  reopening retained the correct action in the phone test.
- [x] 1.7B downloaded and verified on the phone with the owner's approval.
- [ ] Real 1.7B scan acceptance: FAILED on this note due to an invalid name entry after
  local retries (about 11.8 seconds; 4,104 MB highest sampled PSS under instrumentation).
  The preview remains scan_failed and unsent. Review model output rather than bypassing
  validation. Try 4B when RAM permits if the smaller scan continues to fail.

## 0.9.10 open questions

- [x] Unsupported older questions show a review label. Their saved answer and resolved
  state survived reopening and export in the phone fixture. Existing answer indices stay intact.
- [ ] Generate a new map through the normal approved-preview flow. Describe features
  without asking about their implementation, then state one explicit unresolved choice.
  Expect only that passage, in your own wording, under open questions. An empty list is valid.
- [ ] Check that no already-answered or unrelated passage was classified as unresolved.
  Verbatim wording alone does not prove that a decision is still open.

## 0.9.9 local result recovery

- [x] The existing six-node failed response was recovered locally and reopened. Only tier
  values changed; original request metadata, transcript and replacement key were preserved.
  No new Google request was made. Other retained failures offer Map → Recover saved result locally.
- [ ] Confirm the recovered structure and source wording are what you expect. A corrected
  numeric tier does not fix invented map content or open questions.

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

See the separate merge and batching checks below.

## Known behavior

Qwen3 4B is the default privacy model and still needs careful preview review. Qwen3 1.7B
is an optional cleanup trial. Qwen3.5 2B is retired. PNG exports the visible map area with
controls. Original recordings/transcripts remain local; approved redacted previews go to Gemini.

## Merge two fictional recordings

### Recording 1

“The Lantern Workshop will be in the community room. We need six folding chairs for the workshop. We still need to decide who will unlock the room.”

Save the transcript and create its map. Before continuing, check that the map includes the chairs and the open question about unlocking the room.

### Recording 2

“We still need six folding chairs for the Lantern Workshop. Jules will unlock the community room. Put a tool rack by the side door so people can return their tools.”

Save the transcript. From the first map, open **More → Add recording** and choose the second recording.

- Prepare or reuse the second recording’s privacy scan. Review the existing map context and new recording together. Hide any private detail that is still visible.
- Send for a proposal. Check that the chairs get another source, the tool rack appears as a new branch, and the unlocking question is offered as a resolution supported by the second recording.
- Select the changes you want and apply them. Open the chairs branch and play each matching source. Open **More → Open questions** to check the resolution and its evidence.
- Close and reopen the map. Check that the changes are still there. Use **More → Undo latest merge** and confirm the original map and question return. Check that the second recording still opens by itself.

You can use an existing fictional map for the first recording. Sending for a proposal uses one Gemini request. You can leave the review or proposal screen without applying changes.


## Batch separate maps

1. Open **Batch maps** from the recording list. Select two fictional recordings without maps.
2. Tap **Prepare selected**. Untranscribed recordings process one at a time. Open **Review transcript** and save the text for each new transcript.
3. Return to **Batch maps** and tap **Prepare selected** to run the privacy scans. Review each finished preview and use the regular **Approve and queue** action for each recording you want to send.
4. Confirm each successful recording opens its own map. If a recording fails, use its retry or review action. Check that the other recording keeps its progress.
5. Leave and reopen the batch screen. Confirm it remembers the selected recordings and shows their current states.

**Pause batch** lets the current local step finish and stops the rest from starting. Approved requests already in the send queue follow the normal queue rules.
