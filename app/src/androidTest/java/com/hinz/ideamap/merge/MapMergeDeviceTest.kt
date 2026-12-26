package com.hinz.ideamap.merge

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.widget.SeekBar
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.*
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.render.MindMapActivity
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.TimedSection
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MapMergeDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun appliesOneRecordingWithTwoSourcesAndRestoresTheOriginalAfterUndo(): Unit = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val firstName = "Fictional workshop plan " + first.take(8)
        val secondName = "Fictional workshop follow-up " + second.take(8)
        val question = "We still need to decide who waters the garden."
        val baseQuote = "The workshop needs more chairs."
        val nextQuote = "The chairs are still needed for the workshop."
        val answer = "Jules will water the garden."
        val newIdea = "Put a tool rack by the door."
        val followUpOpening = "A fictional follow-up begins here."
        val baseText = "$baseQuote $question"
        val secondText = "$followUpOpening $nextQuote $answer $newIdea"
        val rate = 16_000
        fun section(text: String, startSeconds: Int, endSeconds: Int) =
            TimedSection(text, startSeconds * rate.toLong(), endSeconds * rate.toLong())
        val json = """{"title":"Fictional garden workshop","summary":"Plan","suggested_layout":"mind_map",
            "nodes":[{"id":"root","label":"Workshop","tier":0,"parent_id":null,"tags":[],"source_quote":"$baseQuote"}],
            "cross_links":[],"gaps":[{"about_node":"root","question":"$question"}]}"""
        suspend fun seed(id: String, name: String, text: String, sections: List<TimedSection>) {
            val file = File(context.filesDir, "recordings/$id.wav")
            val frames = sections.last().end
            database.sessions().insert(Session(id, System.currentTimeMillis(), file.path, rate, frames * 1_000 / rate,
                RecordingStatus.RECORDED, rawTranscript = text, transcriptionStatus = TranscriptionStatus.DONE, name = name))
            check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
            file.writeBytes(WavFile.header(rate, frames * 2) + ByteArray((frames * 2).toInt()))
            AudioLinks.save(file, rate, sections)
            AudioLinks.save(file, rate, sections, fine = true)
            database.cleanup().save(CleanupResult(id, status = "RAW", input = text, cleanText = text))
        }
        try {
            seed(first, firstName, baseText, listOf(section(baseQuote, 0, 4), section(question, 4, 7)))
            seed(second, secondName, secondText, listOf(
                section(followUpOpening, 0, 1), section(nextQuote, 1, 6),
                section(answer, 6, 12), section(newIdea, 12, 15),
            ))
            database.redactions().insert(RedactionDraft(first, "base", baseText, baseText, "{}",
                state = "SUCCEEDED", resultJson = json))
            database.redactions().insert(RedactionDraft(second, "second", secondText, secondText, "{}", state = "PREVIEW"))
            ActivityScenario.launch<MergeMapActivity>(Intent(context, MergeMapActivity::class.java)
                .putExtra(MergeMapActivity.TARGET, first)).use {
                click(secondName)
                click("Prepare merge preview")
                waitFor("Review what goes to Google")
                waitFor("Existing map context")
                assertNull("A merge preview must not modify the saved map", app.merges.target(first).latest)
            }
            val target = app.merges.target(first)
            val review = app.merges.prepare(target, second)
            assertFalse(review.payload.context.contains(baseQuote))
            val fixture = """{"changes":[
                {"kind":"support","target":"N1","label":"","detail":"","quote":"$nextQuote"},
                {"kind":"resolve","target":"Q1","label":"","detail":"","quote":"$answer"},
                {"kind":"add","target":"N1","label":"Tool rack","detail":"By the door","quote":"$newIdea"}
            ]}"""
            val changes = MapMerge.parse(fixture, review.payload, target.map, review.transcript)
            app.merges.apply(review, changes)
            val merged = app.merges.target(first)
            assertEquals(listOf(second), merged.sourceIds)
            assertEquals(2, JSONObject(merged.map.json).getJSONArray("nodes").length())
            assertEquals(answer, merged.map.resolutions[0]?.quote)
            assertTrue(runCatching { app.merges.apply(review, changes) }.isFailure)

            ActivityScenario.launch<MindMapActivity>(Intent(context, MindMapActivity::class.java)
                .putExtra(MindMapActivity.SESSION_ID, first)).use { scenario ->
                val deadline = System.currentTimeMillis() + 20_000
                var ready = false
                while (!ready && System.currentTimeMillis() < deadline) {
                    scenario.onActivity { ready = it.findViewById<TextView>(R.id.map_status).text.toString().startsWith("Offline map") }
                    if (!ready) delay(100)
                }
                assertTrue("Merged map opened on the phone", ready)
                lateinit var map: WebView
                scenario.onActivity { map = it.findViewById(R.id.map_web) }

                scenario.onActivity { it.extras.AudioBridge().play("root") }
                waitFor("Choose source audio")
                click("$firstName\n$baseQuote")
                awaitPlayback(scenario, map, firstName, startSeconds = 0, endSeconds = 4)
                click("Close source audio")

                scenario.onActivity { it.extras.AudioBridge().play("root") }
                waitFor("Choose source audio")
                click("$secondName\n$nextQuote")
                awaitPlayback(scenario, map, secondName, startSeconds = 1, endSeconds = 6)
                click("Close source audio")

                scenario.onActivity { it.extras.questions() }
                waitFor("Resolved from a recording · " + answer)
                assertTrue(waitFor("Resolved").isChecked)
                click("Play answer source")
                awaitPlayback(scenario, map, secondName, startSeconds = 6, endSeconds = 12)
                assertNull("The question dialog closes when answer audio opens", findVisible("Play answer source"))
                click("Close source audio")
                scenario.onActivity { it.extras.menu() }
                waitFor("Undo latest merge").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                waitFor("Undo merge").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                val undoDeadline = System.currentTimeMillis() + 10_000
                while (app.merges.target(first).latest != null && System.currentTimeMillis() < undoDeadline) delay(100)
            }
            val restored = app.merges.target(first)
            assertNull(restored.latest)
            assertEquals(target.map, restored.map)
            assertEquals(baseText, app.repository.get(first)?.rawTranscript)
            assertEquals(secondText, app.repository.get(second)?.rawTranscript)
        } finally {
            try {
                app.repository.delete(first)
            } finally {
                try {
                    app.repository.delete(second)
                } finally {
                    app.clearMapViews(first)
                    database.close()
                }
            }
        }
    }

    private fun awaitPlayback(
        scenario: ActivityScenario<MindMapActivity>,
        map: WebView,
        recordingName: String,
        startSeconds: Int,
        endSeconds: Int,
    ) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var playing = false
            scenario.onActivity {
                val dock = it.findViewById<View>(R.id.map_source_player)
                val seek = it.findViewById<SeekBar>(R.id.map_source_seek)
                if (dock.isShown && dock.hasWindowFocus() && seek.isEnabled && seek.progress in 1 until seek.max) {
                    assertSame("Playback keeps the same map view", map, it.findViewById<WebView>(R.id.map_web))
                    assertTrue("The map stays visible", map.isShown)
                    assertTrue("The dock shows the chosen recording", dock.containsText(recordingName))
                    assertEquals("The seek bar is bounded by the source excerpt", (endSeconds - startSeconds) * 1_000, seek.max)
                    val elapsedSeconds = startSeconds + seek.progress / 1_000
                    val positionLabel = String.format(Locale.ROOT, "00:%02d / 00:%02d", elapsedSeconds, endSeconds)
                    assertTrue("Playback advances from the matched recording offset", dock.containsText(positionLabel))
                    playing = true
                }
            }
            if (playing) return
            SystemClock.sleep(50)
        }
        fail("Fictional source audio did not advance in the dock")
    }

    private fun View.containsText(label: String): Boolean =
        (this is TextView && text.toString() == label) ||
            (this is ViewGroup && (0 until childCount).any { getChildAt(it).containsText(label) })

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = waitFor(label)
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        error("Could not click fictional test control: $label")
    }

    private fun waitFor(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            findVisible(label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing fictional test control: $label")
    }

    private fun findVisible(label: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && (
                    node.text?.toString().equals(label, ignoreCase = true) ||
                        node.contentDescription?.toString().equals(label, ignoreCase = true)
                )
            ) return node
            for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
            return null
        }
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
}
