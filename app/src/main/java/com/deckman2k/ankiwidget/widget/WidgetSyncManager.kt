package com.deckman2k.ankiwidget.widget

import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.deckman2k.ankiwidget.data.AnkiDroidRepository
import com.deckman2k.ankiwidget.data.ReviewRepository
import com.deckman2k.ankiwidget.data.model.AnkiConnectionStatus
import com.deckman2k.ankiwidget.data.model.GradingMode
import com.deckman2k.ankiwidget.data.model.ReviewQueueResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object WidgetSyncManager {

    // Serializes widget state reads/writes so background WorkManager refreshes cannot overwrite
    // freshly saved configuration from WidgetConfigActivity.
    private val syncMutex = Mutex()

    suspend fun saveConfigAndRefresh(
        context: Context,
        appWidgetId: Int,
        deckIds: List<Long>,
        deckName: String,
        gradingMode: GradingMode,
        furiganaEnabled: Boolean
    ) {
        val normalizedIds = deckIds.filter { it > 0L }.distinct()
        syncMutex.withLock {
            val manager = GlanceAppWidgetManager(context)
            val glanceId = manager.getGlanceIdBy(appWidgetId)
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                prefs.toMutablePreferences().apply {
                    this[WidgetPrefsKeys.DECK_ID] = normalizedIds.firstOrNull() ?: WidgetPrefsKeys.ALL_DECKS_ID
                    this[WidgetPrefsKeys.DECK_IDS] = encodeLongList(normalizedIds)
                    this[WidgetPrefsKeys.DECK_NAME] = deckName
                    this[WidgetPrefsKeys.CONFIGURED] = true
                    remove(WidgetPrefsKeys.LAST_SERVED_DECK_ID)
                    this[WidgetPrefsKeys.GRADING_MODE] = gradingMode.storageKey
                    this[WidgetPrefsKeys.FURIGANA_ENABLED] = furiganaEnabled
                }
            }
            refreshWidgetInternal(context, glanceId, AnkiDroidRepository(context), noticeMessage = null)
        }
    }

    suspend fun refreshAllWidgets(
        context: Context,
        repository: ReviewRepository = AnkiDroidRepository(context),
        onlyConfigured: Boolean = true
    ) {
        val manager = GlanceAppWidgetManager(context)
        val glanceIds = manager.getGlanceIds(AnkiReviewWidget::class.java)
        for (glanceId in glanceIds) {
            syncMutex.withLock {
                if (onlyConfigured) {
                    val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
                    if (!prefs.toWidgetSnapshot().configured) {
                        return@withLock
                    }
                }
                refreshWidgetInternal(context, glanceId, repository, noticeMessage = null)
            }
        }
    }

    suspend fun refreshWidget(
        context: Context,
        glanceId: GlanceId,
        repository: ReviewRepository = AnkiDroidRepository(context),
        noticeMessage: String? = null
    ) {
        syncMutex.withLock {
            refreshWidgetInternal(context, glanceId, repository, noticeMessage)
        }
    }

    private suspend fun refreshWidgetInternal(
        context: Context,
        glanceId: GlanceId,
        repository: ReviewRepository,
        noticeMessage: String?
    ) {
        val currentPrefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        val currentSnapshot = currentPrefs.toWidgetSnapshot()
        val result = repository.getNextDueCard(
            deckIds = currentSnapshot.deckIds,
            lastServedDeckId = currentSnapshot.lastServedDeckId
        )

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[WidgetPrefsKeys.CONFIGURED] = true
                if (noticeMessage != null) {
                    this[WidgetPrefsKeys.NOTICE_MESSAGE] = noticeMessage
                } else {
                    remove(WidgetPrefsKeys.NOTICE_MESSAGE)
                }

                when (result) {
                    is ReviewQueueResult.CardAvailable -> {
                        val card = result.card
                        this[WidgetPrefsKeys.STATUS] = WidgetStatus.CARD.key
                        remove(WidgetPrefsKeys.ERROR_MESSAGE)
                        this[WidgetPrefsKeys.NOTE_ID] = card.noteId
                        this[WidgetPrefsKeys.CARD_ORD] = card.cardOrd
                        if (card.deckId != null && card.deckId > 0L) {
                            this[WidgetPrefsKeys.LAST_SERVED_DECK_ID] = card.deckId
                        }
                        if (card.deckName != null) {
                            this[WidgetPrefsKeys.CARD_DECK_NAME] = card.deckName
                        } else {
                            remove(WidgetPrefsKeys.CARD_DECK_NAME)
                        }
                        this[WidgetPrefsKeys.DUE_COUNT] = result.dueCount ?: -1
                        this[WidgetPrefsKeys.QUESTION_HTML] = card.questionHtml
                        this[WidgetPrefsKeys.ANSWER_HTML] = card.answerHtml
                        setOrRemove(WidgetPrefsKeys.FRONT_WORD_HTML, card.frontWordHtml)
                        setOrRemove(WidgetPrefsKeys.FRONT_SENTENCE_HTML, card.frontSentenceHtml)
                        setOrRemove(WidgetPrefsKeys.BACK_WORD_HTML, card.backWordHtml)
                        setOrRemove(WidgetPrefsKeys.BACK_SENTENCE_HTML, card.backSentenceHtml)
                        setOrRemove(WidgetPrefsKeys.BACK_DEFINITION_HTML, card.backDefinitionHtml)
                        this[WidgetPrefsKeys.BUTTON_COUNT] = card.buttonCount
                        this[WidgetPrefsKeys.NEXT_REVIEW_TIMES] = encodeStringList(card.nextReviewTimes)
                        this[WidgetPrefsKeys.SHOWING_ANSWER] = false
                        this[WidgetPrefsKeys.SHOWN_AT_ELAPSED_MS] = SystemClock.elapsedRealtime()
                    }
                    ReviewQueueResult.AllDone -> {
                        this[WidgetPrefsKeys.STATUS] = WidgetStatus.ALL_DONE.key
                        remove(WidgetPrefsKeys.ERROR_MESSAGE)
                        this[WidgetPrefsKeys.DUE_COUNT] = 0
                        this[WidgetPrefsKeys.SHOWING_ANSWER] = false
                    }
                    is ReviewQueueResult.Unavailable -> {
                        when (val status = result.status) {
                            AnkiConnectionStatus.AnkiDroidNotInstalled -> {
                                this[WidgetPrefsKeys.STATUS] = WidgetStatus.ERROR_NOT_INSTALLED.key
                                this[WidgetPrefsKeys.ERROR_MESSAGE] =
                                    "AnkiDroid is not installed on this device."
                            }
                            AnkiConnectionStatus.PermissionDenied -> {
                                this[WidgetPrefsKeys.STATUS] = WidgetStatus.ERROR_PERMISSION.key
                                this[WidgetPrefsKeys.ERROR_MESSAGE] =
                                    "Grant AnkiDroid database permission in widget setup."
                            }
                            is AnkiConnectionStatus.ApiDisabledOrUnavailable -> {
                                this[WidgetPrefsKeys.STATUS] = WidgetStatus.ERROR_API.key
                                this[WidgetPrefsKeys.ERROR_MESSAGE] = status.message
                            }
                            AnkiConnectionStatus.Ready -> Unit
                        }
                    }
                }
            }
        }

        AnkiReviewWidget().update(context, glanceId)
    }

    private fun MutablePreferences.setOrRemove(
        key: Preferences.Key<String>,
        value: String?
    ) {
        if (!value.isNullOrBlank()) {
            this[key] = value
        } else {
            remove(key)
        }
    }
}
