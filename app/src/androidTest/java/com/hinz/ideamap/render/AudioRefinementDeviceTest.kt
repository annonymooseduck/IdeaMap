package com.hinz.ideamap.render

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.gemini.SourceQuote
import com.hinz.ideamap.redaction.RedactionRules
import com.hinz.ideamap.stt.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class AudioRefinementDeviceTest {
    @Test fun improveLatestMinuteRecordingWithoutChangingItsSavedNote() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("refineLatestMinute") == "true")
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val session = app.repository.sessions.first().filter { it.durationMs in 60_000L..72_000L && !it.rawTranscript.isNullOrBlank() }
            .maxByOrNull { it.createdAt } ?: error("No minute-long saved recording found")
        val draft = app.redactions.dao.get(session.id)
        val cleanup = app.cleanup.get(session.id)
        val audio = File(session.audioPath)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            scenario.onActivity { TranscriptionController(it).start(session.id, linksOnly = true) }
            val until = System.currentTimeMillis() + 180_000
            while (TranscriptionBus.state.value.busy && System.currentTimeMillis() < until) delay(250)
            assertFalse("Local indexing finished", TranscriptionBus.state.value.busy)
            assertNull(TranscriptionBus.state.value.error)
            assertEquals(session, app.repository.get(session.id))
            assertEquals(draft, app.redactions.dao.get(session.id))
            assertEquals(cleanup, app.cleanup.get(session.id))
            val coarse = AudioLinks.read(audio, session.sampleRate)
            val fine = AudioLinks.read(audio, session.sampleRate, fine = true)
            assertTrue(AudioLinks.complete(audio, fine))
            assertTrue(fine.all { it.end - it.start <= session.sampleRate * 8L })
            val saved = checkNotNull(draft)
            val result = checkNotNull(saved.resultJson) { "Latest note has no saved map" }
            val restored = RedactionRules.restoreMap(result, RedactionRules.mapping(saved.mappingJson))
            val source = RedactionRules.restore(saved.preview, RedactionRules.mapping(saved.mappingJson))
            val nodes = JSONObject(restored).getJSONArray("nodes")
            var linked = 0
            var formatting = 0
            var changed = 0
            val oldDurations = mutableListOf<Long>()
            val newDurations = mutableListOf<Long>()
            for (i in 0 until nodes.length()) {
                val quote = nodes.getJSONObject(i).getString("source_quote")
                if (!SourceQuote.matches(source, quote)) { changed++; continue }
                if (!source.contains(quote)) formatting++
                AudioLinks.match(quote, coarse, session.sampleRate)?.let { oldDurations += it.endMs - it.startMs }
                AudioLinks.excerpt(quote, coarse, fine, session.sampleRate)?.let {
                    linked++
                    newDurations += it.endMs - it.startMs
                    assertTrue(it.endMs - it.startMs <= 16_000)
                }
            }
            assertTrue("At least one actual map quote has a short verified excerpt", linked > 0)
            println("AUDIO_REFINEMENT durationMs=${session.durationMs}; nodes=${nodes.length()}; linked=$linked; formattingOnly=$formatting; changedQuotes=$changed; oldMaxMs=${oldDurations.maxOrNull()}; newMaxMs=${newDurations.maxOrNull()}; fineSections=${fine.size}")
        }
    }
}
