package com.deckman2k.ankiwidget.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.deckman2k.ankiwidget.data.model.AnkiConnectionStatus
import com.deckman2k.ankiwidget.data.model.DeckInfo
import com.deckman2k.ankiwidget.data.model.DueCard
import com.deckman2k.ankiwidget.data.model.ReviewEase
import com.deckman2k.ankiwidget.data.model.ReviewQueueResult
import com.deckman2k.ankiwidget.data.model.SubmitReviewResult
import com.ichi2.anki.FlashCardsContract
import com.ichi2.anki.api.AddContentApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap

class AnkiDroidRepository(
    private val context: Context,
    private val contentResolver: ContentResolver = context.contentResolver
) : ReviewRepository {

    companion object {
        const val ANKIDROID_PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
        private const val MIN_TIME_TAKEN_MS = 500L
        private const val MAX_TIME_TAKEN_MS = 60_000L
        private const val COLD_START_RETRY_DELAY_MS = 200L
        private const val FIELD_SEPARATOR = "\u001f"
        private const val DECK_CACHE_TTL_MS = 60_000L
        private const val NOTE_CACHE_TTL_MS = 120_000L

        private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // Process-wide caches so rapid Glance ActionCallbacks reuse model schemas, deck metadata,
        // and prefetched note payloads instead of repeating IPC queries on every tap.
        private val modelFieldNamesCache = ConcurrentHashMap<Long, List<String>>()

        @Volatile
        private var cachedDecks: List<DeckInfo> = emptyList()

        @Volatile
        private var decksCachedAtMs: Long = 0L

        private data class CachedNotePayload(
            val fields: Map<String, String>,
            val deckId: Long?,
            val questionHtml: String,
            val answerHtml: String,
            val cachedAtMs: Long
        )

        private val notePayloadCache = ConcurrentHashMap<String, CachedNotePayload>()

        internal fun clearCachesForTest() {
            modelFieldNamesCache.clear()
            cachedDecks = emptyList()
            decksCachedAtMs = 0L
            notePayloadCache.clear()
        }

        private val FRONT_WORD_FIELDS = listOf(
            "Expression", "Word", "Target", "Vocab", "Vocabulary", "Kanji"
        )
        private val BACK_WORD_FURIGANA_FIELDS = listOf(
            "ExpressionFurigana", "WordFurigana", "TargetFurigana", "VocabFurigana"
        )
        private val FRONT_SENTENCE_FIELDS = listOf(
            "Sentence", "ExampleSentence", "Example", "Context"
        )
        private val BACK_SENTENCE_FURIGANA_FIELDS = listOf(
            "SentenceFurigana", "ExampleSentenceFurigana", "ExampleFurigana"
        )
        private val DEFINITION_FIELDS = listOf(
            "MainDefinition", "Glossary", "Definition", "Meaning", "Translation"
        )
    }

    fun getInstalledAnkiPackageName(): String? {
        return runCatching { AddContentApi.getAnkiDroidPackageName(context) }.getOrNull()
            ?: listOf("com.ichi2.anki", "com.ichi2.anki.A", "com.ichi2.anki.debug").firstOrNull { pkg ->
                runCatching {
                    context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                    true
                }.getOrDefault(false)
            }
    }

    override suspend fun checkStatus(): AnkiConnectionStatus = withContext(Dispatchers.IO) {
        val quickStatus = quickPermissionCheck()
        if (quickStatus != null) return@withContext quickStatus

        return@withContext try {
            val cursor = contentResolver.query(
                FlashCardsContract.Deck.CONTENT_ALL_URI,
                arrayOf(FlashCardsContract.Deck.DECK_ID),
                null,
                null,
                null
            )
            if (cursor == null) {
                AnkiConnectionStatus.ApiDisabledOrUnavailable(
                    "Enable \"AnkiDroid API\" in AnkiDroid → Settings → Advanced."
                )
            } else {
                cursor.close()
                AnkiConnectionStatus.Ready
            }
        } catch (se: SecurityException) {
            AnkiConnectionStatus.PermissionDenied
        } catch (e: Exception) {
            AnkiConnectionStatus.ApiDisabledOrUnavailable(
                e.localizedMessage ?: "Unable to reach AnkiDroid ContentProvider."
            )
        }
    }

    private fun quickPermissionCheck(): AnkiConnectionStatus? {
        if (getInstalledAnkiPackageName() == null) {
            return AnkiConnectionStatus.AnkiDroidNotInstalled
        }
        val granted = ContextCompat.checkSelfPermission(context, ANKIDROID_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            return AnkiConnectionStatus.PermissionDenied
        }
        return null
    }

    override suspend fun getDecks(): List<DeckInfo> = withContext(Dispatchers.IO) {
        getDecksCached(forceRefresh = true)
    }

    private fun getDecksCached(forceRefresh: Boolean): List<DeckInfo> {
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh && cachedDecks.isNotEmpty() && (now - decksCachedAtMs) < DECK_CACHE_TTL_MS) {
            return cachedDecks
        }
        val loaded = try {
            contentResolver.query(
                FlashCardsContract.Deck.CONTENT_ALL_URI,
                null,
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(FlashCardsContract.Deck.DECK_ID)
                val nameIdx = cursor.getColumnIndex(FlashCardsContract.Deck.DECK_NAME)
                val countsIdx = cursor.getColumnIndex(FlashCardsContract.Deck.DECK_COUNTS)
                if (idIdx == -1 || nameIdx == -1) return@use emptyList()

                val decks = mutableListOf<DeckInfo>()
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val name = cursor.getString(nameIdx) ?: continue
                    val counts = if (countsIdx != -1) {
                        parseDeckCounts(cursor.getString(countsIdx))
                    } else {
                        Triple(0, 0, 0)
                    }
                    decks += DeckInfo(
                        id = id,
                        name = name,
                        newCount = counts.first,
                        learnCount = counts.second,
                        reviewCount = counts.third
                    )
                }
                decks.sortedBy { it.name.lowercase() }
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        if (loaded.isNotEmpty()) {
            cachedDecks = loaded
            decksCachedAtMs = now
        }
        return loaded.ifEmpty { cachedDecks }
    }

    override suspend fun getNextDueCard(
        deckIds: List<Long>,
        lastServedDeckId: Long?
    ): ReviewQueueResult = withContext(Dispatchers.IO) {
        quickPermissionCheck()?.let { return@withContext ReviewQueueResult.Unavailable(it) }

        val normalizedIds = deckIds.filter { it > 0L }.distinct()
        if (normalizedIds.isEmpty()) {
            return@withContext queryQueueForSingleScope(targetDeckId = null, totalDueOverride = null)
        }

        val orderedIds = rotateDeckIdsAfter(normalizedIds, lastServedDeckId)
        val decks = getDecksCached(forceRefresh = false)
        val totalDueSum = if (decks.isNotEmpty()) {
            normalizedIds.sumOf { id -> decks.firstOrNull { it.id == id }?.totalDue ?: 0 }
        } else {
            null
        }

        var lastUnavailable: ReviewQueueResult.Unavailable? = null
        for (targetDeckId in orderedIds) {
            when (val result = queryQueueForSingleScope(targetDeckId, totalDueSum)) {
                is ReviewQueueResult.CardAvailable -> return@withContext result
                is ReviewQueueResult.Unavailable -> lastUnavailable = result
                ReviewQueueResult.AllDone -> continue
            }
        }

        return@withContext lastUnavailable ?: ReviewQueueResult.AllDone
    }

    private fun rotateDeckIdsAfter(ids: List<Long>, lastServedDeckId: Long?): List<Long> {
        if (ids.size <= 1 || lastServedDeckId == null) return ids
        val idx = ids.indexOf(lastServedDeckId)
        if (idx == -1 || idx == ids.lastIndex) return ids
        return ids.subList(idx + 1, ids.size) + ids.subList(0, idx + 1)
    }

    private suspend fun queryQueueForSingleScope(
        targetDeckId: Long?,
        totalDueOverride: Int?
    ): ReviewQueueResult {
        val selection: String
        val selectionArgs: Array<String>
        if (targetDeckId != null && targetDeckId > 0L) {
            selection = "limit=?, deckID=?"
            selectionArgs = arrayOf("2", targetDeckId.toString())
        } else {
            selection = "limit=?"
            selectionArgs = arrayOf("2")
        }

        val cursor = queryWithColdStartRetry(
            uri = FlashCardsContract.ReviewInfo.CONTENT_URI,
            projection = null,
            selection = selection,
            selectionArgs = selectionArgs
        ) ?: return ReviewQueueResult.Unavailable(checkStatus())

        return cursor.use { c ->
            if (!c.moveToFirst()) {
                return@use ReviewQueueResult.AllDone
            }

            val noteIdIdx = c.getColumnIndex(FlashCardsContract.ReviewInfo.NOTE_ID)
            val cardOrdIdx = c.getColumnIndex(FlashCardsContract.ReviewInfo.CARD_ORD)
            val btnCountIdx = c.getColumnIndex(FlashCardsContract.ReviewInfo.BUTTON_COUNT)
            val nextTimesIdx = c.getColumnIndex(FlashCardsContract.ReviewInfo.NEXT_REVIEW_TIMES)

            if (noteIdIdx == -1 || cardOrdIdx == -1) {
                return@use ReviewQueueResult.Unavailable(
                    AnkiConnectionStatus.ApiDisabledOrUnavailable(
                        "Unexpected ReviewInfo schema from AnkiDroid."
                    )
                )
            }

            val noteId = c.getLong(noteIdIdx)
            val cardOrd = c.getInt(cardOrdIdx)
            val buttonCount = if (btnCountIdx != -1) c.getInt(btnCountIdx).coerceIn(2, 4) else 4
            val nextReviewTimes = if (nextTimesIdx != -1) {
                parseNextReviewTimes(c.getString(nextTimesIdx))
            } else {
                emptyList()
            }

            // Capture the 2nd card in queue (if any) so we can prefetch it asynchronously.
            val nextPair = if (c.moveToNext()) {
                c.getLong(noteIdIdx) to c.getInt(cardOrdIdx)
            } else {
                null
            }

            val payload = loadOrFetchCardPayload(noteId, cardOrd)
                ?: return@use ReviewQueueResult.Unavailable(
                    AnkiConnectionStatus.ApiDisabledOrUnavailable(
                        "Failed to load card content for note $noteId."
                    )
                )

            if (nextPair != null) {
                prefetchScope.launch {
                    loadOrFetchCardPayload(nextPair.first, nextPair.second)
                }
            }

            val decks = getDecksCached(forceRefresh = false)
            val resolvedDeckId = payload.deckId ?: targetDeckId
            val deckName = resolvedDeckId?.let { id ->
                decks.firstOrNull { it.id == id }?.name
            }
            val dueCount = totalDueOverride ?: if (targetDeckId != null && targetDeckId > 0L) {
                decks.firstOrNull { it.id == targetDeckId }?.totalDue
            } else {
                null
            }

            val noteFields = payload.fields
            val frontWord = noteFields.firstNonBlank(FRONT_WORD_FIELDS)
            val backWord = noteFields.firstNonBlank(BACK_WORD_FURIGANA_FIELDS) ?: frontWord
            val rawFrontSentence = noteFields.firstNonBlank(FRONT_SENTENCE_FIELDS)
            val rawBackSentence = noteFields.firstNonBlank(BACK_SENTENCE_FURIGANA_FIELDS)
            val backSentence = rawBackSentence ?: rawFrontSentence
            // Fallback to SentenceFurigana on front when Sentence is empty (widget strips furigana on front).
            val frontSentence = rawFrontSentence ?: rawBackSentence
            val definition = noteFields.firstNonBlank(DEFINITION_FIELDS)

            ReviewQueueResult.CardAvailable(
                card = DueCard(
                    noteId = noteId,
                    cardOrd = cardOrd,
                    deckId = resolvedDeckId,
                    deckName = deckName,
                    questionHtml = payload.questionHtml,
                    answerHtml = payload.answerHtml,
                    buttonCount = buttonCount,
                    nextReviewTimes = nextReviewTimes,
                    frontWordHtml = frontWord,
                    frontSentenceHtml = frontSentence,
                    backWordHtml = backWord,
                    backSentenceHtml = backSentence,
                    backDefinitionHtml = definition
                ),
                dueCount = dueCount
            )
        }
    }

    override suspend fun submitReview(
        noteId: Long,
        cardOrd: Int,
        ease: ReviewEase,
        timeTakenMs: Long
    ): SubmitReviewResult = withContext(Dispatchers.IO) {
        val clampedTime = timeTakenMs.coerceIn(MIN_TIME_TAKEN_MS, MAX_TIME_TAKEN_MS)
        val values = ContentValues().apply {
            put(FlashCardsContract.ReviewInfo.NOTE_ID, noteId)
            put(FlashCardsContract.ReviewInfo.CARD_ORD, cardOrd)
            put(FlashCardsContract.ReviewInfo.EASE, ease.value)
            put(FlashCardsContract.ReviewInfo.TIME_TAKEN, clampedTime)
        }
        // Invalidate deck cache so due count reflects the graded card on next fetch.
        decksCachedAtMs = 0L
        updateReviewInfo(values)
    }

    override suspend fun buryCard(noteId: Long, cardOrd: Int): SubmitReviewResult = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(FlashCardsContract.ReviewInfo.NOTE_ID, noteId)
            put(FlashCardsContract.ReviewInfo.CARD_ORD, cardOrd)
            put(FlashCardsContract.ReviewInfo.BURY, 1)
        }
        decksCachedAtMs = 0L
        updateReviewInfo(values)
    }

    private fun updateReviewInfo(values: ContentValues): SubmitReviewResult {
        return try {
            val rows = contentResolver.update(
                FlashCardsContract.ReviewInfo.CONTENT_URI,
                values,
                null,
                null
            )
            if (rows > 0) SubmitReviewResult.Success else SubmitReviewResult.StaleCard
        } catch (se: SecurityException) {
            SubmitReviewResult.Error("AnkiDroid permission denied.")
        } catch (iae: IllegalArgumentException) {
            SubmitReviewResult.StaleCard
        } catch (ise: IllegalStateException) {
            SubmitReviewResult.StaleCard
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Failed to submit review to AnkiDroid."
            if (msg.contains("BackendInvalidInput", ignoreCase = true) ||
                msg.contains("not in queue", ignoreCase = true)
            ) {
                SubmitReviewResult.StaleCard
            } else {
                SubmitReviewResult.Error(msg)
            }
        }
    }

    private suspend fun queryWithColdStartRetry(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?
    ): Cursor? {
        repeat(2) { attempt ->
            val cursor = try {
                contentResolver.query(uri, projection, selection, selectionArgs, null)
            } catch (_: Exception) {
                null
            }
            if (cursor != null) return cursor
            if (attempt == 0) delay(COLD_START_RETRY_DELAY_MS)
        }
        return null
    }

    private fun loadOrFetchCardPayload(noteId: Long, cardOrd: Int): CachedNotePayload? {
        val cacheKey = "$noteId:$cardOrd"
        val now = SystemClock.elapsedRealtime()
        notePayloadCache[cacheKey]?.let { cached ->
            if ((now - cached.cachedAtMs) < NOTE_CACHE_TTL_MS) {
                return cached
            }
        }

        val fields = fetchNoteFields(noteId)
        val hasStructured = fields.firstNonBlank(FRONT_WORD_FIELDS) != null ||
            fields.firstNonBlank(DEFINITION_FIELDS) != null

        // Only query rendered Card HTML when structured note fields are absent (e.g. Basic/Cloze),
        // saving an IPC round-trip on Lapis/mining cards.
        val cardContent = if (hasStructured) {
            null
        } else {
            fetchCardContent(noteId, cardOrd) ?: return null
        }

        val payload = CachedNotePayload(
            fields = fields,
            deckId = cardContent?.deckId,
            questionHtml = cardContent?.questionHtml.orEmpty(),
            answerHtml = cardContent?.answerHtml.orEmpty(),
            cachedAtMs = now
        )
        if (notePayloadCache.size > 24) {
            notePayloadCache.clear()
        }
        notePayloadCache[cacheKey] = payload
        return payload
    }

    private data class CardContentPayload(
        val deckId: Long?,
        val questionHtml: String,
        val answerHtml: String
    )

    private fun fetchCardContent(noteId: Long, cardOrd: Int): CardContentPayload? {
        val cardUri = FlashCardsContract.Note.CONTENT_URI.buildUpon()
            .appendPath(noteId.toString())
            .appendPath("cards")
            .appendPath(cardOrd.toString())
            .build()

        val projection = arrayOf(
            FlashCardsContract.Card.DECK_ID,
            FlashCardsContract.Card.QUESTION,
            FlashCardsContract.Card.QUESTION_SIMPLE,
            FlashCardsContract.Card.ANSWER_PURE,
            FlashCardsContract.Card.ANSWER
        )

        val cursor = try {
            contentResolver.query(cardUri, projection, null, null, null)
        } catch (_: Exception) {
            runCatching { contentResolver.query(cardUri, null, null, null, null) }.getOrNull()
        } ?: return null

        return cursor.use { c ->
            if (!c.moveToFirst()) return@use null
            val deckIdIdx = c.getColumnIndex(FlashCardsContract.Card.DECK_ID)
            val qIdx = c.getColumnIndex(FlashCardsContract.Card.QUESTION)
            val qSimpleIdx = c.getColumnIndex(FlashCardsContract.Card.QUESTION_SIMPLE)
            val aPureIdx = c.getColumnIndex(FlashCardsContract.Card.ANSWER_PURE)
            val aIdx = c.getColumnIndex(FlashCardsContract.Card.ANSWER)

            val rawQuestion = when {
                qIdx != -1 -> c.getString(qIdx).orEmpty()
                qSimpleIdx != -1 -> c.getString(qSimpleIdx).orEmpty()
                else -> ""
            }
            val rawAnswer = when {
                aPureIdx != -1 && !c.getString(aPureIdx).isNullOrBlank() -> c.getString(aPureIdx).orEmpty()
                aIdx != -1 -> c.getString(aIdx).orEmpty()
                else -> ""
            }
            val deckId = if (deckIdIdx != -1) c.getLong(deckIdIdx) else null

            CardContentPayload(
                deckId = deckId,
                questionHtml = rawQuestion,
                answerHtml = rawAnswer
            )
        }
    }

    private fun fetchNoteFields(noteId: Long): Map<String, String> {
        val noteUri = FlashCardsContract.Note.CONTENT_URI.buildUpon()
            .appendPath(noteId.toString())
            .build()

        val cursor = runCatching {
            contentResolver.query(
                noteUri,
                arrayOf(FlashCardsContract.Note.MID, FlashCardsContract.Note.FLDS),
                null,
                null,
                null
            )
        }.getOrNull() ?: return emptyMap()

        var modelId = -1L
        var rawFields = ""
        cursor.use { c ->
            if (!c.moveToFirst()) return emptyMap()
            val midIdx = c.getColumnIndex(FlashCardsContract.Note.MID)
            val fldsIdx = c.getColumnIndex(FlashCardsContract.Note.FLDS)
            if (midIdx == -1 || fldsIdx == -1) return emptyMap()
            modelId = c.getLong(midIdx)
            rawFields = c.getString(fldsIdx).orEmpty()
        }

        if (modelId <= 0L || rawFields.isEmpty()) return emptyMap()
        val fieldNames = fetchModelFieldNames(modelId)
        if (fieldNames.isEmpty()) return emptyMap()

        val values = rawFields.split(FIELD_SEPARATOR)
        val result = LinkedHashMap<String, String>(fieldNames.size)
        fieldNames.forEachIndexed { index, name ->
            val cleanName = name.trim()
            if (cleanName.isNotEmpty() && index < values.size) {
                result[cleanName.lowercase()] = values[index]
            }
        }
        return result
    }

    private fun fetchModelFieldNames(modelId: Long): List<String> {
        modelFieldNamesCache[modelId]?.let { return it }

        val modelUri = FlashCardsContract.Model.CONTENT_URI.buildUpon()
            .appendPath(modelId.toString())
            .build()

        val cursor = runCatching {
            contentResolver.query(
                modelUri,
                arrayOf(FlashCardsContract.Model.FIELD_NAMES),
                null,
                null,
                null
            )
        }.getOrNull() ?: return emptyList()

        val names = cursor.use { c ->
            if (!c.moveToFirst()) return@use emptyList()
            val idx = c.getColumnIndex(FlashCardsContract.Model.FIELD_NAMES)
            if (idx == -1) return@use emptyList()
            c.getString(idx).orEmpty().split(FIELD_SEPARATOR)
        }

        if (names.isNotEmpty()) {
            modelFieldNamesCache[modelId] = names
        }
        return names
    }

    private fun Map<String, String>.firstNonBlank(candidates: List<String>): String? {
        for (name in candidates) {
            val value = this[name.lowercase()]
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    internal fun parseDeckCounts(raw: String?): Triple<Int, Int, Int> {
        if (raw.isNullOrBlank()) return Triple(0, 0, 0)
        return runCatching {
            val arr = JSONArray(raw)
            Triple(
                arr.optInt(0, 0),
                arr.optInt(1, 0),
                arr.optInt(2, 0)
            )
        }.getOrDefault(Triple(0, 0, 0))
    }

    internal fun parseNextReviewTimes(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { index -> arr.optString(index, "") }
        }.getOrDefault(emptyList())
    }
}
