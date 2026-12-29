package com.hinz.ideamap.render

import android.app.Instrumentation
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Real Storage Access Framework coverage for the Obsidian folder export. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 31)
@RequiresApi(31)
class ObsidianExportDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun visibleNodes(): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            result += node
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(instrumentation.uiAutomation.rootInActiveWindow)
        return result.filter { it.isVisibleToUser }
    }

    private fun action(label: String, action: Int = AccessibilityNodeInfo.ACTION_CLICK): Boolean {
        val node = visibleNodes().firstOrNull { it.text?.toString()?.equals(label, ignoreCase = true) == true }
            ?: return false
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            if (target.isClickable && target.performAction(action)) return true
            target = target.parent
        }
        return node.performAction(action)
    }

    private fun awaitAction(label: String) {
        val until = System.currentTimeMillis() + 12_000
        while (System.currentTimeMillis() < until) {
            if (action(label)) return
            Thread.sleep(100)
        }
        error("Timed out waiting to activate picker label: $label")
    }

    private fun awaitLabel(label: String, timeoutMs: Long = 12_000): AccessibilityNodeInfo {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            visibleNodes().firstOrNull { it.text?.toString()?.equals(label, ignoreCase = true) == true }
                ?.let { return it }
            Thread.sleep(100)
        }
        error("Timed out waiting for picker label: $label")
    }

    private fun snapshotNames(context: android.content.Context): Set<String> =
        context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("map-export-") }.map { it.name }.toSet()

    private fun awaitSnapshot(context: android.content.Context, before: Set<String>): File {
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until) {
            context.cacheDir.listFiles().orEmpty().firstOrNull { it.name.startsWith("map-export-") && it.name !in before }
                ?.let { return it }
            Thread.sleep(100)
        }
        error("Obsidian export did not stage its Markdown")
    }

    private fun waitForSnapshotRemoved(file: File) {
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until && file.exists()) Thread.sleep(100)
        assertFalse("This export's staging file is removed after completion or cancellation", file.exists())
    }

    private fun shell(command: String): ByteArray {
        val (output, input) = instrumentation.uiAutomation.executeShellCommandRw("sh")
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { result ->
            ParcelFileDescriptor.AutoCloseOutputStream(input).use { it.write("$command\n".toByteArray()) }
            result.readBytes()
        }
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun openExportPicker() {
        awaitAction("More")
        awaitAction("Export map")
        awaitAction("Choose format")
        awaitAction("Obsidian · Markdown note")
    }

    private fun openGeneratedFolder(folder: String) {
        awaitLabel(folder)
        awaitAction("Use this folder")
        // Android asks once before granting access to a selected directory.
        val allowUntil = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < allowUntil) {
            if (action("Allow")) return
            Thread.sleep(100)
        }
    }

    @Test fun folderExportCancelsCleansAndSavesMarkdownWithoutReplacement(): Unit = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val db = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()
        val id = "obsidian-export-test-" + UUID.randomUUID()
        val folder = "IdeaMap-Obsidian-" + UUID.randomUUID().toString().take(8)
        val absoluteFolder = "/sdcard/Documents/$folder"
        val initialFolder = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents/$folder")
        // Start the real picker in the isolated folder rather than browsing the owner's folders.
        val pickerStart = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT_TREE) {
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialFolder)
                }
                return null
            }
        }
        val json = """{"title":"Fictional garden","summary":"A garden plan.","nodes":[{"id":"n1","label":"Garden","detail":"Bring chairs","tier":0,"parent_id":null,"tags":[],"source_quote":"garden"}],"cross_links":[],"gaps":[],"suggested_layout":"mind_map"}"""
        val expectedMarkdown = MapExports.markdown(json).toByteArray(Charsets.UTF_8)
        val secondJson = json.replace("Bring chairs", "Bring a folding table")
        val secondMarkdown = MapExports.markdown(secondJson).toByteArray(Charsets.UTF_8)
        var folderCreated = false
        val testNoteNames = mutableSetOf<String>()
        try {
            db.syntheticTests().insert(SyntheticTest(id, "extras-test", "A garden", "test-only", System.currentTimeMillis(), "SUCCEEDED", json))
            folderCreated = shell("mkdir " + quote(absoluteFolder) + "; echo $?").decodeToString().trim() == "0"
            assertTrue("Generated test folder created", folderCreated)
            instrumentation.addMonitor(pickerStart)

            ActivityScenario.launch<MindMapActivity>(
                Intent(context, MindMapActivity::class.java).putExtra(MindMapActivity.TEST_ID, id)
            ).use { scenario ->
                var loaded = false
                val loadUntil = System.currentTimeMillis() + 25_000
                while (System.currentTimeMillis() < loadUntil && !loaded) {
                    scenario.onActivity { loaded = it.findViewById<TextView>(R.id.map_status).text.toString().startsWith("Offline map") }
                    Thread.sleep(100)
                }
                assertTrue("Synthetic map loaded", loaded)

                // Backing out of the real picker must discard the staged Markdown.
                var before = snapshotNames(context)
                openExportPicker()
                val cancelledSnapshot = awaitSnapshot(context, before)
                awaitLabel(folder)
                awaitLabel("Use this folder")
                repeat(5) {
                    val pickerVisible = visibleNodes().any { node -> node.text?.toString()?.equals("Use this folder", ignoreCase = true) == true }
                    if (cancelledSnapshot.exists() && pickerVisible) {
                        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                        Thread.sleep(350)
                    }
                }
                waitForSnapshotRemoved(cancelledSnapshot)
                assertEquals("Cancellation leaves the test folder empty", "", shell("ls -A " + quote(absoluteFolder)).decodeToString().trim())
                Log.i("IdeaMapObsidianTest", "Canceled the folder picker. Snapshot removed and fixture folder stayed empty.")

                // First save into the isolated generated folder.
                before = snapshotNames(context)
                openExportPicker()
                val firstSnapshot = awaitSnapshot(context, before)
                assertArrayEquals("Staged content matches the Markdown renderer", expectedMarkdown, firstSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(firstSnapshot)
                val noteName = obsidianNoteName("Fictional garden")
                testNoteNames += noteName
                val firstPath = "$absoluteFolder/$noteName"
                assertArrayEquals("Saved note is the expected UTF-8 Markdown", expectedMarkdown, shell("cat " + quote(firstPath)))

                // A changed second payload makes accidental replacement observable.
                val filesBeforeSecondSave = shell("ls -1 " + quote(absoluteFolder)).decodeToString().lineSequence().filter { it.isNotBlank() }.toSet()
                before = snapshotNames(context)
                scenario.onActivity { it.extras.json = secondJson }
                openExportPicker()
                val secondSnapshot = awaitSnapshot(context, before)
                assertArrayEquals("Second staged content reflects the changed map", secondMarkdown, secondSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(secondSnapshot)
                assertArrayEquals("An existing vault note is never replaced", expectedMarkdown, shell("cat " + quote(firstPath)))
                val listing = shell("ls -1 " + quote(absoluteFolder)).decodeToString().lineSequence().filter { it.isNotBlank() }.toList()
                val newName = listing.singleOrNull { it !in filesBeforeSecondSave }
                assertNotNull("Second export gets a distinct filename", newName)
                val secondName = checkNotNull(newName)
                assertTrue("The new file is a Markdown note", secondName.endsWith(".md") && '/' !in secondName)
                testNoteNames += secondName
                assertArrayEquals("Second file contains the changed UTF-8 Markdown", secondMarkdown, shell("cat " + quote("$absoluteFolder/$secondName")))
                Log.i("IdeaMapObsidianTest", "Saved $noteName and $secondName. Both matched the expected Markdown bytes.")
            }
        } finally {
            instrumentation.removeMonitor(pickerStart)
            // Delete only notes this test created. rmdir leaves unexpected content untouched.
            if (folderCreated) {
                testNoteNames.forEach { shell("rm -f " + quote("$absoluteFolder/$it")) }
                assertEquals("Removed the isolated export folder", "0", shell("rmdir " + quote(absoluteFolder) + "; echo $?").decodeToString().trim())
            }
            db.syntheticTests().delete(id)
            app.clearMapViews(id, true)
            db.close()
        }
    }
}
