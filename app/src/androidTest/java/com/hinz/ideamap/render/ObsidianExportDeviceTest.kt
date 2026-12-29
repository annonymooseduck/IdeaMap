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
    private val testSnapshots = mutableSetOf<File>()
    private val fictionalMap = """{"title":"Fictional garden","summary":"A garden plan.","nodes":[{"id":"n1","label":"Garden","detail":"Bring chairs","tier":0,"parent_id":null,"tags":[],"source_quote":"garden"}],"cross_links":[],"gaps":[],"suggested_layout":"mind_map"}"""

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

    private fun exportControl(label: String): AccessibilityNodeInfo {
        val path = generateSequence(awaitLabel(label)) { it.parent }.toList()
        return path.firstOrNull {
            !it.isEnabled || it.isClickable || it.isCheckable ||
                it.className?.toString() in setOf("android.widget.Button", "android.widget.RadioButton")
        } ?: error("No actionable accessibility node for $label")
    }

    private fun selectReviewedTranscript() {
        val bounds = android.graphics.Rect().also(awaitLabel("Reviewed transcript")::getBoundsInScreen)
        check(!bounds.isEmpty) { "Reviewed transcript choice has no visible bounds" }
        shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
        awaitLabel("Reviewed text with verified timestamps.")
    }

    private fun openRecentRecording(title: String) {
        val until = System.currentTimeMillis() + 12_000
        var nextScroll = 0L
        while (System.currentTimeMillis() < until) {
            if (action(title)) return
            val now = System.currentTimeMillis()
            if (find(title) == null && now >= nextScroll) {
                visibleNodes().firstOrNull { it.isScrollable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                nextScroll = now + 450
            }
            Thread.sleep(100)
        }
        error("Timed out waiting to open the fictional recording")
    }

    private fun assertExportOptions(map: Boolean, transcript: Boolean) {
        val expected = mapOf(
            "Map" to map,
            "Reviewed transcript" to transcript,
            "Map and transcript" to (map && transcript),
        )
        expected.forEach { (label, enabled) ->
            assertEquals("$label enabled state", enabled, exportControl(label).isEnabled)
        }
    }

    private fun database(context: Context): IdeaMapDatabase =
        Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()

    private fun snapshotNames(context: Context): Set<String> =
        context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("recording-export-") }.map { it.name }.toSet()

    private fun awaitSnapshot(context: Context, before: Set<String>, folder: String): File {
        awaitLabel(folder)
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until) {
            context.cacheDir.listFiles().orEmpty()
                .firstOrNull { it.name.startsWith("recording-export-") && it.name !in before }
                ?.let { return it.also(testSnapshots::add) }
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

    private fun folderContents(folder: String): Set<String> =
        shell("ls -1 " + quote(folder)).decodeToString().lineSequence().filter { it.isNotBlank() }.toSet()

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
        val db = database(context)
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
        val json = fictionalMap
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
                openRecentRecording(title)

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
                val filesBeforeSecondSave = folderContents(absoluteFolder)
                before = snapshotNames(context)
                openMapExportPicker()
                val secondSnapshot = awaitSnapshot(context, before, folder)
                assertArrayEquals("The repeated export stages the map Markdown", expectedMarkdown, secondSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(secondSnapshot)
                assertEquals("An existing vault note is never replaced", editedNote, shell("cat " + quote(firstPath)).decodeToString())
                val listing = folderContents(absoluteFolder)
                val newName = listing.singleOrNull { it !in filesBeforeSecondSave }
                assertNotNull("Second export gets a distinct filename", newName)
                val secondName = checkNotNull(newName)
                assertTrue("The new file is a Markdown note", secondName.endsWith(".md") && '/' !in secondName)
                testNoteNames += secondName
                assertArrayEquals("Second file contains the expected UTF-8 Markdown", expectedMarkdown, shell("cat " + quote("$absoluteFolder/$secondName")))
                Log.i("IdeaMapObsidianTest", "Saved both map notes and preserved the edit made to the first note.")

                before = snapshotNames(context)
                openRecordingExport()
                assertExportOptions(map = true, transcript = true)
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
                openRecordingExport()
                selectReviewedTranscript()
                awaitAction("Choose vault folder")
                val transcriptSnapshot = awaitSnapshot(context, before, folder)
                val transcriptName = obsidianNoteName("$title - Transcript")
                testNoteNames += transcriptName
                assertArrayEquals("Transcript menu stages only the reviewed text and verified timestamp",
                    expectedTranscript, transcriptSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(transcriptSnapshot)
                assertArrayEquals("Folder receives the reviewed transcript bytes", expectedTranscript,
                    shell("cat " + quote("$absoluteFolder/$transcriptName")))

                // A completed recording opens in Transcript, so the direct action is already available.
                val filesBeforeShortcut = folderContents(absoluteFolder)
                before = snapshotNames(context)
                awaitAction("Export transcript to Obsidian")
                val shortcutSnapshot = awaitSnapshot(context, before, folder)
                assertArrayEquals("Transcript shortcut stages the same reviewed Markdown", expectedTranscript, shortcutSnapshot.readBytes())
                openGeneratedFolder(folder)
                waitForSnapshotRemoved(shortcutSnapshot)
                val shortcutName = checkNotNull((folderContents(absoluteFolder) - filesBeforeShortcut).singleOrNull()) {
                    "Transcript shortcut must create one new Markdown note"
                }
                testNoteNames += shortcutName
                assertArrayEquals("The shortcut saves the reviewed text and verified timestamp", expectedTranscript,
                    shell("cat " + quote("$absoluteFolder/$shortcutName")))
                Log.i("IdeaMapObsidianTest", "Saved the combined note and both transcript routes with the verified 00:02 timestamp.")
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
                testSnapshots.forEach { it.delete() }
                db.sessions().delete(id)
                AudioLinks.file(audio).delete()
                audio.delete()
                app.clearMapViews(id)
                db.close()
            }
        }
    }

    @Test fun unavailableExportOptionsAreDisabled(): Unit = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val db = database(context)
        try {
            suspend fun verify(map: Boolean, transcript: Boolean, label: String) {
                val id = "obsidian-availability-test-" + UUID.randomUUID()
                val audio = File(context.filesDir, "recordings/$id.wav")
                val title = "Fictional export $label"
                val raw = "Bring the pots outside."
                val samples = 16_000
                try {
                    check(audio.parentFile!!.isDirectory || audio.parentFile!!.mkdirs())
                    audio.writeBytes(WavFile.header(samples, samples * 2L) + ByteArray(samples * 2))
                    db.sessions().insert(Session(
                        id, System.currentTimeMillis() + 60_000, audio.path, samples, 1_000, RecordingStatus.RECORDED,
                        rawTranscript = raw, transcriptionStatus = TranscriptionStatus.DONE, name = title,
                    ))
                    if (transcript) db.cleanup().save(CleanupResult(id, status = "REVIEW", input = raw, cleanText = raw))
                    if (map) {
                        db.redactions().insert(RedactionDraft(
                            id, UUID.randomUUID().toString(), raw, raw, "{}", state = "SUCCEEDED", resultJson = fictionalMap,
                        ))
                    }

                    ActivityScenario.launch(MainActivity::class.java).use {
                        openRecentRecording(title)
                        awaitLabel("Original transcript")
                        if (!transcript) {
                            assertFalse("Transcript shortcut is disabled for $label",
                                exportControl("Export transcript to Obsidian").isEnabled)
                        }
                        if (map || transcript) {
                            openRecordingExport()
                            assertExportOptions(map, transcript)
                            awaitAction("Cancel")
                        } else {
                            awaitAction("Recording options")
                            assertFalse("Export is disabled when both sources are unavailable", exportControl("Export…").isEnabled)
                        }
                    }
                } finally {
                    db.sessions().delete(id)
                    audio.delete()
                    app.clearMapViews(id)
                }
            }

            verify(map = true, transcript = false, label = "map only")
            verify(map = false, transcript = true, label = "transcript only")
            verify(map = false, transcript = false, label = "unreviewed only")
            Log.i("IdeaMapObsidianTest", "Confirmed disabled export choices for map-only, transcript-only, and unavailable recordings.")
        } finally {
            db.close()
        }
    }
}
