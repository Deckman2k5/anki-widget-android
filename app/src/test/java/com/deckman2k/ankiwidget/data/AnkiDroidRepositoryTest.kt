package com.deckman2k.ankiwidget.data

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.deckman2k.ankiwidget.data.model.AnkiConnectionStatus
import com.deckman2k.ankiwidget.data.model.ReviewEase
import com.deckman2k.ankiwidget.data.model.ReviewQueueResult
import com.deckman2k.ankiwidget.data.model.SubmitReviewResult
import com.ichi2.anki.FlashCardsContract
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class AnkiDroidRepositoryTest {

    private lateinit var app: Application
    private lateinit var fakeProvider: FakeAnkiContentProvider

    @Before
    fun setUp() {
        AnkiDroidRepository.clearCachesForTest()
        app = ApplicationProvider.getApplicationContext()
        val shadowPm = Shadows.shadowOf(app.packageManager)
        val pkgInfo = PackageInfo().apply { packageName = "com.ichi2.anki" }
        shadowPm.installPackage(pkgInfo)
        Shadows.shadowOf(app).grantPermissions(AnkiDroidRepository.ANKIDROID_PERMISSION)

        fakeProvider = Robolectric.setupContentProvider(
            FakeAnkiContentProvider::class.java,
            FlashCardsContract.AUTHORITY
        )
    }

    @Test
    fun fetchesDecksAndNextDueCardAndSubmitsFailOrPass() = runTest {
        val repo = AnkiDroidRepository(app)
        assertEquals(AnkiConnectionStatus.Ready, repo.checkStatus())

        val decks = repo.getDecks()
        assertEquals(2, decks.size)
        val core = decks.first { it.id == 42L }
        assertEquals("Japanese Core", core.name)
        assertEquals(6, core.totalDue)

        val queueResult = repo.getNextDueCard(deckIds = listOf(42L))
        assertTrue(queueResult is ReviewQueueResult.CardAvailable)
        val card = (queueResult as ReviewQueueResult.CardAvailable).card
        assertEquals(1001L, card.noteId)
        assertEquals(0, card.cardOrd)
        assertEquals("Japanese Core", card.deckName)
        assertEquals("猫", card.frontWordHtml)
        assertEquals("猫がいる", card.frontSentenceHtml)
        assertEquals("猫[ねこ]", card.backWordHtml)
        assertEquals("猫[ねこ]がいる", card.backSentenceHtml)
        assertEquals("<ul><li>cat</li></ul>", card.backDefinitionHtml)

        val submitResult = repo.submitReview(
            noteId = card.noteId,
            cardOrd = card.cardOrd,
            ease = ReviewEase.AGAIN,
            timeTakenMs = 250L // below min, should clamp to 500ms
        )
        assertEquals(SubmitReviewResult.Success, submitResult)
        assertEquals(1, fakeProvider.lastEase)
        assertEquals(500L, fakeProvider.lastTimeTaken)
    }

    @Test
    fun returnsAllDoneWhenQueueIsEmptyAndStaleOnZeroRows() = runTest {
        fakeProvider.returnEmptyQueue = true
        fakeProvider.rowsToUpdate = 0
        val repo = AnkiDroidRepository(app)

        assertEquals(ReviewQueueResult.AllDone, repo.getNextDueCard(emptyList()))
        assertEquals(
            SubmitReviewResult.StaleCard,
            repo.submitReview(999L, 0, ReviewEase.GOOD, 2000L)
        )
    }

    @Test
    fun fallsBackToSentenceFuriganaOnFrontWhenSentenceIsBlank() = runTest {
        fakeProvider.blankSentence = true
        val repo = AnkiDroidRepository(app)

        val result = repo.getNextDueCard(deckIds = listOf(42L))
        assertTrue(result is ReviewQueueResult.CardAvailable)
        val card = (result as ReviewQueueResult.CardAvailable).card
        assertEquals("猫[ねこ]がいる", card.frontSentenceHtml)
        assertEquals("猫[ねこ]がいる", card.backSentenceHtml)
    }

    @Test
    fun fallsBackToRenderedCardHtmlForGenericNoteTypes() = runTest {
        fakeProvider.useBasicModel = true
        val repo = AnkiDroidRepository(app)

        val result = repo.getNextDueCard(deckIds = listOf(42L))
        assertTrue(result is ReviewQueueResult.CardAvailable)
        val card = (result as ReviewQueueResult.CardAvailable).card
        assertEquals("<ruby>猫<rt>ねこ</rt></ruby>", card.questionHtml)
        assertEquals("cat", card.answerHtml)
    }

    @Test
    fun rotatesAcrossMultipleSelectedDecksAndSumsDueCounts() = runTest {
        val repo = AnkiDroidRepository(app)

        val result = repo.getNextDueCard(
            deckIds = listOf(42L, 43L),
            lastServedDeckId = 42L
        )
        assertTrue(result is ReviewQueueResult.CardAvailable)
        val available = result as ReviewQueueResult.CardAvailable
        assertEquals(43L, available.card.deckId)
        assertEquals("JLPT N2", available.card.deckName)
        assertEquals(10, available.dueCount) // 6 from 42L + 4 from 43L
    }

    class FakeAnkiContentProvider : ContentProvider() {
        var returnEmptyQueue = false
        var blankSentence = false
        var useBasicModel = false
        var rowsToUpdate = 1
        var lastEase: Int? = null
        var lastTimeTaken: Long? = null

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor? {
            val path = uri.path.orEmpty()
            return when {
                path.startsWith("/decks") -> {
                    MatrixCursor(
                        arrayOf(
                            FlashCardsContract.Deck.DECK_ID,
                            FlashCardsContract.Deck.DECK_NAME,
                            FlashCardsContract.Deck.DECK_COUNTS
                        )
                    ).apply {
                        addRow(arrayOf<Any>(42L, "Japanese Core", "[1,2,3]"))
                        addRow(arrayOf<Any>(43L, "JLPT N2", "[2,1,1]"))
                    }
                }
                path == "/schedule" -> {
                    val cursor = MatrixCursor(
                        arrayOf(
                            FlashCardsContract.ReviewInfo.NOTE_ID,
                            FlashCardsContract.ReviewInfo.CARD_ORD,
                            FlashCardsContract.ReviewInfo.BUTTON_COUNT,
                            FlashCardsContract.ReviewInfo.NEXT_REVIEW_TIMES
                        )
                    )
                    if (!returnEmptyQueue) {
                        cursor.addRow(arrayOf<Any>(1001L, 0, 4, """["1m","6m","10m","4d"]"""))
                    }
                    cursor
                }
                path.contains("/cards/") -> {
                    MatrixCursor(
                        arrayOf(
                            FlashCardsContract.Card.DECK_ID,
                            FlashCardsContract.Card.QUESTION,
                            FlashCardsContract.Card.QUESTION_SIMPLE,
                            FlashCardsContract.Card.ANSWER_PURE,
                            FlashCardsContract.Card.ANSWER
                        )
                    ).apply {
                        addRow(
                            arrayOf<Any>(
                                42L,
                                "<ruby>猫<rt>ねこ</rt></ruby>",
                                "猫",
                                "cat",
                                "<ruby>猫<rt>ねこ</rt></ruby><hr id=answer>cat"
                            )
                        )
                    }
                }
                path.startsWith("/notes/") -> {
                    MatrixCursor(
                        arrayOf(
                            FlashCardsContract.Note.MID,
                            FlashCardsContract.Note.FLDS
                        )
                    ).apply {
                        val flds = if (useBasicModel) {
                            listOf("<ruby>猫<rt>ねこ</rt></ruby>", "cat").joinToString("\u001f")
                        } else {
                            listOf(
                                "猫",
                                "猫[ねこ]",
                                if (blankSentence) "" else "猫がいる",
                                "猫[ねこ]がいる",
                                "<ul><li>cat</li></ul>"
                            ).joinToString("\u001f")
                        }
                        addRow(arrayOf<Any>(if (useBasicModel) 88L else 77L, flds))
                    }
                }
                path.startsWith("/models/") -> {
                    MatrixCursor(
                        arrayOf(FlashCardsContract.Model.FIELD_NAMES)
                    ).apply {
                        val names = if (useBasicModel) {
                            listOf("Front", "Back").joinToString("\u001f")
                        } else {
                            listOf(
                                "Expression",
                                "ExpressionFurigana",
                                "Sentence",
                                "SentenceFurigana",
                                "MainDefinition"
                            ).joinToString("\u001f")
                        }
                        addRow(arrayOf<Any>(names))
                    }
                }
                else -> null
            }
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ): Int {
            lastEase = values?.getAsInteger(FlashCardsContract.ReviewInfo.EASE)
            lastTimeTaken = values?.getAsLong(FlashCardsContract.ReviewInfo.TIME_TAKEN)
            return rowsToUpdate
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
