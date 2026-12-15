package com.deckman2k.ankiwidget.data.model

enum class GradingMode(val storageKey: String) {
    /** 2-button mode: Fail (Again = 1) on left, Pass (Good = 3) on right. */
    PASS_FAIL("pass_fail"),

    /** 4-button mode: Again (1), Hard (2), Good (3), Easy (4) from left to right. */
    FOUR_BUTTON("four_button");

    companion object {
        fun fromStorageKey(key: String?): GradingMode {
            return entries.firstOrNull { it.storageKey == key } ?: PASS_FAIL
        }
    }
}

enum class ReviewEase(val value: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4);

    companion object {
        fun fromInt(value: Int): ReviewEase? = entries.firstOrNull { it.value == value }
    }
}

data class DeckInfo(
    val id: Long,
    val name: String,
    val newCount: Int,
    val learnCount: Int,
    val reviewCount: Int
) {
    val totalDue: Int
        get() = newCount + learnCount + reviewCount
}

data class DueCard(
    val noteId: Long,
    val cardOrd: Int,
    val deckId: Long?,
    val deckName: String?,
    val questionHtml: String,
    val answerHtml: String,
    val buttonCount: Int,
    val nextReviewTimes: List<String>,
    val frontWordHtml: String? = null,
    val frontSentenceHtml: String? = null,
    val backWordHtml: String? = null,
    val backSentenceHtml: String? = null,
    val backDefinitionHtml: String? = null
) {
    /**
     * Returns interval label for a 1-based ease (1..4) if available from AnkiDroid's
     * NEXT_REVIEW_TIMES JSON array, taking into account 2/3/4-button cards.
     */
    fun intervalLabelForEase(ease: ReviewEase): String? {
        if (nextReviewTimes.isEmpty()) return null
        val index = when {
            buttonCount == 2 -> when (ease) {
                ReviewEase.AGAIN -> 0
                ReviewEase.GOOD -> 1
                else -> return null
            }
            buttonCount == 3 -> when (ease) {
                ReviewEase.AGAIN -> 0
                ReviewEase.GOOD -> 1
                ReviewEase.EASY -> 2
                else -> return null
            }
            else -> ease.value - 1
        }
        return nextReviewTimes.getOrNull(index)?.takeIf { it.isNotBlank() }
    }
}

sealed interface AnkiConnectionStatus {
    data object Ready : AnkiConnectionStatus
    data object AnkiDroidNotInstalled : AnkiConnectionStatus
    data object PermissionDenied : AnkiConnectionStatus
    data class ApiDisabledOrUnavailable(val message: String) : AnkiConnectionStatus
}

sealed interface ReviewQueueResult {
    data class CardAvailable(
        val card: DueCard,
        val dueCount: Int?
    ) : ReviewQueueResult

    data object AllDone : ReviewQueueResult

    data class Unavailable(val status: AnkiConnectionStatus) : ReviewQueueResult
}

sealed interface SubmitReviewResult {
    data object Success : SubmitReviewResult
    data object StaleCard : SubmitReviewResult
    data class Error(val message: String) : SubmitReviewResult
}
