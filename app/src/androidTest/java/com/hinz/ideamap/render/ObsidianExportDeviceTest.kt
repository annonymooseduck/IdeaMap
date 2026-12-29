package com.hinz.ideamap.render

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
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

    private fun shell(command: String): ByteArray =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).use { it.readBytes() }

    private fun openGeneratedFolder(folder: String) {
        // ACTION_OPEN_DOCUMENT_TREE is rendered by DocumentsUI on the supported test device.
        // The test folder is uniquely generated under public Documents and contains no user data.
        val rootButton = visibleNodes().firstOrNull {
            it.contentDescription?.toString()?.contains("Show roots", ignoreCase = true) == true ||
                it.text?.toString()?.contains("Show roots", ignoreCase = true) == true
        }
        if (rootButton != null) {
            var target: AccessibilityNodeInfo? = rootButton
            while (target != null && !target.isClickable) target = target.parent
            target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        awaitAction("Internal storage")
        awaitAction("Documents")
        awaitAction(folder)
        awaitAction("Use this folder")
        // Android asks once before granting access to a selected directory.
        val allowUntil = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < allowUntil) {
            if (action("Allow")) return
            Thread.sleep(100)
        }
    }

    @Test fun folderExportCancelsCleansAndSavesMarkdownWithoutReplacement() = runBlocking {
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
        val json = """{"title":"Fictional garden","summary":"A garden plan.","nodes":[{"id":"n1","label":"Garden","detail":"Bring chairs","tier":0,"parent_id":null,"tags":[],"source_quote":"garden"}],"cross_links":[],"gaps":[],"suggested_layout":"mind_map"}"""
        val expectedMarkdown = MapExports.markdown(json).toByteArray(Charsets.UTF_8)
        val secondJson = json.replace("Bring chairs", "Bring a folding table")
        val secondMarkdown = MapExports.markdown(secondJson).toByteArray(Charsets.UTF_8)
        var folderCreated = false
        val testNoteNames = mutableSetOf<String>()
        try {
            db.syntheticTests().insert(SyntheticTest(id, "extras-test", "A garden", "test-only", System.currentTimeMillis(), "SUCCEEDED", json))
            folderCreated = shell("mkdir '$absoluteFolder' 2>/dev/null; echo $? ").decodeToString().trim() == "0"
            assertTrue("Generated test folder created", folderCreated)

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
                scenario.onActivity { it.extras.export(4) }
                val cancelledSnapshot = awaitSnapshot(context, before)
                awaitLabel("Use this folder")
                instrumentation.uiAutomation.performGlobalAction(1)
                waitForSnapshotRemoved(cancelledSnapshot)

                // First save into the isolated generated folder.
                before = snapshotNames(context)
                scenario.onActivity { it.extras.export(4) }
                val firstSnapshot = awaitSnapshot(context, before)
                assertArrayEquals("Staged content matches the Markdown renderer", expectedMarkdown, firstSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(firstSnapshot)
                val noteName = obsidianNoteName("Fictional garden")
                testNoteNames += noteName
                val firstPath = "$absoluteFolder/$noteName"
                assertArrayEquals("Saved note is the expected UTF-8 Markdown", expectedMarkdown, shell("cat '$firstPath'"))

                // A changed second payload makes accidental replacement observable.
                val filesBeforeSecondSave = shell("ls -1 '$absoluteFolder'").decodeToString().lineSequence().filter { it.isNotBlank() }.toSet()
                before = snapshotNames(context)
                scenario.onActivity { it.extras.json = secondJson; it.extras.export(4) }
                val secondSnapshot = awaitSnapshot(context, before)
                assertArrayEquals("Second staged content reflects the changed map", secondMarkdown, secondSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(secondSnapshot)
                assertArrayEquals("An existing vault note is never replaced", expectedMarkdown, shell("cat '$firstPath'"))
                val listing = shell("ls -1 '$absoluteFolder'").decodeToString().lineSequence().filter { it.isNotBlank() }.toList()
                val newName = listing.singleOrNull { it !in filesBeforeSecondSave }
                assertNotNull("Second export gets a distinct filename", newName)
                testNoteNames += checkNotNull(newName)
                assertArrayEquals("Second file contains the changed UTF-8 Markdown", secondMarkdown, shell("cat '$absoluteFolder/$newName'"))
            }
        } finally {
            // Delete only notes this test created; rmdir leaves unexpected content untouched.
            if (folderCreated) {
                testNoteNames.forEach { shell("rm -f '$absoluteFolder/$it'") }
                shell("rmdir '$absoluteFolder' 2>/dev/null")
            }
            db.syntheticTests().delete(id)
            app.clearMapViews(id, true)
            db.close()
        }
    }
}
