package com.hinz.ideamap.ui

import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.*

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { if(n==null)return; result.add(n); for(i in 0 until n.childCount)visit(n.getChild(i)) }
        visit(instrumentation.uiAutomation.rootInActiveWindow)
        return result
    }
    private fun find(label:String): AccessibilityNodeInfo? = nodes().firstOrNull { it.isVisibleToUser && it.text?.toString()==label }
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
        val target=checkNotNull(find(label))
        val bounds=android.graphics.Rect();target.getBoundsInScreen(bounds)
        assertFalse("Visible bounds: $label",bounds.isEmpty)
        shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
    }
    private fun scrollTo(label:String) {
        repeat(16) {
            val target=find(label)
            val screen=android.graphics.Rect()
            instrumentation.uiAutomation.rootInActiveWindow.getBoundsInScreen(screen)
            if(target!=null) {
                val bounds=android.graphics.Rect();target.getBoundsInScreen(bounds)
                if(bounds.top>screen.top+80 && bounds.bottom<screen.bottom-140)return
            }
            shell("input swipe ${screen.centerX()} ${screen.top+screen.height()*3/4} ${screen.centerX()} ${screen.centerY()} 250")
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
        val db=Room.databaseBuilder(context,IdeaMapDatabase::class.java,"ideamap.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6,MIGRATION_6_7,MIGRATION_7_8, MIGRATION_8_9).build()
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
                scrollTo(date);click(date)
                waitFor("Transcript")
                click("Rename");waitFor("Recording name")
                val field = nodes().first { it.className?.toString() == "android.widget.EditText" }
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"Fictional garden note")
                }))
                click("Save name");waitFor("Fictional garden note")
                scenario.recreate();waitFor("Fictional garden note")
                assertEquals("Fictional garden note",app.repository.get(id)?.name)
                assertNull(find("Optional model cleanup"))
                assertNull(find("Copy debug report"))
                screenshot("transcript")
                scrollTo("Save unchanged transcript");click("Save unchanged transcript")
                scrollTo("Continue to map");click("Continue to map")
                waitFor("Create a private preview")
                assertNull(find("Daily queue attempt limit (1–500)"))
                screenshot("map")
                click("Audio");waitFor("Play recording");screenshot("audio")
                click("Transcript");waitFor("Saved draft · available after restart")
                scenario.recreate();waitFor("Saved draft · available after restart")
                scrollTo("Advanced tools & debug report");click("Advanced tools & debug report")
                scrollTo("Copy debug report");waitFor("Copy debug report")
                assertEquals("DONE",app.cleanup.get(id)?.status)
                assertNull(app.redactions.dao.get(id)) // Navigation must not scan, approve or send.
            }
        } finally { app.clearMapViews(id); db.sessions().delete(id); db.close() }
    }
}
