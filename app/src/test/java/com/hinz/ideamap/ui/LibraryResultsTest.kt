package com.hinz.ideamap.ui

import com.hinz.ideamap.data.RecordingFolder
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryResultsTest {
    private val folder = RecordingFolder("folder", "Garden projects", "garden projects")
    private val filed = recording("filed", 1, "Garden plan", 9000)
    private val unfiled = recording("unfiled", 2, "Garden notes", 3000)
    private val other = recording("other", 3, "Bike route", 1000)

    @Test fun rootShowsFoldersWithUnfiledRecordingsAndSearchFindsFiledRecordings() {
        val root = results()
        assertEquals(listOf(folder), root.folders)
        assertEquals(listOf(other, unfiled), root.recordings)

        val search = results(query = "  GARDEN ")
        assertEquals(listOf(folder), search.folders)
        assertEquals(listOf(unfiled, filed), search.recordings)
        assertEquals(listOf(filed), results(folderId = folder.id).recordings)
    }

    @Test fun itemTypeStatusAndOrderingRespectTheSearchScope() {
        assertEquals(LibraryResults(listOf(folder), emptyList()), results(items = LibraryItems.FOLDERS))
        assertEquals(listOf(filed, unfiled, other), results(items = LibraryItems.RECORDINGS, sort = LibrarySort.LONGEST).recordings)
        assertEquals(listOf(filed, unfiled), results(query = "garden", sort = LibrarySort.OLDEST).recordings)
        assertEquals(listOf(other, unfiled, filed), results(items = LibraryItems.RECORDINGS, sort = LibrarySort.NAME).recordings)
        assertEquals(listOf(filed), results(query = "garden", status = LibraryStatus.READY).recordings)
    }

    private fun results(
        folderId: String? = null,
        query: String = "",
        items: LibraryItems = LibraryItems.ALL,
        status: LibraryStatus = LibraryStatus.ALL,
        sort: LibrarySort = LibrarySort.NEWEST,
    ) = libraryResults(
        listOf(filed, unfiled, other), listOf(folder), mapOf(filed.id to folder.id),
        folderId, query, items, status, sort, setOf(filed.id), { it.name.orEmpty() },
    )

    private fun recording(id: String, createdAt: Long, name: String, duration: Long) =
        Session(id, createdAt, "/recordings/$id.wav", 16000, duration, RecordingStatus.RECORDED, name = name)
}
