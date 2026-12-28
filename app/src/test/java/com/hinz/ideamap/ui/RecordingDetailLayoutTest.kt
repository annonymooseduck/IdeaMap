package com.hinz.ideamap.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingDetailLayoutTest {
    private val map = DetailPane.MAP
    private val transcript = DetailPane.TRANSCRIPT
    private val audio = DetailPane.AUDIO

    @Test fun measuredPhoneLandscapeFitsTwoReadableColumns() {
        assertEquals(2, detailPaneCapacity(649f, 1.08f))
        assertEquals(1, detailPaneCapacity(649f, 1.3f))
        assertEquals(1, detailPaneCapacity(360f, 1f))
        assertEquals(3, detailPaneCapacity(1000f, 1.08f))
    }

    @Test fun allSelectedPanesStayVisibleAcrossWidths() {
        val all = visibleDetailPanes(setOf(audio, transcript, map), audio, null)
        assertEquals(listOf(listOf(map, transcript, audio)), detailPaneColumns(all, 1))
        assertEquals(listOf(listOf(map), listOf(transcript, audio)), detailPaneColumns(all, 2))
        assertEquals(listOf(listOf(map), listOf(transcript), listOf(audio)), detailPaneColumns(all, 3))
    }

    @Test fun twoReadingPanesStackOrSitSideBySideAndAudioSharesItsCompanion() {
        val reading = listOf(map, transcript)
        assertEquals(listOf(reading), detailPaneColumns(reading, 1))
        assertEquals(listOf(listOf(map), listOf(transcript)), detailPaneColumns(reading, 2))
        for (companion in reading) {
            val withAudio = listOf(companion, audio)
            assertEquals(listOf(withAudio), detailPaneColumns(withAudio, 2))
        }
    }

    @Test fun sourceActionsRevealAudioWithoutDroppingThePreferredPanes() {
        val reading = setOf(map, transcript)
        assertEquals(listOf(map, transcript, audio), visibleDetailPanes(reading, map, audio))
        assertEquals(listOf(map, transcript), visibleDetailPanes(reading, audio, null))
        assertEquals(listOf(audio), visibleDetailPanes(setOf(map), audio, null))
    }
}
