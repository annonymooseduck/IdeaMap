package com.hinz.ideamap.render

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.data.IdeaMapDatabase
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.TimedSection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MapSourceSeekingDeviceTest {
    @Test fun matchedSourceSeeksWithoutLeavingTheMap(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val id = UUID.randomUUID().toString()
        val audio = File(context.filesDir, "recordings/$id.wav")
        val rate = 16_000
        val intro = "A fictional workroom needs a new table."
        val excerpt = "The blue toolbox belongs by the window."
        val ending = "Remember to sweep the floor."
        val transcript = "$intro $excerpt $ending"
        val json = """
            {"title":"Fictional workroom","summary":"Ideas for the workroom","suggested_layout":"outline",
             "nodes":[{"id":"root","label":"Workroom","parent_id":null,"tier":0,"tags":[],"source_quote":"$intro"},
                      {"id":"toolbox","label":"Blue toolbox","parent_id":"root","tier":1,"tags":[],"source_quote":"$excerpt"},
                      {"id":"unsupported","label":"Unsupported idea","parent_id":"root","tier":1,"tags":[],"source_quote":"Paint the garden gate silver."}],
             "cross_links":[],"gaps":[]}
        """.trimIndent()
        try {
            database.sessions().insert(Session(
                id, System.currentTimeMillis(), audio.path, rate, 10_000,
                RecordingStatus.RECORDED, rawTranscript = transcript, transcriptionStatus = TranscriptionStatus.DONE,
                name = "Fictional workroom audio",
            ))
            check(audio.parentFile!!.isDirectory || audio.parentFile!!.mkdirs())
            val frames = rate * 10
            audio.writeBytes(WavFile.header(rate, frames * 2L) + ByteArray(frames * 2))
            val sections = listOf(
                TimedSection(intro, 0, 2L * rate),
                TimedSection(excerpt, 2L * rate, 7L * rate),
                TimedSection(ending, 7L * rate, 10L * rate),
            )
            AudioLinks.save(audio, rate, sections)
            AudioLinks.save(audio, rate, sections, fine = true)
            database.redactions().insert(RedactionDraft(
                id, UUID.randomUUID().toString(), transcript, transcript, "{}",
                state = "SUCCEEDED", resultJson = json,
            ))

            ActivityScenario.launch<MindMapActivity>(Intent(context, MindMapActivity::class.java)
                .putExtra(MindMapActivity.SESSION_ID, id)).use { scenario ->
                await("Offline fixture map rendered", timeoutMs = 25_000) {
                    scenario.read { it.findViewById<TextView>(R.id.map_status).text.startsWith("Offline map") }
                }
                val web = scenario.read { it.findViewById<WebView>(R.id.map_web) }
                assertEquals("true", scenario.evaluate("""
                    (() => {
                        const layout = document.getElementById('layout');
                        layout.value = 'outline';
                        layout.dispatchEvent(new Event('change'));
                        const node = [...document.querySelectorAll('#alternate .node-label')]
                            .find(button => button.textContent === 'Unsupported idea');
                        node.click();
                        return document.getElementById('play-source').hidden;
                    })()
                """.trimIndent()))
                assertEquals("true", scenario.evaluate("""
                    (() => {
                        const node = [...document.querySelectorAll('#alternate .node-label')]
                            .find(button => button.textContent === 'Blue toolbox');
                        node.click();
                        const source = document.getElementById('play-source');
                        if (source.hidden) return false;
                        source.click();
                        return true;
                    })()
                """.trimIndent()))

                await("Matched excerpt playing in the dock") {
                    scenario.read { activity -> activity.dock.isShown &&
                        activity.dock.button("Pause")?.isEnabled == true &&
                        activity.seek.progress in 100..2_000
                    }
                }
                scenario.onActivity {
                    assertEquals("The scrubber covers only the 2–7 s match", 5_000, it.seek.max)
                    assertSame(web, it.findViewById<WebView>(R.id.map_web))
                    assertTrue(web.isShown)
                    assertTrue(checkNotNull(it.dock.button("Pause")).performClick())
                    assertTrue(it.seek.performAccessibilityAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                        Bundle().apply {
                            putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 3_400f)
                        },
                    ))
                }
                await("Scrub moves to 5 seconds in the recording and remains paused") {
                    scenario.read { it.dock.button("Resume")?.isEnabled == true &&
                        it.seek.progress in 3_350..3_450 && it.dock.containsText("00:05 / 00:07")
                    }
                }
                scenario.onActivity { assertTrue(checkNotNull(it.dock.button("Resume")).performClick()) }
                await("Resume continues from the scrubbed position", timeoutMs = 2_000) {
                    scenario.read { it.dock.button("Pause") != null && it.seek.progress in 3_700..4_990 }
                }
                await("Playback stops at the matched endpoint") {
                    scenario.read { it.dock.button("Replay")?.isEnabled == true && it.seek.progress == 5_000 }
                }
                assertEquals("true", scenario.evaluate("""
                    document.getElementById('layout').value === 'outline'
                        && !document.getElementById('detail').hidden
                        && document.getElementById('node-label').textContent === 'Blue toolbox'
                """.trimIndent()))
                scenario.onActivity {
                    assertSame(web, it.findViewById<WebView>(R.id.map_web))
                    assertTrue(checkNotNull(it.dock.button("Replay section")).performClick())
                }
                await("Replay returns to the start of the matched excerpt") {
                    scenario.read { it.dock.button("Pause") != null && it.seek.progress in 0..2_000 }
                }
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.onActivity {
                    assertSame(web, it.findViewById<WebView>(R.id.map_web))
                    assertFalse("Leaving the foreground closes the player", it.dock.isShown)
                }
            }
        } finally {
            try {
                app.repository.delete(id)
            } finally {
                app.clearMapViews(id)
                database.close()
            }
        }
    }

    private val MindMapActivity.dock get() = findViewById<View>(R.id.map_source_player)
    private val MindMapActivity.seek get() = findViewById<SeekBar>(R.id.map_source_seek)

    private fun View.button(label: String): Button? {
        if (this is Button && text.toString() == label) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).button(label)?.let { return it }
        return null
    }

    private fun View.containsText(label: String): Boolean {
        if (this is TextView && text.toString() == label) return true
        return this is ViewGroup && (0 until childCount).any { getChildAt(it).containsText(label) }
    }

    private fun await(description: String, timeoutMs: Long = 8_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        assertTrue(description, condition())
    }

    private fun <T> ActivityScenario<MindMapActivity>.read(action: (MindMapActivity) -> T): T {
        var result: T? = null
        onActivity { result = action(it) }
        return checkNotNull(result)
    }

    private fun ActivityScenario<MindMapActivity>.evaluate(script: String): String {
        val result = CompletableFuture<String>()
        onActivity { it.findViewById<WebView>(R.id.map_web).evaluateJavascript(script, result::complete) }
        return result.get(5, TimeUnit.SECONDS)
    }
}
