package com.deckman2k.ankiwidget.data

import com.deckman2k.ankiwidget.data.model.AnkiConnectionStatus
import com.deckman2k.ankiwidget.data.model.DeckInfo
import com.deckman2k.ankiwidget.data.model.ReviewEase
import com.deckman2k.ankiwidget.data.model.ReviewQueueResult
import com.deckman2k.ankiwidget.data.model.SubmitReviewResult

interface ReviewRepository {
    suspend fun checkStatus(): AnkiConnectionStatus
    suspend fun getDecks(): List<DeckInfo>
    suspend fun getNextDueCard(
        deckIds: List<Long> = emptyList(),
        lastServedDeckId: Long? = null
    ): ReviewQueueResult
    suspend fun submitReview(
        noteId: Long,
        cardOrd: Int,
        ease: ReviewEase,
        timeTakenMs: Long
    ): SubmitReviewResult

    suspend fun buryCard(noteId: Long, cardOrd: Int): SubmitReviewResult
}
