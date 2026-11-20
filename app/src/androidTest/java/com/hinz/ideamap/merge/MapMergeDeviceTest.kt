package com.hinz.ideamap.merge

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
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
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MapMergeDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun appliesOneRecordingWithTwoSourcesAndRestoresTheOriginalAfterUndo() = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val question = "We still need to decide who waters the garden."
        val baseQuote = "The workshop needs more chairs."
        val nextQuote = "The chairs are still needed for the workshop."
        val answer = "Jules will water the garden."
        val newIdea = "Put a tool rack by the door."
        val baseText = "$baseQuote $question"
        val secondText = "$nextQuote $answer $newIdea"
        val json = """{"title":"Fictional garden workshop","summary":"Plan","suggested_layout":"mind_map",
            "nodes":[{"id":"root","label":"Workshop","tier":0,"parent_id":null,"tags":[],"source_quote":"$baseQuote"}],
            "cross_links":[],"gaps":[{"about_node":"root","question":"$question"}]}"""
        suspend fun seed(id: String, name: String, text: String) {
            val file = File(context.filesDir, "recordings/$id.wav")
            file.parentFile!!.mkdirs()
            file.writeBytes(WavFile.header(16000, 96000) + ByteArray(96000))
            AudioLinks.save(file, 16000, listOf(TimedSection(text, 0, 48000)))
            database.sessions().insert(Session(id, System.currentTimeMillis(), file.path, 16000, 3000,
                RecordingStatus.RECORDED, rawTranscript = text, transcriptionStatus = TranscriptionStatus.DONE, name = name))
            database.cleanup().save(CleanupResult(id, status = "RAW", input = text, cleanText = text))
        }
        try {
            seed(first, "Fictional workshop plan", baseText)
            seed(second, "Fictional workshop follow-up", secondText)
            database.redactions().insert(RedactionDraft(first, "base", baseText, baseText, "{}",
                state = "SUCCEEDED", resultJson = json))
            database.redactions().insert(RedactionDraft(second, "second", secondText, secondText, "{}", state = "PREVIEW"))
            ActivityScenario.launch<MergeMapActivity>(Intent(context, MergeMapActivity::class.java)
                .putExtra(MergeMapActivity.TARGET, first)).use {
                click("Fictional workshop follow-up")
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
                scenario.onActivity { it.extras.AudioBridge().play("root") }
                assertTrue(waitFor("Fictional workshop plan\n$baseQuote").performAction(AccessibilityNodeInfo.ACTION_CLICK))
                waitFor("Pause")
                waitFor("Close").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                scenario.onActivity { it.extras.AudioBridge().play("root") }
                assertTrue(waitFor("Fictional workshop follow-up\n$nextQuote").performAction(AccessibilityNodeInfo.ACTION_CLICK))
                waitFor("Pause")
                waitFor("Close").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                scenario.onActivity { it.extras.questions() }
                waitFor("Resolved from a recording · " + answer)
                assertTrue(waitFor("Resolved").isChecked)
                waitFor("Done").performAction(AccessibilityNodeInfo.ACTION_CLICK)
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
            app.repository.delete(first)
            app.repository.delete(second)
            app.clearMapViews(first)
            database.close()
        }
    }

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = waitFor(label)
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        error("Could not click fictional test control: $label")
    }

    private fun waitFor(label: String): AccessibilityNodeInfo {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && node.text?.toString()?.equals(label, ignoreCase = true) == true) return node
            for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
            return null
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            find(instrumentation.uiAutomation.rootInActiveWindow)?.let { return it }
            Thread.sleep(100)
        }
        fun labels(node: AccessibilityNodeInfo?): List<String> = if (node == null) emptyList() else
            listOfNotNull(node.text?.toString()) + (0 until node.childCount).flatMap { labels(node.getChild(it)) }
        error("Missing fictional test control: $label; active labels: " +
            labels(instrumentation.uiAutomation.rootInActiveWindow).filter { it.length < 64 }.take(12))

    }
}
