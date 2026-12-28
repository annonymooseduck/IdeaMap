package com.hinz.ideamap.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.IdeaMapDatabase
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.merge.MapMerge
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.SentenceSpan
import com.hinz.ideamap.stt.TimedSection
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RecordingSplitPhoneTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun followsBaseAndMergedSourcesIntoMainAudio() = verifyRecordingDetail(checkPlaybackFollow = false)

    @Test
    fun followsPlaybackAndResumesAfterManualScroll() = verifyRecordingDetail(checkPlaybackFollow = true)

    @Test
    fun followsSentencesInsideOneSectionAndResumesAfterManualScroll() =
        verifyRecordingDetail(checkPlaybackFollow = true, sentenceFollow = true)

    private fun verifyRecordingDetail(checkPlaybackFollow: Boolean, sentenceFollow: Boolean = false): Unit = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val baseId = UUID.randomUUID().toString()
        val mergedId = UUID.randomUUID().toString()
        val baseName = "Fixture Cedar " + baseId.take(8)
        val mergedName = "Fixture Juniper " + mergedId.take(8)
        val baseQuote = "Put a cedar box beside the workshop door."
        val advancingQuote = "The team checks the lantern and marks the rehearsal path before the next group arrives."
        val resumeQuote = "Write the next fictional rehearsal steps on the blue card beside the door."
        val mergedQuote = "Put a brass bell on the juniper shelf."
        val supportQuote = "The cedar box should remain by the workshop door."
        val rate = 16_000

        suspend fun seed(id: String, name: String, passages: List<Pair<Int, String>>, newest: Boolean = false): String {
            var startSeconds = 0
            val sections = passages.map { (endSeconds, text) ->
                val sentences = if (sentenceFollow && text == "$advancingQuote $resumeQuote") listOf(
                    SentenceSpan(9L * rate, 12L * rate, 0, advancingQuote.length),
                    SentenceSpan(12L * rate + rate / 2, endSeconds * rate.toLong(), advancingQuote.length + 1, text.length),
                ) else null
                TimedSection(text, startSeconds * rate.toLong(), endSeconds * rate.toLong(), sentences)
                    .also { startSeconds = endSeconds }
            }
            val audio = File(context.filesDir, "recordings/" + id + ".wav")
            val frames = sections.last().end
            val transcript = sections.joinToString("\n\n") { it.text }
            database.sessions().insert(Session(
                id, System.currentTimeMillis() + if (newest) 2_000L else 0L,
                audio.path, rate, frames * 1_000 / rate, RecordingStatus.RECORDED,
                rawTranscript = transcript, transcriptionStatus = TranscriptionStatus.DONE, name = name,
            ))
            check(audio.parentFile!!.isDirectory || audio.parentFile!!.mkdirs())
            audio.writeBytes(WavFile.header(rate, frames * 2) + ByteArray((frames * 2).toInt()))
            AudioLinks.save(audio, rate, sections)
            val fine = sections.flatMap { section ->
                if (section.sentences == null) listOf(section) else listOf(
                    TimedSection(advancingQuote, section.start, 16L * rate),
                    TimedSection(resumeQuote, 16L * rate, section.end),
                )
            }
            AudioLinks.save(audio, rate, fine, fine = true)
            database.cleanup().save(CleanupResult(id, status = "DONE", input = transcript, cleanText = transcript))
            return transcript
        }

        try {
            val baseOpening = "Arrange three stools before the fictional rehearsal."
            val extraParagraphs = (1..8).joinToString("\n\n") { index ->
                "Fictional rehearsal instruction $index. Check the equipment by the door, leave the main aisle clear, and keep the lantern beside the marked stool."
            }
            val baseDuration = if (checkPlaybackFollow) 29_000 else 17_000
            val baseSections = if (sentenceFollow) listOf(
                3 to "$baseOpening\n\n$extraParagraphs",
                9 to baseQuote,
                23 to "$advancingQuote $resumeQuote",
                29 to "Leave the lantern by the window afterwards.\n\n$extraParagraphs",
            ) else if (checkPlaybackFollow) listOf(
                3 to "$baseOpening\n\n$extraParagraphs",
                9 to baseQuote,
                12 to advancingQuote,
                23 to resumeQuote,
                29 to "Leave the lantern by the window afterwards.\n\n$extraParagraphs",
            ) else listOf(
                3 to baseOpening,
                9 to baseQuote,
                17 to "Leave the lantern by the window afterwards.",
            )
            val base = seed(baseId, baseName, baseSections, newest = true)
            val merged = seed(mergedId, mergedName, listOf(
                8 to "The fictional rehearsal continues on Tuesday.",
                15 to mergedQuote,
                27 to supportQuote,
            ))
            val longNote = "Check the fictional rehearsal equipment before opening the room. ".repeat(24)
            val map = """{"title":"Fictional rehearsal","summary":"Fixture map","suggested_layout":"mind_map",
                "nodes":[{"id":"root","label":"Cedar box","tier":0,"parent_id":null,"tags":[],"source_quote":"BASE_QUOTE","detail":NODE_DETAIL}],
                "cross_links":[],"gaps":[]}""".replace("BASE_QUOTE", baseQuote).replace("NODE_DETAIL", JSONObject.quote(longNote))
            database.redactions().insert(RedactionDraft(baseId, "fixture-base", base, base, "{}",
                state = "SUCCEEDED", resultJson = map))
            database.redactions().insert(RedactionDraft(mergedId, "fixture-merge", merged, merged, "{}", state = "PREVIEW"))
            val target = app.merges.target(baseId)
            val review = app.merges.prepare(target, mergedId)
            val proposal = """{"changes":[{"kind":"add","target":"N1","label":"Brass bell",
                "detail":"Put it on the shelf","quote":"MERGED_QUOTE"},
                {"kind":"support","target":"N1","label":"","detail":"","quote":"SUPPORT_QUOTE"}]}"""
                .replace("MERGED_QUOTE", mergedQuote).replace("SUPPORT_QUOTE", supportQuote)
            app.merges.apply(review, MapMerge.parse(proposal, review.payload, target.map, review.transcript))
            assertEquals(listOf(mergedId), app.merges.target(baseId).sourceIds)

            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                await("portrait orientation") { orientation(scenario) == Configuration.ORIENTATION_PORTRAIT }
                click(baseName)
                choosePanes(setOf("Map", "Transcript"))
                awaitMap(scenario)
                assertEmbeddedMapFits(scenario)
                selectNode(scenario, "Cedar box")
                assertTranscriptFollow(scenario, "00:03", baseQuote)
                assertEquals("No pinned source banner remains", null, find("Back to source"))
                if (checkPlaybackFollow) {
                    showInAudio(scenario, "Cedar box")
                    awaitLabel("Choose source audio")
                    click(baseName + "\n" + baseQuote)
                    awaitTimeline(baseDuration, 3_000..3_000)
                    choosePanes(setOf("Transcript", "Audio"))
                    click("Play recording")
                    awaitLabel("Pause")
                    awaitTimeline(baseDuration, 9_000..11_999)
                    assertTranscriptFollow(scenario, "00:09", advancingQuote)
                    await("the advanced passage is marked as current audio") {
                        currentAudioPassage(advancingQuote, sentenceFollow) != null
                    }
                    assertEquals("Programmatic audio-follow does not pause itself", null, find("Resume following audio"))
                    swipeTranscript(advancingQuote)
                    awaitLabel("Resume following audio")
                    // Let playback cross 00:12 without scrolling the transcript to reveal the seek bar.
                    SystemClock.sleep(3_200)
                    awaitLabel("Resume following audio")
                    assertEquals("Auto-scroll stayed paused as audio reached the next passage", null, currentAudioPassage(resumeQuote, sentenceFollow))
                    click("Resume following audio")
                    await("resuming scrolls the current audio passage into view") {
                        find("Resume following audio") == null && currentAudioPassage(resumeQuote, sentenceFollow) != null
                    }
                    Log.i("IdeaMapPhoneCheck", "Audio followed the next passage, paused on a transcript swipe, and resumed to the current passage")
                    return@use
                }
                assertCompactMapAndScroll(scenario)
                Log.i("IdeaMapPhoneCheck", "Checkbox split showed a fitted embedded map and independently scrollable note in portrait")

                val portraitBounds = viewBounds(scenario)
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                await("landscape orientation") { orientation(scenario) == Configuration.ORIENTATION_LANDSCAPE }
                awaitMap(scenario)
                assertEmbeddedMapFits(scenario)
                val mapAfterRotation = viewBounds(scenario)
                scenario.onActivity { activity ->
                    assertTrue(
                        "The embedded map remains visible after rotation",
                        activity.findViewById<WebView>(R.id.map_web)?.isShown == true,
                    )
                }
                assertTrue(
                    "The embedded viewport changed size after rotation",
                    portraitBounds.width() != mapAfterRotation.width() ||
                        portraitBounds.height() != mapAfterRotation.height(),
                )
                selectNode(scenario, "Cedar box")
                val transcriptBounds = awaitLabel("Transcript").let { Rect().also(it::getBoundsInScreen) }
                val mapBounds = viewBounds(scenario)
                assertTrue("The landscape panes should be side by side", transcriptBounds.left >= mapBounds.right - 2)
                Log.i("IdeaMapPhoneCheck", "Checkbox split showed the embedded map fitted and side by side in landscape")

                var mapBefore: WebView? = null
                scenario.onActivity { mapBefore = it.findViewById(R.id.map_web) }
                showInAudio(scenario, "Cedar box")
                awaitLabel("Choose source audio")
                click(baseName + "\n" + baseQuote)
                awaitLabel("Play recording")
                awaitTimeline(baseDuration, 3_000..3_000)
                awaitLabel("Restore split arrangement")
                scenario.onActivity {
                    assertTrue(
                        "Audio seeking keeps the compact player beside the embedded map",
                        it.findViewById<WebView>(R.id.map_web) === mapBefore && mapBefore?.isShown == true,
                    )
                }
                Log.i("IdeaMapPhoneCheck", "Fictional base source sought to 00:03 in compact audio")

                click("Play recording")
                awaitLabel("Pause")
                click("Restore split arrangement")
                awaitMap(scenario)
                selectNode(scenario, "Brass bell")
                awaitLabel("Source recording · " + mergedName)
                assertTranscriptFollow(scenario, "00:08", mergedQuote)
                assertEquals("No pinned merged-source banner remains", null, find("Back to source"))
                showInAudio(scenario, "Brass bell")
                awaitLabel("Source recording · " + mergedName)
                click("Original")
                awaitLabel("Audio")
                awaitLabel("Pause")
                awaitTimeline(baseDuration, 0..1_000)
                click("Restore split arrangement")
                awaitMap(scenario)
                selectNode(scenario, "Brass bell")
                showInAudio(scenario, "Brass bell")
                awaitLabel("Source recording · " + mergedName)
                awaitLabel("Pause")
                awaitTimeline(27_000, 8_000..8_999)
                click("Pause")
                Log.i("IdeaMapPhoneCheck", "Compact audio switched from original to merged source while playing")
                click("Restore split arrangement")
                awaitMap(scenario)
                selectNode(scenario, "Cedar box")
                showInAudio(scenario, "Cedar box")
                awaitLabel("Choose source audio")
                click(mergedName + "\n" + supportQuote)
                awaitTimeline(27_000, 15_000..15_000)
                awaitLabel("Restore split arrangement")
                Log.i("IdeaMapPhoneCheck", "Compact shared timeline verified the selected merged source offset")

                choosePanes(setOf("Map", "Audio"))
                awaitMap(scenario)
                awaitLabel("Play recording")
                awaitLabel("Source recording · " + mergedName)
                scenario.onActivity {
                    assertTrue("Map and compact audio remain together", it.findViewById<WebView>(R.id.map_web)?.isShown == true)
                }
                Log.i("IdeaMapPhoneCheck", "Checkbox Map and Audio pair used compact controls")

                choosePanes(setOf("Transcript", "Audio"))
                awaitLabel("Play recording")
                awaitLabel("Source recording · " + mergedName)
                scenario.onActivity {
                    assertEquals("Transcript and compact Audio do not attach a hidden map", null, it.findViewById<WebView>(R.id.map_web))
                }
                Log.i("IdeaMapPhoneCheck", "Checkbox Transcript and Audio pair used compact controls")

                choosePanes(setOf("Map", "Transcript", "Audio"))
                awaitMap(scenario)
                awaitLabel("Transcript")
                awaitLabel("Play recording")
                awaitLabel("Source recording · " + mergedName)
                scenario.onActivity {
                    assertTrue("All three panes keep the map visible", it.findViewById<WebView>(R.id.map_web)?.isShown == true)
                }
                assertEmbeddedMapFits(scenario)
                assertPaneSelection(setOf("Map", "Transcript", "Audio"))
                assertAllThreePaneOrder(scenario, Configuration.ORIENTATION_LANDSCAPE)
                Log.i("IdeaMapPhoneCheck", "All three panes showed Map, Transcript, and compact Audio in landscape")

                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                await("portrait with three panes") { orientation(scenario) == Configuration.ORIENTATION_PORTRAIT }
                awaitMap(scenario)
                assertEmbeddedMapFits(scenario)
                assertPaneSelection(setOf("Map", "Transcript", "Audio"))
                bringIntoView("Transcript", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                bringIntoView("Transcript")
                awaitLabel("Transcript")
                bringIntoView("Play recording", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                bringIntoView("Play recording")
                awaitLabel("Play recording")
                Log.i("IdeaMapPhoneCheck", "All three selected panes and fitted map survived rotation to portrait")

                repeat(3) {
                    choosePanes(setOf("Map"))
                    awaitMap(scenario)
                    await("native WebView focus before removing Map") {
                        var focused = false
                        scenario.onActivity { activity ->
                            val web = activity.findViewById<WebView>(R.id.map_web)
                            if (web != null && web.hasWindowFocus()) {
                                web.isFocusableInTouchMode = true
                                web.requestFocus()
                                focused = web.hasFocus()
                            }
                        }
                        focused
                    }
                    choosePanes(setOf("Transcript", "Audio"))
                    awaitLabel("Transcript")
                    bringIntoView("Play recording")
                    awaitLabel("Play recording")
                    scenario.onActivity { activity ->
                        assertEquals("Map was removed after applying the layout", null, activity.findViewById<WebView>(R.id.map_web))
                    }
                }
                Log.i("IdeaMapPhoneCheck", "Focused Map switched to Transcript and Audio three times")

                choosePanes(setOf("Transcript"))
                bringIntoView("Transcript", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                awaitLabel("Transcript")
                await("base transcript text or its return action is visible") {
                    find(baseOpening) != null || find("Return to original transcript") != null
                }
                if (find("Return to original transcript") != null) click("Return to original transcript")
                await("base transcript replaces the merged recording") {
                    find(baseOpening) != null && find("Source recording · " + mergedName) == null
                }
                assertEquals("No pinned advanced tools shortcut remains", null, find("Advanced tools"))
                bringIntoView("Saved draft · available after restart")
                awaitLabel("Saved draft · available after restart")
                bringIntoView("Show advanced tools")
                val advanced = awaitLabel("Show advanced tools")
                find("Saved draft · available after restart")?.let { draft ->
                    val draftBounds = Rect().also(draft::getBoundsInScreen)
                    val advancedBounds = Rect().also(advanced::getBoundsInScreen)
                    assertTrue("The advanced tools button is below the saved draft", advancedBounds.top >= draftBounds.bottom)
                }
                click("Show advanced tools")
                bringIntoView("Review repetitions", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                bringIntoView("Review repetitions")
                awaitLabel("Review repetitions")
                bringIntoView("Hide advanced tools")
                awaitLabel("Hide advanced tools")
                bringIntoView("Copy debug report")
                awaitLabel("Copy debug report")
                Log.i("IdeaMapPhoneCheck", "Advanced cleanup tools are at the bottom after the saved selection")

                choosePanes(setOf("Map", "Transcript"))
                awaitMap(scenario)
                await("compact Full-width map action") {
                    javascript(scenario, """(() => {
                        const open = document.getElementById('full-width');
                        if (!open || open.hidden) return false;
                        open.click();
                        return true;
                    })()""") == "true"
                }
                awaitLabel("← Recording")
                click("← Recording")
                awaitMap(scenario)
                Log.i("IdeaMapPhoneCheck", "Compact full-width action opened and returned from the full-width viewer")
            }
        } finally {
            try {
                app.repository.delete(baseId)
            } finally {
                try {
                    app.repository.delete(mergedId)
                } finally {
                    app.clearMapViews(baseId)
                    app.clearMapViews(mergedId)
                    database.close()
                }
            }
        }
    }

    private fun assertTranscriptFollow(
        scenario: ActivityScenario<MainActivity>,
        timestamp: String,
        quote: String,
    ) {
        val title = awaitLabel("Transcript").let { Rect().also(it::getBoundsInScreen) }
        val portrait = orientation(scenario) == Configuration.ORIENTATION_PORTRAIT
        fun isInTranscript(bounds: Rect) = if (portrait) bounds.top >= title.bottom - 2 else bounds.left >= title.left
        val time = awaitTranscriptText(timestamp, ::isInTranscript)
        val passage = awaitTranscriptText(quote, ::isInTranscript)
        assertTrue("Inline source timestamp is visible under Transcript", time.top >= title.bottom - 2)
        assertTrue("The selected source passage is visible under Transcript", passage.top >= title.bottom - 2)
    }

    private fun awaitTranscriptText(label: String, inTranscript: (Rect) -> Boolean): Rect {
        var bounds = Rect()
        await("visible transcript text " + label) {
            bounds = matchingTextBounds(label).firstOrNull(inTranscript) ?: return@await false
            true
        }
        return bounds
    }

    private fun matchingTextBounds(label: String): List<Rect> {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        val matches = mutableListOf<Rect>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.isVisibleToUser && node.text?.toString() == label) {
                matches += Rect().also(node::getBoundsInScreen)
            }
            for (index in 0 until node.childCount) visit(node.getChild(index))
        }
        visit(automation.rootInActiveWindow)
        return matches
    }

    private fun currentAudioPassage(label: String, sentence: Boolean): AccessibilityNodeInfo? {
        val marker = if (sentence) "Current audio sentence" else "Current audio passage"
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && node.text?.toString() == label) {
                var ancestor: AccessibilityNodeInfo? = node
                repeat(6) {
                    if (ancestor?.stateDescription?.toString() == marker) return node
                    ancestor = ancestor?.parent
                }
            }
            for (index in 0 until node.childCount) visit(node.getChild(index))?.let { return it }
            return null
        }
        return visit(automation.rootInActiveWindow)
    }

    private fun swipeTranscript(visiblePassage: String) {
        val heading = awaitLabel("Transcript").let { Rect().also(it::getBoundsInScreen) }
        val player = awaitLabel("Pause").let { Rect().also(it::getBoundsInScreen) }
        val passage = awaitLabel(visiblePassage).let { Rect().also(it::getBoundsInScreen) }
        val viewport = Rect(passage.left, heading.bottom + 4, passage.right, player.top - 4)
        assertTrue("The transcript pane has room for a real scroll gesture: $viewport", viewport.height() >= 100 && viewport.width() >= 30)
        val x = viewport.centerX().toFloat()
        val startY = (viewport.top + 18).toFloat()
        val endY = (viewport.bottom - 18).toFloat()
        val downAt = SystemClock.uptimeMillis()
        fun touch(action: Int, y: Float) {
            val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0)
            try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
        }
        touch(MotionEvent.ACTION_DOWN, startY)
        for (step in 1..6) {
            SystemClock.sleep(24)
            touch(MotionEvent.ACTION_MOVE, startY + (endY - startY) * step / 6)
        }
        touch(MotionEvent.ACTION_UP, endY)
        await("a user swipe moves the transcript and pauses following") {
            val bounds = find(visiblePassage)?.let { Rect().also(it::getBoundsInScreen) }
            find("Resume following audio") != null &&
                (bounds == null || bounds.top > passage.top + 36)
        }
    }

    private fun assertPaneSelection(labels: Set<String>) {
        bringIntoView("Split view", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        click("Split view")
        awaitLabel("Apply")
        for (label in listOf("Map", "Transcript", "Audio")) {
            val selected = checkbox(label)?.isChecked
            assertEquals("Pane selection after rotation for " + label, label in labels, selected)
        }
        click("Cancel")
    }

    private fun assertAllThreePaneOrder(scenario: ActivityScenario<MainActivity>, orientation: Int) {
        bringIntoView("Transcript")
        bringIntoView("Play recording")
        var geometry = ""
        try {
            await("all-three pane geometry") {
                val transcriptNode = find("Transcript") ?: return@await false
                val audioNode = find("Play recording") ?: return@await false
                val transcript = Rect().also(transcriptNode::getBoundsInScreen)
                val audio = Rect().also(audioNode::getBoundsInScreen)
                val map = viewBounds(scenario)
                geometry = "map=$map, transcript=$transcript, audio=$audio"
                audio.top >= transcript.bottom - 2 && when (orientation) {
                    Configuration.ORIENTATION_LANDSCAPE ->
                        transcript.left >= map.right - 2 && audio.left >= map.right - 2
                    Configuration.ORIENTATION_PORTRAIT -> transcript.top >= map.bottom - 2
                    else -> false
                }
            }
        } catch (_: IllegalStateException) {
            error("All-three pane geometry did not settle. " + geometry)
        }
    }

    private fun assertCompactMapAndScroll(scenario: ActivityScenario<MainActivity>) {
        val script = """(() => {
            const visible = element => element.getClientRects().length > 0;
            const controls = [...document.querySelectorAll('nav > *')].filter(visible).map(element => element.id);
            const detail = document.getElementById('detail');
            if (controls.join(',') !== 'layout,full-width' || document.getElementById('layout').getAttribute('aria-label') !== 'Map type' || document.getElementById('suggested') ||
                !visible(detail) || detail.scrollHeight <= detail.clientHeight ||
                document.getElementById('map').getBoundingClientRect().height <= 0) return '';
            const {left, top, right, bottom} = detail.getBoundingClientRect();
            return [left, top, right, bottom, innerWidth].join('|');
        })()"""
        var target = Rect()
        await("visible compact node note with room for a swipe") {
            val css = javascript(scenario, script)?.removeSurrounding("\"")
                ?.split('|')?.mapNotNull { it.toDoubleOrNull() }.orEmpty()
            if (css.size != 5 || css[4] <= 0) return@await false
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.map_web) ?: return@onActivity
                val visible = Rect()
                if (!web.getLocalVisibleRect(visible)) return@onActivity
                val location = IntArray(2).also(web::getLocationOnScreen)
                val scale = web.width / css[4]
                visible.offset(location[0], location[1])
                val detail = Rect(
                    location[0] + (css[0] * scale).toInt(), location[1] + (css[1] * scale).toInt(),
                    location[0] + (css[2] * scale).toInt(), location[1] + (css[3] * scale).toInt(),
                )
                if (detail.intersect(visible)) target = detail
            }
            target.width() > 0 && target.height() >= 60
        }
        val downAt = SystemClock.uptimeMillis()
        val x = target.exactCenterX()
        val startY = target.bottom - target.height() * .2f
        val endY = target.top + target.height() * .2f
        fun touch(action: Int, y: Float) {
            val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0)
            try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
        }
        touch(MotionEvent.ACTION_DOWN, startY)
        for (step in 1..6) {
            SystemClock.sleep(24)
            touch(MotionEvent.ACTION_MOVE, startY + (endY - startY) * step / 6)
        }
        touch(MotionEvent.ACTION_UP, endY)
        await("the selected-node note scrolled in response to a swipe") {
            javascript(scenario, "document.getElementById('detail').scrollTop > 0") == "true"
        }
    }

    private fun choosePanes(labels: Set<String>) {
        bringIntoView("Split view", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        click("Split view")
        awaitLabel("Apply")
        for (label in listOf("Map", "Transcript", "Audio")) {
            setPaneChecked(label, label in labels)
        }
        click("Apply")
        instrumentation.waitForIdleSync()
    }

    private fun setPaneChecked(label: String, wanted: Boolean) {
        await("checkbox " + label) {
            val box = checkbox(label) ?: return@await false
            if (box.isChecked == wanted) true
            else box.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private fun checkbox(label: String): AccessibilityNodeInfo? {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        fun findTarget(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && node.text?.toString() == label) {
                var row: AccessibilityNodeInfo? = node
                repeat(5) {
                    if (row?.isCheckable == true) return row
                    row = row?.parent
                }
            }
            for (index in 0 until node.childCount) findTarget(node.getChild(index))?.let { return it }
            return null
        }
        return findTarget(automation.rootInActiveWindow)
    }

    private fun assertEmbeddedMapFits(scenario: ActivityScenario<MainActivity>) {
        val script = """(() => {
            const svg = document.getElementById('map');
            if (!svg) return 'missing';
            const viewport = svg.getBoundingClientRect();
            const links = [...svg.querySelectorAll('.markmap-node a')];
            const visible = links.filter(link => {
                const node = link.getBoundingClientRect();
                const left = Math.max(viewport.left, 0, node.left);
                const right = Math.min(viewport.right, window.innerWidth, node.right);
                const top = Math.max(viewport.top, 0, node.top);
                const bottom = Math.min(viewport.bottom, window.innerHeight, node.bottom);
                const width = Math.max(0, right - left);
                const height = Math.max(0, bottom - top);
                return node.width > 0 && node.height > 0 && width > 0 && height > 0 && link.textContent.trim().length > 0 &&
                    width >= Math.min(24, node.width * 0.5) &&
                    height >= Math.min(12, node.height * 0.5) &&
                    width * height >= node.width * node.height * 0.5;
            }).length;
            return [Math.round(viewport.width), Math.round(viewport.height), links.length, visible].join('|');
        })()"""
        var status = ""
        var visibleOnScreen = Rect()
        try {
            await("readable embedded map node", 12_000) {
                status = javascript(scenario, script)?.removeSurrounding("\"").orEmpty()
                val fields = status.split("|").map { it.toIntOrNull() ?: 0 }
                if (fields.size != 4 || fields.any { it <= 0 }) return@await false
                scenario.onActivity {
                    val visible = Rect()
                    it.findViewById<WebView>(R.id.map_web)?.getGlobalVisibleRect(visible)
                    visibleOnScreen = visible
                }
                !visibleOnScreen.isEmpty
            }
        } catch (_: IllegalStateException) {
            error("Embedded map viewport, linked nodes and visible nodes: " + status +
                ". Android visible map bounds: " + visibleOnScreen)
        }
    }

    private fun orientation(scenario: ActivityScenario<MainActivity>): Int {
        var orientation = Configuration.ORIENTATION_UNDEFINED
        scenario.onActivity { orientation = it.resources.configuration.orientation }
        return orientation
    }

    private fun viewBounds(scenario: ActivityScenario<MainActivity>): Rect {
        val bounds = Rect()
        scenario.onActivity {
            val web = it.findViewById<WebView>(R.id.map_web)
            val location = IntArray(2)
            web.getLocationOnScreen(location)
            bounds.set(location[0], location[1], location[0] + web.width, location[1] + web.height)
        }
        check(!bounds.isEmpty) { "The fictional map viewport is not visible" }
        return bounds
    }

    private fun awaitMap(scenario: ActivityScenario<MainActivity>) {
        try {
            await("embedded fictional map renderer", 25_000) {
                javascript(scenario, "document.documentElement.dataset.ready === 'true'") == "true"
            }
        } catch (failure: IllegalStateException) {
            var viewState = ""
            scenario.onActivity {
                val view = it.findViewById<WebView>(R.id.map_web)
                val status = it.findViewById<TextView>(R.id.map_status)?.text?.toString().orEmpty()
                val code = Regex("^MAP_[A-Z]+").find(status)?.value ?: "none"
                viewState = "web=" + (view != null) + " shown=" + (view?.isShown == true) + " statusCode=" + code
            }
            error("Embedded fixture renderer unavailable: " + viewState + " mapTab=" + (find("Map") != null))
        }
    }

    private fun selectNode(scenario: ActivityScenario<MainActivity>, label: String) {
        val quoted = JSONObject.quote(label)
        await("fixture node selection") {
            javascript(scenario, """(() => {
                const node = Array.from(document.querySelectorAll('#map a')).find(a => a.textContent.trim() === $quoted);
                if (!node) return false;
                node.click();
                return document.getElementById('node-label').textContent === $quoted;
            })()""") == "true"
        }
    }

    private fun showInAudio(scenario: ActivityScenario<MainActivity>, label: String) {
        selectNode(scenario, label)
        await("Show in Audio on the selected fixture node") {
            javascript(scenario, """(() => {
                const action = document.getElementById('play-source');
                if (!action || action.hidden || action.textContent !== 'Show in Audio') return false;
                action.click();
                return true;
            })()""") == "true"
        }
    }

    private fun javascript(scenario: ActivityScenario<MainActivity>, code: String): String? {
        val answer = CompletableFuture<String?>()
        scenario.onActivity {
            val web = it.findViewById<WebView>(R.id.map_web)
            if (web == null || !web.isShown) answer.complete(null)
            else web.evaluateJavascript(code) { result -> answer.complete(result) }
        }
        return answer.get(2, TimeUnit.SECONDS)
    }

    private fun await(description: String, millis: Long = 8_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + millis
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        error("Missing fixture state: " + description)
    }

    private fun awaitLabel(label: String): AccessibilityNodeInfo {
        var matched: AccessibilityNodeInfo? = null
        await(label) { matched = find(label); matched != null }
        return checkNotNull(matched)
    }

    private fun click(label: String) {
        await("action " + label) {
            var node = find(label)
            while (node != null) {
                if (node.isClickable && node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return@await true
                }
                node = node.parent
            }
            false
        }
        instrumentation.waitForIdleSync()
    }

    private fun awaitTimeline(durationMs: Int, positions: IntRange) {
        fun read(node: AccessibilityNodeInfo?): Int? {
            if (node == null) return null
            val range = node.rangeInfo
            if (node.isVisibleToUser && range != null && range.max.toInt() == durationMs) {
                return range.current.toInt()
            }
            for (index in 0 until node.childCount) read(node.getChild(index))?.let { return it }
            return null
        }
        val label = duration(positions.first.toLong())
        bringIntoView(label)
        var lastPosition: Int? = null
        try {
            await("timeline cursor") {
                val automation = instrumentation.uiAutomation
                if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
                lastPosition = read(automation.rootInActiveWindow)
                lastPosition?.let { it in positions } == true
            }
        } catch (failure: IllegalStateException) {
            error("Fixture timeline " + durationMs + " ms expected " + positions + ", observed " + lastPosition)
        }
    }

    private fun bringIntoView(label: String, action: Int = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
        repeat(5) {
            if (find(label) != null) return
            fun scrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (node == null || node.className?.toString() == "android.webkit.WebView") return null
                if (node.isVisibleToUser && node.actionList.any { it.id == action }) return node
                for (index in 0 until node.childCount) scrollable(node.getChild(index))?.let { return it }
                return null
            }
            val container = scrollable(instrumentation.uiAutomation.rootInActiveWindow) ?: return
            if (!container.performAction(action)) return
            SystemClock.sleep(250)
        }
    }

    private fun find(label: String): AccessibilityNodeInfo? {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) {
                return node
            }
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        return visit(automation.rootInActiveWindow)
    }
}
