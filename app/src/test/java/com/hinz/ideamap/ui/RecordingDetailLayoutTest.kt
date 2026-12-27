package com.hinz.ideamap.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingDetailLayoutTest {
    @Test fun measuredPhoneLandscapeFitsTwoReadablePanes() {
        assertEquals(2, detailPaneCapacity(649f, 1.08f))
        assertEquals(1, detailPaneCapacity(649f, 1.3f))
        assertEquals(1, detailPaneCapacity(360f, 1f))
        assertEquals(3, detailPaneCapacity(1000f, 1.08f))
    }

    @Test fun preferredArrangementsReturnWhenTheyFit() {
        for (arrangement in DetailArrangement.entries) {
            val narrow = arrangement.fittedPanes(1)
            assertEquals(listOf(DetailPane.AUDIO), visibleDetailPanes(narrow, 1, DetailPane.AUDIO, null))
            assertEquals(arrangement.panes, arrangement.fittedPanes(3))
        }
        assertEquals(DetailArrangement.MAP_TRANSCRIPT.panes, DetailArrangement.ALL.fittedPanes(2))
    }

    @Test fun revealingAudioKeepsMapAndCanRestoreThePreferredPair() {
        val fitted = DetailArrangement.MAP_TRANSCRIPT.fittedPanes(2)
        assertEquals(DetailArrangement.MAP_AUDIO.panes, visibleDetailPanes(fitted, 2, DetailPane.AUDIO, DetailPane.AUDIO))
        assertEquals(DetailArrangement.ALL.panes, visibleDetailPanes(fitted, 3, DetailPane.AUDIO, DetailPane.AUDIO))
        assertEquals(fitted, visibleDetailPanes(fitted, 2, DetailPane.AUDIO, null))
    }
}
