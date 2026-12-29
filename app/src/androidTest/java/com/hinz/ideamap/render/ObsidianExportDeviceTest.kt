package com.hinz.ideamap.render

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.*
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.TimedSection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Real Storage Access Framework coverage for the Obsidian folder export. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 31)
class ObsidianExportDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun visibleNodes(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            result += node
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(instrumentation.uiAutomation.rootInActiveWindow)
        return result.filter { it.isVisibleToUser }
    }

    private fun find(label: String): AccessibilityNodeInfo? = visibleNodes().firstOrNull {
        it.text?.toString()?.equals(label, ignoreCase = true) == true ||
            it.contentDescription?.toString()?.equals(label, ignoreCase = true) == true
    }

    private fun action(label: String, action: Int = AccessibilityNodeInfo.ACTION_CLICK): Boolean {
        val node = find(label) ?: return false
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
        error("Timed out waiting to activate $label")
    }

    private fun awaitLabel(label: String, timeoutMs: Long = 12_000): AccessibilityNodeInfo {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            find(label)?.let { return it }
            Thread.sleep(100)
        }
        error("Timed out waiting for $label")
    }

    private fun snapshotNames(context: Context): Set<String> =
        context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("recording-export-") }.map { it.name }.toSet()

    private fun awaitSnapshot(context: Context, before: Set<String>, folder: String): File {
        awaitLabel(folder)
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until) {
            context.cacheDir.listFiles().orEmpty()
                .firstOrNull { it.name.startsWith("recording-export-") && it.name !in before }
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

    private fun openMapExportPicker() {
        openRecordingExport()
        awaitAction("Map")
        awaitAction("Choose format")
        awaitLabel("Obsidian · Markdown note")
        awaitAction("Choose vault folder")
    }

    private fun openRecordingExport() {
        awaitAction("Recording options")
        awaitAction("Export…")
        awaitLabel("Export recording")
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
        val title = "Fictional garden recording"
        val rate = 16_000
        val timedText = "The garden needs chairs."
        val oldText = "Bring old tools."
        val reviewedText = "Bring the folding table."
        val raw = "$timedText\n\n$oldText"
        val reviewed = "$timedText\n\n$reviewedText"
        val audio = File(context.filesDir, "recordings/$id.wav")
        val expectedMarkdown = MapExports.markdown(json).toByteArray(Charsets.UTF_8)
        val transcriptBody = "**00:02** $timedText\n\n$reviewedText"
        val expectedTranscript = "# $title\n\n$transcriptBody".toByteArray(Charsets.UTF_8)
        val expectedCombined = buildString {
            append("# $title\n\n## Map\n\n")
            append(MapExports.markdown(json, headingLevel = 3).trimEnd())
            append("\n\n## Reviewed transcript\n\n$transcriptBody")
        }.toByteArray(Charsets.UTF_8)
        var folderCreated = false
        val testNoteNames = mutableSetOf<String>()
        try {
            check(audio.parentFile!!.isDirectory || audio.parentFile!!.mkdirs())
            val frames = rate * 6
            audio.writeBytes(WavFile.header(rate, frames * 2L) + ByteArray(frames * 2))
            AudioLinks.save(audio, rate, listOf(
                TimedSection("", 0, 2L * rate),
                TimedSection(timedText, 2L * rate, 4L * rate),
                TimedSection(oldText, 4L * rate, 6L * rate),
            ))
            db.sessions().insert(Session(
                id, System.currentTimeMillis() + 60_000, audio.path, rate, 6_000, RecordingStatus.RECORDED,
                rawTranscript = raw, transcriptionStatus = TranscriptionStatus.DONE, name = title,
            ))
            db.cleanup().save(CleanupResult(id, status = "REVIEW", input = raw, cleanText = reviewed))
            db.redactions().insert(RedactionDraft(id, UUID.randomUUID().toString(), reviewed, reviewed, "{}",
                state = "SUCCEEDED", resultJson = json))
            folderCreated = shell("mkdir " + quote(absoluteFolder) + "; echo $?").decodeToString().trim() == "0"
            assertTrue("Generated test folder created", folderCreated)
            instrumentation.addMonitor(pickerStart)

            ActivityScenario.launch(MainActivity::class.java).use {
                awaitAction(title)

                // Backing out of the real picker must discard the staged Markdown.
                var before = snapshotNames(context)
                openMapExportPicker()
                val cancelledSnapshot = awaitSnapshot(context, before, folder)
                awaitLabel("Use this folder")
                repeat(5) {
                    val pickerVisible = find("Use this folder") != null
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
                openMapExportPicker()
                val firstSnapshot = awaitSnapshot(context, before, folder)
                assertArrayEquals("Staged content matches the Markdown renderer", expectedMarkdown, firstSnapshot.readBytes())
                val noteName = obsidianNoteName("Fictional garden")
                testNoteNames += noteName
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(firstSnapshot)
                val firstPath = "$absoluteFolder/$noteName"
                assertArrayEquals("Saved note is the expected UTF-8 Markdown", expectedMarkdown, shell("cat " + quote(firstPath)))

                // An edit to the existing note makes later accidental replacement observable.
                val editedNote = "Edited by the vault owner."
                shell("printf '%s' " + quote(editedNote) + " > " + quote(firstPath))
                assertEquals(editedNote, shell("cat " + quote(firstPath)).decodeToString())
                val filesBeforeSecondSave = shell("ls -1 " + quote(absoluteFolder)).decodeToString().lineSequence().filter { it.isNotBlank() }.toSet()
                before = snapshotNames(context)
                openMapExportPicker()
                val secondSnapshot = awaitSnapshot(context, before, folder)
                assertArrayEquals("The repeated export stages the map Markdown", expectedMarkdown, secondSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(secondSnapshot)
                assertEquals("An existing vault note is never replaced", editedNote, shell("cat " + quote(firstPath)).decodeToString())
                val listing = shell("ls -1 " + quote(absoluteFolder)).decodeToString().lineSequence().filter { it.isNotBlank() }.toList()
                val newName = listing.singleOrNull { it !in filesBeforeSecondSave }
                assertNotNull("Second export gets a distinct filename", newName)
                val secondName = checkNotNull(newName)
                assertTrue("The new file is a Markdown note", secondName.endsWith(".md") && '/' !in secondName)
                testNoteNames += secondName
                assertArrayEquals("Second file contains the expected UTF-8 Markdown", expectedMarkdown, shell("cat " + quote("$absoluteFolder/$secondName")))
                Log.i("IdeaMapObsidianTest", "Saved both map notes and preserved the edit made to the first note.")

                before = snapshotNames(context)
                openRecordingExport()
                awaitLabel("Map and transcript")
                awaitAction("Choose vault folder")
                val combinedSnapshot = awaitSnapshot(context, before, folder)
                val combinedName = obsidianNoteName(title)
                testNoteNames += combinedName
                assertArrayEquals("Combined note contains the map and timestamped reviewed transcript",
                    expectedCombined, combinedSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(combinedSnapshot)
                assertArrayEquals("Folder receives the combined note bytes", expectedCombined,
                    shell("cat " + quote("$absoluteFolder/$combinedName")))

                before = snapshotNames(context)
                awaitAction("Export transcript to Obsidian")
                val transcriptSnapshot = awaitSnapshot(context, before, folder)
                val transcriptName = obsidianNoteName("$title - Transcript")
                testNoteNames += transcriptName
                assertArrayEquals("Transcript shortcut stages only the reviewed text and verified timestamp",
                    expectedTranscript, transcriptSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(transcriptSnapshot)
                assertArrayEquals("Folder receives the reviewed transcript bytes", expectedTranscript,
                    shell("cat " + quote("$absoluteFolder/$transcriptName")))
                Log.i("IdeaMapObsidianTest", "Saved the combined note and the reviewed transcript with the verified 00:02 timestamp.")
            }
        } finally {
            instrumentation.removeMonitor(pickerStart)
            try {
                // Delete only notes this test created. rmdir leaves unexpected content untouched.
                if (folderCreated) {
                    testNoteNames.forEach { shell("rm -f " + quote("$absoluteFolder/$it")) }
                    assertEquals("Removed the isolated export folder", "0", shell("rmdir " + quote(absoluteFolder) + "; echo $?").decodeToString().trim())
                }
            } finally {
                db.sessions().delete(id)
                AudioLinks.file(audio).delete()
                audio.delete()
                app.clearMapViews(id)
                db.close()
            }
        }
    }
}
