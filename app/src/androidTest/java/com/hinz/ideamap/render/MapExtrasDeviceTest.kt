package com.hinz.ideamap.render

import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.data.*
import com.hinz.ideamap.stt.AudioRange
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MapExtrasDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        val list = mutableListOf<AccessibilityNodeInfo>()
        fun visit(n: AccessibilityNodeInfo?) { if (n == null) return; list.add(n); for(i in 0 until n.childCount) visit(n.getChild(i)) }
        visit(instrumentation.uiAutomation.rootInActiveWindow); return list
    }
    private fun waitFor(label: String): AccessibilityNodeInfo {
        val until = System.currentTimeMillis() + 10000
        while(System.currentTimeMillis() < until) { nodes().firstOrNull { it.isVisibleToUser && it.text?.toString()?.equals(label,ignoreCase=true) == true }?.let { return it }; Thread.sleep(100) }
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.getExternalFilesDir(null), "extras-qa-failure.png").outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; screenshot.recycle()
        error("Missing $label; visible labels=" + nodes().filter { it.isVisibleToUser }.mapNotNull { it.text?.toString() })
    }
    private fun back() { instrumentation.uiAutomation.performGlobalAction(1); Thread.sleep(600) }
    @Test fun legacyAudioIndexDoesNotReplaceSavedTranscript() = runBlocking {
        val context = instrumentation.targetContext; val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val db = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6,MIGRATION_6_7,MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        val id = UUID.randomUUID().toString()
        val audio = File(context.filesDir, "recordings/$id.wav")
        audio.parentFile!!.mkdirs(); audio.writeBytes(WavFile.header(16000,32000) + ByteArray(32000))
        val original = Session(id,System.currentTimeMillis(),audio.path,16000,1000,RecordingStatus.RECORDED,
            rawTranscript="Preserved fictional transcript",transcriptionStatus=TranscriptionStatus.DONE,transcribedFrames=16000)
        try {
            db.sessions().insert(original)
            ActivityScenario.launch<com.hinz.ideamap.MainActivity>(Intent(context,com.hinz.ideamap.MainActivity::class.java)).use { scenario ->
                scenario.onActivity { com.hinz.ideamap.stt.TranscriptionController(it).start(id,linksOnly=true) }
                val until = System.currentTimeMillis()+90000
                while(com.hinz.ideamap.stt.TranscriptionBus.state.value.busy && System.currentTimeMillis()<until) delay(250)
                assertFalse(com.hinz.ideamap.stt.TranscriptionBus.state.value.busy)
                assertNull(com.hinz.ideamap.stt.TranscriptionBus.state.value.error)
                assertEquals(original,db.sessions().get(id))
                val links = com.hinz.ideamap.stt.AudioLinks.read(audio,16000)
                assertEquals(1,links.size); assertEquals(16000L,links.single().end)
            }
        } finally { app.repository.delete(id); db.close() }
    }
    @Test fun localQuestionsExportsAndPlayback() = runBlocking {
        val context = instrumentation.targetContext; val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val db = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6,MIGRATION_6_7,MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        val id = "extras-test-" + UUID.randomUUID()
        val json = """{"title":"Fictional garden","summary":"A garden plan.","nodes":[{"id":"n1","label":"Garden","detail":"Bring chairs","tier":0,"parent_id":null,"tags":[],"source_quote":"garden"}],"cross_links":[],"gaps":[{"about_node":"n1","question":"Who waters the garden?"}],"suggested_layout":"mind_map"}"""
        val audio = File(context.cacheDir, "$id.wav")
        audio.writeBytes(WavFile.header(16000, 96000) + ByteArray(96000))
        try {
            db.syntheticTests().insert(SyntheticTest(id,"extras-test","A garden", "test-only",System.currentTimeMillis(),"SUCCEEDED",json))
            ActivityScenario.launch<MindMapActivity>(Intent(context, MindMapActivity::class.java).putExtra(MindMapActivity.TEST_ID,id)).use { scenario ->
                fun ready() {
                    val until = System.currentTimeMillis() + 25000
                    var loaded = false
                    while(System.currentTimeMillis() < until && !loaded) {
                        scenario.onActivity { loaded = it.findViewById<TextView>(R.id.map_status).text.toString().startsWith("Offline map") }
                        Thread.sleep(100)
                    }
                    assertTrue(loaded)
                }
                ready()
                scenario.onActivity { it.extras.questions() }
                waitFor("AI suggestion · needs review against your note.")
                val answer = waitFor("Your answer")
                assertTrue(answer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"Maya volunteers on Saturday") }))
                waitFor("Resolved").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                waitFor("Done").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                scenario.recreate(); ready()
                scenario.onActivity { it.extras.questions() }
                waitFor("Maya volunteers on Saturday"); assertTrue(waitFor("Resolved").isChecked)
                waitFor("Done").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                scenario.onActivity { activity ->
                    activity.extras.audioPath = audio.path; activity.extras.ranges = mapOf("n1" to AudioRange(0,2000))
                    activity.extras.AudioBridge().play("n1")
                }
                waitFor("Pause"); Thread.sleep(2500); waitFor("Replay")
                waitFor("Replay section").performAction(AccessibilityNodeInfo.ACTION_CLICK); waitFor("Pause")
                waitFor("Close").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                for (format in 0..3) {
                    val before = context.cacheDir.listFiles()!!.filter { it.name.startsWith("map-export-") }.map { it.name }.toSet()
                    scenario.onActivity { it.extras.export(format) }
                    Thread.sleep(1500)
                    val file = context.cacheDir.listFiles()!!.single { it.name.startsWith("map-export-") && it.name !in before }
                    when (format) {
                        0 -> assertEquals(json.let { org.json.JSONObject(it).getString("title") }, org.json.JSONObject(file.readText()).getString("title"))
                        1 -> { assertTrue(file.readText().contains("Maya volunteers on Saturday")); assertTrue(file.readText().contains("[x]")) }
                        2 -> assertTrue(file.readText().startsWith("flowchart TB"))
                        3 -> { assertTrue(file.readBytes().take(4) == listOf(137.toByte(),80.toByte(),78.toByte(),71.toByte())); file.copyTo(File(context.getExternalFilesDir(null),"extras-qa-export.png"),overwrite=true) }
                    }
                    back()
                    val until = System.currentTimeMillis() + 5000
                    while(file.exists() && System.currentTimeMillis() < until) Thread.sleep(100)
                    assertFalse("Cancelled staging file removed", file.exists())
                    // Exercise the real DocumentsUI save result, then reopen bytes from Downloads.
                    scenario.onActivity { it.extras.export(format) }
                    Thread.sleep(1500)
                    val staged = context.cacheDir.listFiles()!!.single { it.name.startsWith("map-export-") }
                    val expected = staged.readBytes()
                    val ext = listOf("json", "md", "mmd", "png")[format]
                    val filename = "$id.$ext"
                    val field = nodes().first { it.isVisibleToUser && it.className?.toString() == "android.widget.EditText" }
                    assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, filename) }))
                    waitFor("Save").performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    val savedUntil = System.currentTimeMillis() + 10000
                    while(staged.exists() && System.currentTimeMillis() < savedUntil) Thread.sleep(100)
                    assertFalse("Completed export removes staging", staged.exists())
                    fun shell(command: String): ByteArray = android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
                    try {
                        val actual = shell("cat /sdcard/Download/$filename")
                        assertArrayEquals("Saved $ext reopens with identical content", expected, actual)
                    } finally { shell("rm -f /sdcard/Download/$filename") }

                }
            }
        } finally { audio.delete(); db.syntheticTests().delete(id); app.clearMapViews(id,true); db.close() }
    }
}
