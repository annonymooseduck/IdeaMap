package com.hinz.ideamap.ui

import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.audio.CaptureState
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.data.*
import com.hinz.ideamap.models.ModelCatalog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.*

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { if(n==null)return; result.add(n); for(i in 0 until n.childCount)visit(n.getChild(i)) }
        visit(instrumentation.uiAutomation.rootInActiveWindow)
        return result
    }
    private fun find(label:String): AccessibilityNodeInfo? = nodes().firstOrNull { it.isVisibleToUser && (it.text?.toString() == label || it.contentDescription?.toString() == label) }
    private fun waitFor(label:String) {
        val until=System.currentTimeMillis()+10000
        while(System.currentTimeMillis()<until){if(find(label)!=null)return;Thread.sleep(150)}
        screenshot("failure")
        fail("Missing UI label: $label")
    }
    private fun shell(command:String) {
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        Thread.sleep(600)
    }
    private fun click(label:String) {
        waitFor(label)
        instrumentation.waitForIdleSync()
        var target: AccessibilityNodeInfo? = checkNotNull(find(label))
        while (target != null && !target.isClickable) target = target.parent
        assertNotNull("Clickable control: $label", target)
        assertTrue(target!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        Thread.sleep(500)
        instrumentation.waitForIdleSync()
    }
    private fun scrollTo(label:String) {
        val initialScreen = android.graphics.Rect()
        instrumentation.uiAutomation.rootInActiveWindow.getBoundsInScreen(initialScreen)
        repeat(3) { shell("input swipe ${initialScreen.centerX()} ${initialScreen.top+initialScreen.height()/3} ${initialScreen.centerX()} ${initialScreen.top+initialScreen.height()*4/5} 250") }
        repeat(40) {
            instrumentation.waitForIdleSync()
            Thread.sleep(200)
            val target=find(label)
            val screen=android.graphics.Rect()
            instrumentation.uiAutomation.rootInActiveWindow.getBoundsInScreen(screen)
            if (target != null) return
            shell("input swipe ${screen.centerX()} ${screen.top+screen.height()*3/4} ${screen.centerX()} ${screen.top+screen.height()*5/8} 250")
        }
        waitFor(label)
    }
    private fun screenshot(name:String) {
        Thread.sleep(500)
        val context=instrumentation.targetContext
        val bitmap=instrumentation.uiAutomation.takeScreenshot()
        java.io.File(context.getExternalFilesDir(null),"ui-qa-$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
    }
    @Test fun focusedTabsSettingsAndReviewedDraft() = runBlocking {
        val context=instrumentation.targetContext
        val app=context.applicationContext as IdeaMapApp
        app.ready.await()
        val db=Room.databaseBuilder(context,IdeaMapDatabase::class.java,"ideamap.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6,MIGRATION_6_7,MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        val id="ui-navigation-test-"+UUID.randomUUID()
        val created=System.currentTimeMillis()+60000
        val date=SimpleDateFormat("EEE d MMM, HH:mm",Locale.getDefault()).format(Date(created))
        try {
            db.sessions().insert(Session(id,created,"test-only-no-audio",16000,status=RecordingStatus.RECORDED,rawTranscript="A fictional garden needs chairs and a watering plan.",transcriptionStatus=TranscriptionStatus.DONE))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitFor("IdeaMap")
                assertNull(find("Gemini test lab · synthetic only"))
                click("Settings");waitFor("Sending limits");screenshot("settings")
                click("← Back")
                scrollTo("Recording · $date");click("Recording · $date")
                waitFor("Transcript")
                click("Recording options");click("Rename");waitFor("Recording name")
                val field = nodes().first { it.className?.toString() == "android.widget.EditText" }
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"Fictional garden note")
                }))
                click("Save name");waitFor("Fictional garden note")
                scenario.recreate();waitFor("Fictional garden note")
                assertEquals("Fictional garden note",app.repository.get(id)?.name)
                assertNull(find("Optional model cleanup"))
                assertNull(find("Copy debug report"))
                waitFor("Original transcript")
                screenshot("transcript")
                click("Map")
                scrollTo("Go to transcript")
                click("Go to transcript")
                waitFor("Original transcript")
                scrollTo("Save unchanged transcript");click("Save unchanged transcript")
                scrollTo("Continue to map");click("Continue to map")
                waitFor("Create a private preview")
                assertNull(find("Daily queue attempt limit (1–500)"))
                screenshot("map")
                click("Audio");waitFor("Play recording");screenshot("audio")
                click("Transcript");scrollTo("Saved draft · available after restart")
                scenario.recreate();scrollTo("Saved draft · available after restart")
                scrollTo("Advanced tools & debug report");click("Advanced tools & debug report")
                scrollTo("Copy debug report");waitFor("Copy debug report")
                assertEquals("DONE",app.cleanup.get(id)?.status)
                assertNull(app.redactions.dao.get(id)) // Navigation must not scan, approve or send.
            }
        } finally { app.clearMapViews(id); db.sessions().delete(id); db.close() }
    }
    @Test fun savedRecordingPromptsOnceAndKeepsTheEnteredNameAcrossRecreation() = runBlocking {
        val app = instrumentation.targetContext.applicationContext as IdeaMapApp
        app.ready.await()
        val session = app.repository.create(16000)
        try {
            val file = java.io.File(session.audioPath)
            WavFile.create(file, session.sampleRate)
            file.appendBytes(ByteArray(32000))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitFor("Record")
                assertNull(find("Name recording"))
                CaptureBus.state.value = CaptureState(CapturePhase.STOPPING)
                waitFor("Saving…")
                assertNull(find("Name recording"))

                val saved = app.repository.finish(session)
                assertEquals(RecordingStatus.RECORDED, saved.status)
                CaptureBus.state.value = CaptureState(savedSessionId = saved.id)
                waitFor("Name recording")
                val name = "Fictional garden recording"
                val field = nodes().first { it.className?.toString() == "android.widget.EditText" }
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name)
                }))
                scenario.recreate()
                waitFor("Name recording")
                waitFor(name)
                click("Save name")
                waitFor("IdeaMap")
                waitFor(name)
                assertEquals(name, app.repository.get(saved.id)?.name)
                scenario.recreate()
                waitFor(name)
                assertNull(find("Name recording"))
            }
        } finally {
            CaptureBus.state.value = CaptureState()
            app.repository.get(session.id)?.takeIf { it.status == RecordingStatus.RECORDING }?.let {
                app.repository.finish(it, "Synthetic test cleanup")
            }
            app.repository.delete(session.id)
        }
    }

    @Test fun unavailableGgufOffersSetupAndAvailableGgufOffersRetry() {
        var setups=0;var scans=0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                PreviewScanControl(false,true,true,{scans++},{setups++})
            } } }
            waitFor("Link your existing GGUF file or download Qwen3 4B in Local models before scanning.")
            click("Set up GGUF")
            assertEquals(1,setups);assertEquals(0,scans)
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                PreviewScanControl(true,true,true,{scans++},{setups++})
            } } }
            click("Rebuild preview from selected transcript")
            assertEquals(1,scans);assertEquals(1,setups)
        }
    }
    @Test fun oldFailedPrivacyPreviewCanRetryWithGguf() = runBlocking {
        val context=instrumentation.targetContext;val app=context.applicationContext as IdeaMapApp;app.ready.await()
        val db=Room.databaseBuilder(context,IdeaMapDatabase::class.java,"ideamap.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6,MIGRATION_6_7,MIGRATION_7_8,MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        val prefs=app.getSharedPreferences("local-models",0)
        val oldPreference = "privacy-scan"
        val oldModelId = "qwen3-4b-int4-fb1bd43"
        val old=prefs.getString(oldPreference,null)
        if(InstrumentationRegistry.getArguments().getString("inspectLatestPreview")=="true") {
            val latest=app.repository.sessions.first().firstOrNull()
            val latestDraft=latest?.let{app.redactions.dao.get(it.id)}
            println("LATEST_PRIVACY_STATE state=${latestDraft?.state}; attempted=${latestDraft?.attemptedAt!=null}; scanModel=${latestDraft?.scanModel}; ramError=${latestDraft?.error?.contains("RAM")==true}")
        }
        val id="privacy-retry-test-"+UUID.randomUUID();val name="Privacy retry fixture"
        val raw="A fictional garden needs chairs."
        try {
            prefs.edit().putString(oldPreference,oldModelId).commit()
            db.sessions().insert(Session(id,System.currentTimeMillis()+60000,"test-only-no-audio",16000,status=RecordingStatus.RECORDED,rawTranscript=raw,transcriptionStatus=TranscriptionStatus.DONE,name=name))
            app.cleanup.save(com.hinz.ideamap.cleanup.CleanupResult(id,status="RAW",input=raw))
            app.redactions.begin(id,oldModelId)
            app.redactions.dao.scanFailed(id,"Local name scan failed: Not enough available RAM for the name scan. Choose a smaller local model. Prepare the preview again. Nothing was sent.")
            val before=checkNotNull(app.redactions.dao.get(id))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitFor("IdeaMap");scrollTo(name);click(name);click("Map")
                val retryLabel=if(app.models.ready(ModelCatalog.gguf))"Rebuild preview from selected transcript" else "Set up GGUF"
                scrollTo(retryLabel);waitFor(retryLabel)
                waitFor("New scans use Qwen3 4B GGUF. Review before sending.")
                scrollTo("Preview status: scan_failed")
                assertEquals(before,app.redactions.dao.get(id));assertNull(app.redactions.dao.get(id)!!.attemptedAt)
                scenario.recreate();waitFor(name)
                scrollTo(retryLabel);waitFor(retryLabel)
                val retry=app.redactions.begin(id,ModelCatalog.gguf.id)
                assertEquals(ModelCatalog.gguf.id,retry.scanModel)
                app.redactions.complete(retry,emptyList())
                assertEquals("PREVIEW",app.redactions.dao.get(id)!!.state)
                assertEquals(raw,app.repository.get(id)!!.rawTranscript)
                assertNull(app.redactions.dao.get(id)!!.attemptedAt)
            }
        } finally {
            if(old==null)prefs.edit().remove(oldPreference).commit()
            else prefs.edit().putString(oldPreference,old).commit()
            db.sessions().delete(id);db.close()
        }
    }
    @Test fun firstNameSuggestionRequiresReviewAndPersists() = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val db = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        val id = "name-suggestion-test-" + UUID.randomUUID()
        val raw = "Nora Bell brings chairs. Nora brings tools. Norah waters the garden."
        val name = "Privacy review QA"
        try {
            db.sessions().insert(Session(id, System.currentTimeMillis() + 60000, "test-only-no-audio",
                16000, status = RecordingStatus.RECORDED, rawTranscript = raw,
                transcriptionStatus = TranscriptionStatus.DONE, name = name))
            app.cleanup.save(com.hinz.ideamap.cleanup.CleanupResult(id, status = "RAW", model = "test-only", input = raw, cleanText = raw))
            val redacted = com.hinz.ideamap.redaction.RedactionRules.redact(raw,
                listOf(com.hinz.ideamap.redaction.EntityMention("Nora Bell", "PERSON")))
            assertEquals(listOf("Nora"), com.hinz.ideamap.redaction.NameSuggestions.find(redacted.text, redacted.mapping))
            val revision = UUID.randomUUID().toString()
            app.redactions.dao.insert(com.hinz.ideamap.redaction.RedactionDraft(id, revision, raw,
                redacted.text, com.hinz.ideamap.redaction.RedactionRules.mappingJson(redacted.mapping), state = "PREVIEW"))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitFor("IdeaMap")
                scrollTo(name); click(name)
                click("Map")
                scrollTo("Keep visible"); click("Keep visible")
                assertEquals(redacted.text, app.redactions.dao.get(id)!!.preview)
                scenario.recreate()
                waitFor(name)
                // Reopening the note asks for review again.
                click("← All recordings"); scrollTo(name); click(name); click("Map")
                scrollTo("Hide Nora"); click("Hide Nora")
                val saved = app.redactions.dao.get(id)!!
                assertNotEquals(revision, saved.revision)
                assertTrue(saved.preview.contains("[PRIVATE_1] brings tools"))
                assertTrue(saved.preview.contains("Norah waters"))
                assertNull(saved.attemptedAt)
                scenario.recreate(); waitFor(name)
                assertEquals(saved.preview, app.redactions.dao.get(id)!!.preview)
                assertEquals(raw, app.repository.get(id)!!.rawTranscript)
            }
        } finally {
            app.clearMapViews(id)
            db.sessions().delete(id)
            db.close()
        }
    }
}
