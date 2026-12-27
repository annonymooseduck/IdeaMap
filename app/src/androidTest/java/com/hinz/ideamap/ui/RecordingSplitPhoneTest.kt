package com.hinz.ideamap.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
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
    fun followsBaseAndMergedSourcesIntoMainAudio(): Unit = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val baseId = UUID.randomUUID().toString()
        val mergedId = UUID.randomUUID().toString()
        val baseName = "Fixture Cedar " + baseId.take(8)
        val mergedName = "Fixture Juniper " + mergedId.take(8)
        val baseQuote = "Put a cedar box beside the workshop door."
        val mergedQuote = "Put a brass bell on the juniper shelf."
        val supportQuote = "The cedar box should remain by the workshop door."
        val rate = 16_000

        suspend fun seed(id: String, name: String, passages: List<Pair<Int, String>>, newest: Boolean = false): String {
            var startSeconds = 0
            val sections = passages.map { (endSeconds, text) ->
                TimedSection(text, startSeconds * rate.toLong(), endSeconds * rate.toLong())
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
            AudioLinks.save(audio, rate, sections, fine = true)
            database.cleanup().save(CleanupResult(id, status = "RAW", input = transcript, cleanText = transcript))
            return transcript
        }

        try {
            val base = seed(baseId, baseName, listOf(
                3 to "Arrange three stools before the fictional rehearsal.",
                9 to baseQuote,
                17 to "Leave the lantern by the window afterwards.",
            ), newest = true)
            val merged = seed(mergedId, mergedName, listOf(
                8 to "The fictional rehearsal continues on Tuesday.",
                15 to mergedQuote,
                27 to supportQuote,
            ))
            val map = """{"title":"Fictional rehearsal","summary":"Fixture map","suggested_layout":"mind_map",
                "nodes":[{"id":"root","label":"Cedar box","tier":0,"parent_id":null,"tags":[],"source_quote":"BASE_QUOTE"}],
                "cross_links":[],"gaps":[]}""".replace("BASE_QUOTE", baseQuote)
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
                click("Split view")
                click("Map + Transcript")
                await("Map tab or embedded map panel") { find("Map") != null || find("Full-width map") != null }
                if (find("Full-width map") == null) click("Map")
                awaitMap(scenario)
                if (find("Back to source") == null && find("Hide transcript below map") == null) {
                    bringIntoView("Show transcript below map")
                    click("Show transcript below map")
                }
                selectNode(scenario, "Cedar box")
                awaitLabel("Source at 00:03")
                awaitLabel(baseQuote)
                awaitLabel("Back to source")
                Log.i("IdeaMapPhoneCheck", "Fictional base source followed at 00:03 in portrait")

                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                await("landscape orientation") { orientation(scenario) == Configuration.ORIENTATION_LANDSCAPE }
                awaitMap(scenario)
                bringIntoView("Split view · Map + Transcript")
                awaitLabel("Split view · Map + Transcript")
                if (find("Show transcript below map") != null) click("Show transcript below map")
                selectNode(scenario, "Cedar box")
                bringIntoView("Back to source")
                val transcriptBounds = awaitLabel("Back to source").let { Rect().also(it::getBoundsInScreen) }
                val mapBounds = viewBounds(scenario)
                val sideBySide = transcriptBounds.left >= mapBounds.right - 2
                assertTrue("The test phone should show both landscape panes side by side", sideBySide)
                Log.i("IdeaMapPhoneCheck", "Fictional Map and Transcript verified side by side")

                var mapBefore: WebView? = null
                scenario.onActivity { mapBefore = it.findViewById(R.id.map_web) }
                showInAudio(scenario, "Cedar box")
                awaitLabel("Choose source audio")
                click(baseName + "\n" + baseQuote)
                awaitLabel("Play recording")
                awaitTimeline(17_000, 3_000..3_000)
                if (sideBySide) {
                    scenario.onActivity {
                        assertTrue("Audio reveal keeps the same map visible",
                            it.findViewById<WebView>(R.id.map_web) === mapBefore && mapBefore.isShown)
                    }
                }
                Log.i("IdeaMapPhoneCheck", "Fictional base source sought to 00:03 while paused")

                click("Play recording")
                awaitLabel("Pause")
                click(if (sideBySide) "Restore split arrangement" else "Back to map")
                awaitMap(scenario)
                selectNode(scenario, "Brass bell")
                bringIntoView("Source recording · " + mergedName)
                awaitLabel("Source recording · " + mergedName)
                awaitLabel("Source at 00:08")
                awaitLabel(mergedQuote)
                awaitLabel("Back to source")
                showInAudio(scenario, "Brass bell")
                awaitLabel("Return to original recording")
                awaitLabel("Source recording · " + mergedName)
                awaitLabel("Pause")
                awaitTimeline(27_000, 9_000..15_999)
                click("Pause")
                awaitLabel("Play recording")
                Log.i("IdeaMapPhoneCheck", "Fictional merged source followed at 00:08 and shared playback advanced")
                click(if (sideBySide) "Restore split arrangement" else "Back to map")
                awaitMap(scenario)
                showInAudio(scenario, "Cedar box")
                awaitLabel("Choose source audio")
                click(mergedName + "\n" + supportQuote)
                awaitTimeline(27_000, 15_000..15_000)
                awaitLabel("Play recording")
                Log.i("IdeaMapPhoneCheck", "Shared timeline verified both source-picker choices")

                bringIntoView("Split view · Map + Transcript", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                click("Split view · Map + Transcript")
                click("Map + Audio")
                awaitMap(scenario)
                awaitLabel("Play recording")
                bringIntoView("Split view · Map + Audio", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                click("Split view · Map + Audio")
                click("Audio + Transcript")
                awaitLabel("Play recording")
                awaitLabel("Back to source")
                scenario.onActivity {
                    assertEquals("The Audio + Transcript pair detaches the map", null, it.findViewById<WebView>(R.id.map_web))
                }
                bringIntoView("Split view · Audio + Transcript", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                click("Split view · Audio + Transcript")
                click("Map + Transcript + Audio")
                awaitMap(scenario)
                awaitLabel("Back to source")
                assertTrue("The three-pane choice falls back to two at phone width", find("Play recording") == null)
                Log.i("IdeaMapPhoneCheck", "Verified all two-pane pairings and the phone-width fallback")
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
