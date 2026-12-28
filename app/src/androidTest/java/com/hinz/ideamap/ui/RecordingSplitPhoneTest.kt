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
                choosePanes(setOf("Map", "Transcript"))
                awaitMap(scenario)
                assertEmbeddedMapFits(scenario)
                selectNode(scenario, "Cedar box")
                awaitLabel("Source at 00:03")
                awaitLabel(baseQuote)
                awaitLabel("Back to source")
                Log.i("IdeaMapPhoneCheck", "Checkbox split showed a fitted embedded map and transcript in portrait")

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
                bringIntoView("Back to source")
                val transcriptBounds = awaitLabel("Back to source").let { Rect().also(it::getBoundsInScreen) }
                val mapBounds = viewBounds(scenario)
                assertTrue("The landscape panes should be side by side", transcriptBounds.left >= mapBounds.right - 2)
                Log.i("IdeaMapPhoneCheck", "Checkbox split showed the embedded map fitted and side by side in landscape")

                var mapBefore: WebView? = null
                scenario.onActivity { mapBefore = it.findViewById(R.id.map_web) }
                showInAudio(scenario, "Cedar box")
                awaitLabel("Choose source audio")
                click(baseName + "\n" + baseQuote)
                awaitLabel("Play recording")
                awaitTimeline(17_000, 3_000..3_000)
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
                bringIntoView("Back to source")
                awaitLabel("Source recording · " + mergedName)
                awaitLabel("Source at 00:08")
                awaitLabel(mergedQuote)
                awaitLabel("Back to source")
                showInAudio(scenario, "Brass bell")
                awaitLabel("Source recording · " + mergedName)
                click("Original")
                awaitLabel("Audio")
                awaitLabel("Pause")
                awaitTimeline(17_000, 0..1_000)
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
                assertAllThreePaneOrder(scenario, Configuration.ORIENTATION_PORTRAIT)
                Log.i("IdeaMapPhoneCheck", "All three selected panes and fitted map survived rotation to portrait")

                repeat(3) {
                    choosePanes(setOf("Map"))
                    awaitMap(scenario)
                    scenario.onActivity { activity ->
                        val web = checkNotNull(activity.findViewById<WebView>(R.id.map_web))
                        assertTrue("The WebView is focused before removing Map", web.requestFocus() && web.hasFocus())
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
        val map = viewBounds(scenario)
        val transcript = awaitLabel("Transcript").let { Rect().also(it::getBoundsInScreen) }
        val audio = awaitLabel("Play recording").let { Rect().also(it::getBoundsInScreen) }
        when (orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> {
                assertTrue("Landscape transcript stays beside the map", transcript.left >= map.right - 2)
                assertTrue("Landscape compact audio stays beside the map", audio.left >= map.right - 2)
                assertTrue("Landscape compact audio sits below the transcript", audio.top >= transcript.bottom - 2)
            }
            Configuration.ORIENTATION_PORTRAIT -> {
                assertTrue("Portrait transcript stacks below the map", transcript.top >= map.bottom - 2)
                assertTrue("Portrait compact audio stacks below the transcript", audio.top >= transcript.bottom - 2)
            }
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
