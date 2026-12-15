package com.deckman2k.ankiwidget.widget

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.deckman2k.ankiwidget.data.model.DeckInfo
import com.deckman2k.ankiwidget.data.model.GradingMode
import org.json.JSONArray

enum class WidgetStatus(val key: String) {
    IDLE("idle"),
    CARD("card"),
    ALL_DONE("all_done"),
    ERROR_NOT_INSTALLED("error_not_installed"),
    ERROR_PERMISSION("error_permission"),
    ERROR_API("error_api");

    companion object {
        fun fromKey(key: String?): WidgetStatus =
            entries.firstOrNull { it.key == key } ?: IDLE
    }
}

data class WidgetStateSnapshot(
    val deckIds: List<Long>,
    val deckName: String,
    val lastServedDeckId: Long?,
    val configured: Boolean,
    val gradingMode: GradingMode,
    val furiganaEnabled: Boolean,
    val status: WidgetStatus,
    val errorMessage: String?,
    val noteId: Long,
    val cardOrd: Int,
    val cardDeckName: String?,
    val dueCount: Int?,
    val questionHtml: String,
    val answerHtml: String,
    val frontWordHtml: String?,
    val frontSentenceHtml: String?,
    val backWordHtml: String?,
    val backSentenceHtml: String?,
    val backDefinitionHtml: String?,
    val buttonCount: Int,
    val nextReviewTimes: List<String>,
    val showingAnswer: Boolean,
    val shownAtElapsedMs: Long,
    val noticeMessage: String?
)

object WidgetPrefsKeys {
    val DECK_ID = longPreferencesKey("deck_id")
    val DECK_IDS = stringPreferencesKey("deck_ids")
    val DECK_NAME = stringPreferencesKey("deck_name")
    val LAST_SERVED_DECK_ID = longPreferencesKey("last_served_deck_id")
    val CONFIGURED = booleanPreferencesKey("configured")
    val GRADING_MODE = stringPreferencesKey("grading_mode")
    val FURIGANA_ENABLED = booleanPreferencesKey("furigana_enabled")

    val STATUS = stringPreferencesKey("status")
    val ERROR_MESSAGE = stringPreferencesKey("error_message")

    val NOTE_ID = longPreferencesKey("note_id")
    val CARD_ORD = intPreferencesKey("card_ord")
    val CARD_DECK_NAME = stringPreferencesKey("card_deck_name")
    val DUE_COUNT = intPreferencesKey("due_count")
    val QUESTION_HTML = stringPreferencesKey("question_html")
    val ANSWER_HTML = stringPreferencesKey("answer_html")
    val FRONT_WORD_HTML = stringPreferencesKey("front_word_html")
    val FRONT_SENTENCE_HTML = stringPreferencesKey("front_sentence_html")
    val BACK_WORD_HTML = stringPreferencesKey("back_word_html")
    val BACK_SENTENCE_HTML = stringPreferencesKey("back_sentence_html")
    val BACK_DEFINITION_HTML = stringPreferencesKey("back_definition_html")
    val BUTTON_COUNT = intPreferencesKey("button_count")
    val NEXT_REVIEW_TIMES = stringPreferencesKey("next_review_times")
    val SHOWING_ANSWER = booleanPreferencesKey("showing_answer")
    val SHOWN_AT_ELAPSED_MS = longPreferencesKey("shown_at_elapsed_ms")
    val NOTICE_MESSAGE = stringPreferencesKey("notice_message")

    const val ALL_DECKS_ID = -1L
}

fun Preferences.toWidgetSnapshot(): WidgetStateSnapshot {
    val multiIds = decodeLongList(this[WidgetPrefsKeys.DECK_IDS])
    val legacyDeckId = this[WidgetPrefsKeys.DECK_ID] ?: WidgetPrefsKeys.ALL_DECKS_ID
    val resolvedDeckIds = when {
        this.contains(WidgetPrefsKeys.DECK_IDS) -> multiIds.filter { it > 0L }.distinct()
        legacyDeckId > 0L -> listOf(legacyDeckId)
        else -> emptyList()
    }

    val rawDueCount = this[WidgetPrefsKeys.DUE_COUNT] ?: -1
    val nextTimes = decodeStringList(this[WidgetPrefsKeys.NEXT_REVIEW_TIMES])
    val lastServed = (this[WidgetPrefsKeys.LAST_SERVED_DECK_ID] ?: -1L).takeIf { it > 0L }
    val configured = this[WidgetPrefsKeys.CONFIGURED] ?: (this[WidgetPrefsKeys.STATUS] != null)

    return WidgetStateSnapshot(
        deckIds = resolvedDeckIds,
        deckName = this[WidgetPrefsKeys.DECK_NAME] ?: "All Decks",
        lastServedDeckId = lastServed,
        configured = configured,
        gradingMode = GradingMode.fromStorageKey(this[WidgetPrefsKeys.GRADING_MODE]),
        furiganaEnabled = this[WidgetPrefsKeys.FURIGANA_ENABLED] ?: true,
        status = WidgetStatus.fromKey(this[WidgetPrefsKeys.STATUS]),
        errorMessage = this[WidgetPrefsKeys.ERROR_MESSAGE],
        noteId = this[WidgetPrefsKeys.NOTE_ID] ?: -1L,
        cardOrd = this[WidgetPrefsKeys.CARD_ORD] ?: 0,
        cardDeckName = this[WidgetPrefsKeys.CARD_DECK_NAME],
        dueCount = rawDueCount.takeIf { it >= 0 },
        questionHtml = this[WidgetPrefsKeys.QUESTION_HTML].orEmpty(),
        answerHtml = this[WidgetPrefsKeys.ANSWER_HTML].orEmpty(),
        frontWordHtml = this[WidgetPrefsKeys.FRONT_WORD_HTML],
        frontSentenceHtml = this[WidgetPrefsKeys.FRONT_SENTENCE_HTML],
        backWordHtml = this[WidgetPrefsKeys.BACK_WORD_HTML],
        backSentenceHtml = this[WidgetPrefsKeys.BACK_SENTENCE_HTML],
        backDefinitionHtml = this[WidgetPrefsKeys.BACK_DEFINITION_HTML],
        buttonCount = (this[WidgetPrefsKeys.BUTTON_COUNT] ?: 4).coerceIn(2, 4),
        nextReviewTimes = nextTimes,
        showingAnswer = this[WidgetPrefsKeys.SHOWING_ANSWER] ?: false,
        shownAtElapsedMs = this[WidgetPrefsKeys.SHOWN_AT_ELAPSED_MS] ?: 0L,
        noticeMessage = this[WidgetPrefsKeys.NOTICE_MESSAGE]
    )
}

fun formatDeckSelectionSummary(selectedIds: Collection<Long>, decks: List<DeckInfo>): String {
    val validIds = selectedIds.filter { it > 0L }.distinct()
    if (validIds.isEmpty()) return "All Decks"
    val selectedNames = validIds.mapNotNull { id -> decks.firstOrNull { it.id == id }?.name }
    if (selectedNames.isEmpty()) {
        return if (validIds.size == 1) "Selected Deck" else "${validIds.size} Decks"
    }
    if (selectedNames.size == 1) return selectedNames.first()
    val joined = selectedNames.joinToString(", ")
    return if (selectedNames.size == 2 && joined.length <= 26) {
        joined
    } else {
        "${selectedNames.first()} +${selectedNames.size - 1}"
    }
}

fun encodeStringList(items: List<String>): String {
    val arr = JSONArray()
    items.forEach { arr.put(it) }
    return arr.toString()
}

fun decodeStringList(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { index -> arr.optString(index, "") }
    }.getOrDefault(emptyList())
}

fun encodeLongList(items: Collection<Long>): String {
    val arr = JSONArray()
    items.forEach { arr.put(it) }
    return arr.toString()
}

fun decodeLongList(raw: String?): List<Long> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { index -> arr.optLong(index, -1L) }.filter { it > 0L }
    }.getOrDefault(emptyList())
}
