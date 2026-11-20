package com.hinz.ideamap.ui

import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.*
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.redaction.RedactionDraft
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BatchMapsDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as IdeaMapApp
    private val prefs get() = app.getSharedPreferences(BATCH_PREFERENCES, 0)

    @Test fun persistsSelectionAndOpensEachRecordingForSeparateReview() = runBlocking {
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val oldSelection = prefs.getStringSet(BATCH_SELECTION, null)?.toSet()
        try {
            prefs.edit().remove(BATCH_SELECTION).commit()
            val firstText = "The fictional garden needs a folding chair."
            val secondText = "The fictional workshop needs a tool rack."
            seed(database, first, "Batch garden fixture", firstText, offset = 2L)
            seed(database, second, "Batch workshop fixture", secondText, offset = 1L)
            database.redactions().insert(RedactionDraft(first, "garden", firstText, firstText, "{}", state = "PREVIEW"))
            database.redactions().insert(RedactionDraft(second, "workshop", secondText, secondText, "{}",
                state = "FAILED", attemptedAt = 1L, error = "Fictional send failure"))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                click("Batch maps")
                click("Select Batch garden fixture")
                scrollTo("Select Batch workshop fixture")
                click("Select Batch workshop fixture")
                instrumentation.waitForIdleSync()
                assertEquals(setOf(first, second), prefs.getStringSet(BATCH_SELECTION, emptySet()))
                waitFor("2 selected · 0 maps ready")
                scenario.recreate()
                waitFor("2 selected · 0 maps ready")
                scrollTo("Review preview")
                click("Review preview")
                waitFor("Batch garden fixture")
                scrollTo("Exact note text to send to Google")
                clickBackFromRecording()
                waitFor("2 selected · 0 maps ready")
                scrollTo("Review send failure")
                click("Review send failure")
                waitFor("Batch workshop fixture")
                scrollTo("Review for another attempt")
                click("Review for another attempt")
                click("Reopen review")
                scrollTo("Exact note text to send to Google")
                clickBackFromRecording()
                waitFor("2 selected · 0 maps ready")
            }
            assertEquals("garden", app.redactions.dao.get(first)?.revision)
            assertEquals("PREVIEW", app.redactions.dao.get(first)?.state)
            assertEquals("PREVIEW", app.redactions.dao.get(second)?.state)
            assertNull(app.redactions.dao.get(first)?.attemptedAt)
            assertNull(app.redactions.dao.get(second)?.attemptedAt)
        } finally {
            prefs.edit().putStringSet(BATCH_SELECTION, oldSelection).commit()
            app.repository.delete(first)
            app.repository.delete(second)
            database.close()
        }
    }

    @Test fun preparesTwoRecordingsLocallyWithoutCreatingAnyApprovedRequests() = runBlocking {
        app.ready.await()
        assumeTrue(app.models.ready(ModelCatalog.speech))
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val oldSelection = prefs.getStringSet(BATCH_SELECTION, null)?.toSet()
        try {
            seed(database, first, "Batch first audio fixture", null, offset = 2L)
            seed(database, second, "Batch second audio fixture", null, offset = 1L)
            prefs.edit().putStringSet(BATCH_SELECTION, setOf(first, second)).commit()
            ActivityScenario.launch(MainActivity::class.java).use {
                click("Batch maps")
                click("Prepare selected")
                val completed = setOf(TranscriptionStatus.FAILED, TranscriptionStatus.DONE)
                withTimeout(90_000) {
                    while (app.repository.get(first)?.transcriptionStatus !in completed ||
                        app.repository.get(second)?.transcriptionStatus !in completed) delay(150)
                    while (com.hinz.ideamap.stt.TranscriptionBus.state.value.busy) delay(100)
                }
                assertEquals(TranscriptionStatus.DONE, app.repository.get(first)?.transcriptionStatus)
                assertEquals(TranscriptionStatus.DONE, app.repository.get(second)?.transcriptionStatus)
            }
            for (id in listOf(first, second)) {
                assertNull(app.cleanup.get(id))
                assertNull(app.redactions.dao.get(id))
            }
        } finally {
            prefs.edit().putStringSet(BATCH_SELECTION, oldSelection).commit()
            app.repository.delete(first)
            app.repository.delete(second)
            database.close()
        }
    }

    @Test fun attemptsEachPrivacyScanEvenWhenThePhoneMemoryGuardBlocksOne() = runBlocking {
        app.ready.await()
        val model = ModelCatalog.privacyModel(app.getSharedPreferences("local-models", 0)
            .getString(ModelCatalog.privacyPreference, null))
        assumeTrue(app.models.ready(model))
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val oldSelection = prefs.getStringSet(BATCH_SELECTION, null)?.toSet()
        try {
            seed(database, first, "Batch first privacy fixture", "The fictional garden needs chairs for the workshop.", offset = 2L)
            seed(database, second, "Batch second privacy fixture", "Maya will open the room for the workshop.", offset = 1L)
            prefs.edit().putStringSet(BATCH_SELECTION, setOf(first, second)).commit()
            ActivityScenario.launch(MainActivity::class.java).use {
                click("Batch maps")
                click("Prepare selected")
                val completed = setOf("PREVIEW", "SCAN_FAILED")
                withTimeout(180_000) {
                    while (app.redactions.dao.get(first)?.state !in completed ||
                        app.redactions.dao.get(second)?.state !in completed) delay(200)
                    while (com.hinz.ideamap.cleanup.CleanupBus.state.value.busy) delay(100)
                }
            }
            for (id in listOf(first, second)) {
                val draft = checkNotNull(app.redactions.dao.get(id))
                if (draft.state == "SCAN_FAILED") {
                    assertTrue("Expected the existing phone memory guard, but got: " + draft.error,
                        draft.error.orEmpty().contains("Not enough available RAM"))
                    println("Batch scan was blocked by the phone memory guard.")
                } else assertEquals("PREVIEW", draft.state)
                assertNull(draft.attemptedAt)
                assertEquals(model.id, draft.scanModel)
            }
        } finally {
            prefs.edit().putStringSet(BATCH_SELECTION, oldSelection).commit()
            app.repository.delete(first)
            app.repository.delete(second)
            database.close()
        }
    }

    private suspend fun seed(database: IdeaMapDatabase, id: String, name: String, text: String?, offset: Long) {
        val file = File(context.filesDir, "recordings/$id.wav")
        file.parentFile!!.mkdirs()
        file.writeBytes(WavFile.header(16000, 32000) + ByteArray(32000))
        database.sessions().insert(Session(id, System.currentTimeMillis() + 3_600_000L + offset * 10_000,
            file.path, 16000, 1000, RecordingStatus.RECORDED, rawTranscript = text,
            transcriptionStatus = if (text == null) TranscriptionStatus.NOT_STARTED else TranscriptionStatus.DONE, name = name))
        if (text != null) database.cleanup().save(CleanupResult(id, status = "RAW", input = text, cleanText = text))
    }

    private fun find(label: String): AccessibilityNodeInfo? {
        instrumentation.uiAutomation.clearCache()
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
            for (index in 0 until node.childCount) visit(node.getChild(index))?.let { return it }
            return null
        }
        return visit(instrumentation.uiAutomation.rootInActiveWindow)
    }

    private fun waitFor(label: String): AccessibilityNodeInfo {
        val deadline = System.currentTimeMillis() + 12_000
        while (System.currentTimeMillis() < deadline) {
            find(label)?.let { return it }
            Thread.sleep(100)
        }
        fun describe(node: AccessibilityNodeInfo?): List<String> = if (node == null) emptyList() else
            listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                (0 until node.childCount).flatMap { describe(node.getChild(it)) }
        val fixtureLabels = describe(instrumentation.uiAutomation.rootInActiveWindow).filter {
            it.startsWith("Batch") || it.startsWith("Select Batch") || it.contains("selected ·")
        }
        error("Missing batch control: $label. Fixture labels: $fixtureLabels")
    }

    private fun click(label: String) {
        var target: AccessibilityNodeInfo? = waitFor(label)
        while (target != null) {
            if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            target = target.parent
        }
        error("Could not click batch control: $label")
    }

    private fun scrollTo(label: String) {
        repeat(16) {
            if (find(label) != null) return
            val bounds = android.graphics.Rect()
            instrumentation.uiAutomation.rootInActiveWindow.getBoundsInScreen(bounds)
            val x = bounds.centerX()
            val start = bounds.top + bounds.height() * 4 / 5
            val end = bounds.top + bounds.height() / 2
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand("input swipe $x $start $x $end 250")
            ).use { it.readBytes() }
            Thread.sleep(150)
        }
        waitFor(label)
    }

    private fun clickBackFromRecording() {
        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        waitFor("Batch maps")
    }
}
