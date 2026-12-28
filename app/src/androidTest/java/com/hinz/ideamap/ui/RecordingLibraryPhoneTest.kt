package com.hinz.ideamap.ui

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.data.IdeaMapDatabase
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.redaction.RedactionDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RecordingLibraryPhoneTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation

    @Test
    fun organizesAndDeletesFictionalRecordings(): Unit = runBlocking {
        val context = instrumentation.targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").build()
        val prefix = "A0 Fictional " + UUID.randomUUID().toString().take(8)
        val seedFolder = "$prefix Existing"
        val newFolder = "$prefix Folder"
        val renamedFolder = "$prefix Renamed"
        val folders = setOf(seedFolder, newFolder, renamedFolder)
        val newest = maxOf(System.currentTimeMillis(), app.repository.sessions.first().maxOfOrNull { it.createdAt } ?: 0L)
        val recordings = (1..6).map { index ->
            val id = UUID.randomUUID().toString()
            Session(
                id, newest + 7 - index, File(context.filesDir, "recordings/$id.wav").path,
                16_000, index * 1_000L, RecordingStatus.RECORDED, name = "$prefix $index",
            )
        }
        val names = recordings.map { checkNotNull(it.name) }
        val (one, two, three, four, five) = names

        try {
            for (session in recordings) {
                val audio = File(session.audioPath)
                check(audio.parentFile!!.isDirectory || audio.parentFile!!.mkdirs())
                val bytes = session.durationMs * session.sampleRate / 500
                audio.writeBytes(WavFile.header(session.sampleRate, bytes) + ByteArray(bytes.toInt()))
                database.sessions().insert(session)
            }
            val readyRecording = recordings[0].id
            val transcript = "A fictional map describes a rehearsal."
            database.redactions().insert(RedactionDraft(readyRecording, "fixture", transcript, transcript, "{}", state = "SUCCEEDED"))
            app.folders.create(seedFolder)
            val seedId = app.folders.folders.first().single { it.name == seedFolder }.id
            app.folders.move(listOf(recordings[4].id), seedId)

            ActivityScenario.launch(MainActivity::class.java).use {
                awaitLabel("Recent recordings")
                awaitLabel("Home")
                awaitLabel("Library")
                awaitLabel(one)
                val recent = mutableSetOf<String>()
                repeat(6) {
                    names.filterTo(recent) { find(it) != null }
                    scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                }
                assertEquals(names.take(5).toSet(), recent)
                Log.i("IdeaMapLibraryCheck", "Five newest Home recordings, including a filed recording")

                click("Select")
                click(one)
                click(two)
                awaitLabel("2 selected")
                assertNull("Home tab is replaced by the selection actions", find("Home"))
                assertNull("Library tab is replaced by the selection actions", find("Library"))
                click("Delete")
                awaitLabel("Delete 2 recordings?")
                click("Cancel")
                awaitLabel("2 selected")
                assertNotNull(app.repository.get(recordings[0].id))
                assertNotNull(app.repository.get(recordings[1].id))
                click("Done")
                click("Library")

                setText("Search Library", prefix)
                awaitLabel(seedFolder)
                awaitLabel(one)
                click("Home")
                awaitLabel("Recent recordings")
                click("Library")
                waitFor("Library search persists across destination tabs") {
                    descendants(root()).any { it.isEditable && it.text?.toString() == prefix }
                }
                bringIntoView(five)
                assertTrue("Global search shows the folder on a filed recording row", containsLabelOnRow(five, seedFolder))

                click("Filter & sort")
                click("Items · All items")
                click("Folders only")
                awaitLabel("Options for $seedFolder")
                waitFor("folders-only results") { find("Options for $seedFolder") != null && find(one) == null }
                click("Items · Folders only")
                click("Recordings only")
                awaitLabel(one)
                waitFor("folder row hidden") { find("Options for $seedFolder") == null }
                click("Items · Recordings only")
                click("All items")
                click("Hide filters")
                Log.i("IdeaMapLibraryCheck", "Global search and item filters separate fixture folders and recordings")

                click("New folder")
                setText("Folder name", newFolder)
                click("Create")
                awaitLabel("Options for $newFolder")
                val destinationId = app.folders.folders.first().single { folder -> folder.name == newFolder }.id
                click("Select")
                click(one)
                click(two)
                awaitLabel("2 selected")
                click("Move")
                awaitLabel("Move to folder")
                click(newFolder)
                click("Move")
                await("folder move recorded") {
                    app.folders.memberships.first().count { membership ->
                        membership.sessionId in recordings.take(2).map { it.id } && membership.folderId == destinationId
                    } == 2
                }
                openFixtureFolder(newFolder)
                awaitLabel("Search this folder")
                setText("Search this folder", two.removePrefix("A0 Fictional "))
                awaitLabel(two)
                waitFor("folder search results") { find(two) != null && find(one) == null }
                click("Search all of Library")
                awaitLabel("Search Library")
                awaitLabel(two)
                waitFor("global search shows the moved recording's folder") {
                    containsLabelOnRow(two, newFolder)
                }
                setText("Search Library", prefix)
                openFixtureFolder(newFolder)
                awaitLabel("Search this folder")

                click("Filter & sort")
                click("Status · All statuses")
                click("Map ready")
                awaitLabel(one)
                waitFor("map-ready results") { find(one) != null && find(two) == null }
                click("Status · Map ready")
                click("No map yet")
                awaitLabel(two)
                waitFor("no-map results") { find(two) != null && find(one) == null }
                click("Status · No map yet")
                click("All statuses")
                assertAbove(one, two)
                click("Sort · Newest first")
                click("Oldest first")
                assertAbove(two, one)
                click("Sort · Oldest first")
                click("Name A–Z")
                assertAbove(one, two)
                click("Sort · Name A–Z")
                click("Longest first")
                assertAbove(two, one)
                click("← Library")
                setText("Search Library", prefix)
                click("Options for $newFolder")
                click("Rename")
                setText("Folder name", renamedFolder)
                click("Save")
                awaitLabel("Options for $renamedFolder")
                click("Options for $renamedFolder")
                click("Delete folder")
                awaitLabel("Delete folder?")
                click("Delete folder")
                await("folder removed") { app.folders.folders.first().none { it.name == renamedFolder } }
                assertNotNull(app.repository.get(recordings[0].id))
                assertNotNull(app.repository.get(recordings[1].id))
                assertTrue("Folder deletion unfiles its recordings", app.folders.memberships.first().none {
                    it.sessionId in recordings.take(2).map { recording -> recording.id }
                })
                Log.i("IdeaMapLibraryCheck", "Folder create, bulk move, scoped search, map status filters, four sort orders, rename and unfile")

                click("Select")
                click(three)
                click(four)
                awaitLabel("2 selected")
                click("Delete")
                awaitLabel("Delete 2 recordings?")
                click("Delete")
                await("both recordings deleted") {
                    recordings.subList(2, 4).all { app.repository.get(it.id) == null && !File(it.audioPath).exists() }
                }
                assertNotNull(app.repository.get(recordings[0].id))
                assertNotNull(app.repository.get(recordings[1].id))
                assertNotNull(app.repository.get(recordings[4].id))
                Log.i("IdeaMapLibraryCheck", "Home bulk delete canceled and Library bulk delete removed exactly two fixtures")

                click("Home")
                awaitLabel("Recent recordings")
                click("Select")
                awaitLabel("0 selected")
                click(one)
                awaitLabel("1 selected")
                click(two)
                awaitLabel("2 selected")
                click("Delete")
                awaitLabel("Delete 2 recordings?")
                click("Delete")
                await("both Home recordings deleted") {
                    recordings.take(2).all { app.repository.get(it.id) == null && !File(it.audioPath).exists() }
                }
                assertNotNull(app.repository.get(recordings[4].id))
                assertNotNull(app.repository.get(recordings[5].id))
                Log.i("IdeaMapLibraryCheck", "Home bulk delete confirmed and preserved the other fictional recordings")
            }
        } finally {
            try {
                for (session in recordings) {
                    app.repository.delete(session.id)
                    File(session.audioPath).delete()
                    app.clearMapViews(session.id)
                }
                for (folder in app.folders.folders.first().filter { it.name in folders }) app.folders.delete(folder.id)
            } finally {
                database.close()
            }
        }
    }

    private fun openFixtureFolder(name: String) {
        setText("Search Library", name.removePrefix("A0 Fictional "))
        awaitLabel("Options for $name")
        click(name)
    }

    private fun assertAbove(first: String, second: String) {
        bringIntoView(second)
        waitFor("recording order") {
            val a = find(first) ?: return@waitFor false
            val b = find(second) ?: return@waitFor false
            Rect().also(a::getBoundsInScreen).top < Rect().also(b::getBoundsInScreen).top
        }
    }

    private fun containsLabelOnRow(recording: String, label: String): Boolean {
        var candidate = find(recording)
        while (candidate != null) {
            if (candidate.isClickable) return descendants(candidate).any { matches(it, label) }
            candidate = candidate.parent
        }
        return false
    }

    private fun setText(label: String, value: String) {
        bringIntoView(label)
        waitFor("edit $label") {
            val editable = descendants(root()).firstOrNull { it.isVisibleToUser && it.isEditable }
            editable?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }) == true
        }
        instrumentation.waitForIdleSync()
    }

    private fun click(label: String) {
        bringIntoView(label)
        waitFor("action $label") {
            var node = find(label)
            while (node != null) {
                if (node.isClickable && node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@waitFor true
                node = node.parent
            }
            false
        }
        instrumentation.waitForIdleSync()
    }

    private fun awaitLabel(label: String) {
        bringIntoView(label)
        waitFor(label) { find(label) != null }
    }

    private fun bringIntoView(label: String) {
        if (find(label) != null) return
        for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            for (attempt in 0 until 8) {
                if (find(label) != null) return
                if (!scroll(direction)) break
            }
        }
    }

    private fun scroll(direction: Int): Boolean {
        val node = descendants(root()).firstOrNull {
            it.isVisibleToUser && it.actionList.any { action -> action.id == direction }
        }
        val moved = node?.performAction(direction) == true
        if (moved) SystemClock.sleep(250)
        return moved
    }

    private fun find(label: String) = descendants(root()).firstOrNull { it.isVisibleToUser && matches(it, label) }

    private fun matches(node: AccessibilityNodeInfo, label: String): Boolean =
        listOf(node.text, node.contentDescription, node.hintText).any { value ->
            value?.toString()?.lines()?.contains(label) == true
        }

    private fun root(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        return automation.rootInActiveWindow
    }

    private fun descendants(node: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
        if (node != null) {
            yield(node)
            for (index in 0 until node.childCount) yieldAll(descendants(node.getChild(index)))
        }
    }

    private fun waitFor(label: String, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return true
            SystemClock.sleep(100)
        }
        error("Missing fictional Library test state: $label")
    }

    private suspend fun await(label: String, condition: suspend () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            kotlinx.coroutines.delay(100)
        }
        error("Missing fictional Library test state: $label")
    }
}
