package com.deckman2k.ankiwidget.data.model

import com.deckman2k.ankiwidget.widget.decodeLongList
import com.deckman2k.ankiwidget.widget.decodeStringList
import com.deckman2k.ankiwidget.widget.encodeLongList
import com.deckman2k.ankiwidget.widget.encodeStringList
import com.deckman2k.ankiwidget.widget.formatDeckSelectionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReviewModelsTest {

    @Test
    fun gradingModeDefaultsToPassFail() {
        assertEquals(GradingMode.PASS_FAIL, GradingMode.fromStorageKey(null))
        assertEquals(GradingMode.PASS_FAIL, GradingMode.fromStorageKey("unknown"))
        assertEquals(GradingMode.FOUR_BUTTON, GradingMode.fromStorageKey("four_button"))
    }

    @Test
    fun intervalLabelsMapAcrossButtonCounts() {
        val fourBtn = DueCard(
            noteId = 1L,
            cardOrd = 0,
            deckId = 10L,
            deckName = "Japanese",
            questionHtml = "Q",
            answerHtml = "A",
            buttonCount = 4,
            nextReviewTimes = listOf("1m", "6m", "10m", "4d")
        )
        assertEquals("1m", fourBtn.intervalLabelForEase(ReviewEase.AGAIN))
        assertEquals("6m", fourBtn.intervalLabelForEase(ReviewEase.HARD))
        assertEquals("10m", fourBtn.intervalLabelForEase(ReviewEase.GOOD))
        assertEquals("4d", fourBtn.intervalLabelForEase(ReviewEase.EASY))

        val twoBtn = fourBtn.copy(buttonCount = 2, nextReviewTimes = listOf("1m", "1d"))
        assertEquals("1m", twoBtn.intervalLabelForEase(ReviewEase.AGAIN))
        assertNull(twoBtn.intervalLabelForEase(ReviewEase.HARD))
        assertEquals("1d", twoBtn.intervalLabelForEase(ReviewEase.GOOD))
    }

    @Test
    fun nextReviewTimesRoundTrip() {
        val times = listOf("1m", "10m", "1d", "4d")
        assertEquals(times, decodeStringList(encodeStringList(times)))
    }

    @Test
    fun deckIdsAndSelectionSummaryWorkForZeroOneAndMany() {
        val decks = listOf(
            DeckInfo(10L, "Mined", 1, 0, 2),
            DeckInfo(20L, "JLPT N2", 0, 1, 3),
            DeckInfo(30L, "Kanji", 0, 0, 1)
        )
        assertEquals(listOf(10L, 20L), decodeLongList(encodeLongList(listOf(10L, 20L))))
        assertEquals("All Decks", formatDeckSelectionSummary(emptyList(), decks))
        assertEquals("Mined", formatDeckSelectionSummary(listOf(10L), decks))
        assertEquals("Mined, JLPT N2", formatDeckSelectionSummary(listOf(10L, 20L), decks))
        assertEquals("Mined +2", formatDeckSelectionSummary(listOf(10L, 20L, 30L), decks))
    }
}
