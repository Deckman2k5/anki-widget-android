package com.deckman2k.ankiwidget.widget

import android.content.Context
import android.os.SystemClock
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.deckman2k.ankiwidget.data.AnkiDroidRepository
import com.deckman2k.ankiwidget.data.model.ReviewEase
import com.deckman2k.ankiwidget.data.model.SubmitReviewResult

object ActionParamKeys {
    val EASE = ActionParameters.Key<Int>("ease")
}

class ShowAnswerAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[WidgetPrefsKeys.SHOWING_ANSWER] = true
                remove(WidgetPrefsKeys.NOTICE_MESSAGE)
                if ((this[WidgetPrefsKeys.SHOWN_AT_ELAPSED_MS] ?: 0L) <= 0L) {
                    this[WidgetPrefsKeys.SHOWN_AT_ELAPSED_MS] = SystemClock.elapsedRealtime()
                }
            }
        }
        AnkiReviewWidget().update(context, glanceId)
    }
}

class GradeCardAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val easeInt = parameters[ActionParamKeys.EASE] ?: return
        val ease = ReviewEase.fromInt(easeInt) ?: return

        val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        val snapshot = prefs.toWidgetSnapshot()
        if (snapshot.noteId <= 0L) {
            WidgetSyncManager.refreshWidget(context, glanceId)
            return
        }

        val elapsed = if (snapshot.shownAtElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - snapshot.shownAtElapsedMs).coerceAtLeast(500L)
        } else {
            3_000L
        }

        val repository = AnkiDroidRepository(context)
        val result = repository.submitReview(
            noteId = snapshot.noteId,
            cardOrd = snapshot.cardOrd,
            ease = ease,
            timeTakenMs = elapsed
        )

        val notice = when (result) {
            SubmitReviewResult.Success -> null
            SubmitReviewResult.StaleCard -> "Card already answered in AnkiDroid — synced next."
            is SubmitReviewResult.Error -> result.message
        }
        WidgetSyncManager.refreshWidget(context, glanceId, repository, noticeMessage = notice)
    }
}

class BuryCardAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        val snapshot = prefs.toWidgetSnapshot()
        if (snapshot.noteId <= 0L) {
            WidgetSyncManager.refreshWidget(context, glanceId)
            return
        }

        val repository = AnkiDroidRepository(context)
        val result = repository.buryCard(snapshot.noteId, snapshot.cardOrd)
        val notice = when (result) {
            SubmitReviewResult.Success -> "Card buried"
            SubmitReviewResult.StaleCard -> "Queue updated"
            is SubmitReviewResult.Error -> result.message
        }
        WidgetSyncManager.refreshWidget(context, glanceId, repository, noticeMessage = notice)
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        WidgetSyncManager.refreshWidget(context, glanceId)
    }
}
