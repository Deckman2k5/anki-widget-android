package com.deckman2k.ankiwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.deckman2k.ankiwidget.data.model.DueCard
import com.deckman2k.ankiwidget.data.model.GradingMode
import com.deckman2k.ankiwidget.data.model.ReviewEase
import com.deckman2k.ankiwidget.ui.config.WidgetConfigActivity

class AnkiReviewWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(id)
        }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

        provideContent {
            val prefs = currentState<Preferences>()
            val snapshot = prefs.toWidgetSnapshot()

            GlanceTheme {
                WidgetRoot(
                    context = context,
                    appWidgetId = appWidgetId,
                    snapshot = snapshot
                )
            }
        }
    }
}

@Composable
private fun WidgetRoot(
    context: Context,
    appWidgetId: Int,
    snapshot: WidgetStateSnapshot
) {
    val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

    val palette = if (isDark) {
        WidgetPalette(
            surface = Color(0xFF0F172A),
            cardSurface = Color(0xFF1E293B),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFF94A3B8),
            divider = Color(0xFF334155),
            accent = Color(0xFF38BDF8),
            accentText = Color(0xFF082F49),
            failBg = Color(0xFF7F1D1D),
            failText = Color(0xFFFECACA),
            hardBg = Color(0xFF78350F),
            hardText = Color(0xFFFDE68A),
            passBg = Color(0xFF14532D),
            passText = Color(0xFFBBF7D0),
            easyBg = Color(0xFF1E3A8A),
            easyText = Color(0xFFBFDBFE),
            clozeColorInt = AndroidColor.parseColor("#38BDF8"),
            textPrimaryInt = AndroidColor.parseColor("#F8FAFC"),
            furiganaInt = AndroidColor.parseColor("#CBD5E1")
        )
    } else {
        WidgetPalette(
            surface = Color(0xFFF8FAFC),
            cardSurface = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF475569),
            divider = Color(0xFFE2E8F0),
            accent = Color(0xFF0284C7),
            accentText = Color(0xFFFFFFFF),
            failBg = Color(0xFFFEE2E2),
            failText = Color(0xFF991B1B),
            hardBg = Color(0xFFFEF3C7),
            hardText = Color(0xFF92400E),
            passBg = Color(0xFFDCFCE7),
            passText = Color(0xFF166534),
            easyBg = Color(0xFFDBEAFE),
            easyText = Color(0xFF1E40AF),
            clozeColorInt = AndroidColor.parseColor("#0284C7"),
            textPrimaryInt = AndroidColor.parseColor("#0F172A"),
            furiganaInt = AndroidColor.parseColor("#475569")
        )
    }

    val configIntent = Intent(context, WidgetConfigActivity::class.java).apply {
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.surface)
            .cornerRadius(20.dp)
            .padding(12.dp)
    ) {
        WidgetHeader(
            snapshot = snapshot,
            palette = palette,
            openConfigAction = actionStartActivity(configIntent)
        )

        if (!snapshot.noticeMessage.isNullOrBlank()) {
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = snapshot.noticeMessage,
                style = TextStyle(
                    color = ColorProvider(palette.textSecondary),
                    fontSize = 11.sp
                ),
                maxLines = 1
            )
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        when (snapshot.status) {
            WidgetStatus.CARD -> {
                CardReviewBody(
                    snapshot = snapshot,
                    palette = palette
                )
            }
            WidgetStatus.ALL_DONE -> {
                EmptyOrErrorBody(
                    title = "All caught up",
                    subtitle = "No due reviews right now in ${snapshot.deckName}.",
                    primaryLabel = "Refresh",
                    primaryAction = actionRunCallback<RefreshWidgetAction>(),
                    secondaryLabel = "Settings",
                    secondaryAction = actionStartActivity(configIntent),
                    palette = palette
                )
            }
            WidgetStatus.IDLE -> {
                EmptyOrErrorBody(
                    title = "Ready to sync",
                    subtitle = "Tap Refresh to pull due cards from AnkiDroid.",
                    primaryLabel = "Refresh",
                    primaryAction = actionRunCallback<RefreshWidgetAction>(),
                    secondaryLabel = "Setup",
                    secondaryAction = actionStartActivity(configIntent),
                    palette = palette
                )
            }
            WidgetStatus.ERROR_NOT_INSTALLED,
            WidgetStatus.ERROR_PERMISSION,
            WidgetStatus.ERROR_API -> {
                EmptyOrErrorBody(
                    title = when (snapshot.status) {
                        WidgetStatus.ERROR_NOT_INSTALLED -> "AnkiDroid missing"
                        WidgetStatus.ERROR_PERMISSION -> "Permission needed"
                        else -> "AnkiDroid API unavailable"
                    },
                    subtitle = snapshot.errorMessage
                        ?: "Open setup to grant permission and verify AnkiDroid API.",
                    primaryLabel = "Open Setup",
                    primaryAction = actionStartActivity(configIntent),
                    secondaryLabel = "Retry",
                    secondaryAction = actionRunCallback<RefreshWidgetAction>(),
                    palette = palette
                )
            }
        }
    }
}

@Composable
private fun WidgetHeader(
    snapshot: WidgetStateSnapshot,
    palette: WidgetPalette,
    openConfigAction: Action
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val headerLabel = when {
            snapshot.status == WidgetStatus.CARD && snapshot.deckIds.size > 1 -> {
                val activeDeck = snapshot.cardDeckName
                if (!activeDeck.isNullOrBlank()) {
                    "$activeDeck (+${snapshot.deckIds.size - 1})"
                } else {
                    snapshot.deckName
                }
            }
            snapshot.status == WidgetStatus.CARD && snapshot.deckIds.size == 1 -> {
                snapshot.cardDeckName?.takeIf { it.isNotBlank() } ?: snapshot.deckName
            }
            snapshot.status == WidgetStatus.CARD && !snapshot.cardDeckName.isNullOrBlank() -> {
                snapshot.cardDeckName
            }
            else -> snapshot.deckName
        }
        Text(
            text = headerLabel,
            style = TextStyle(
                color = ColorProvider(palette.textSecondary),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight()
        )

        if (snapshot.status == WidgetStatus.CARD && snapshot.dueCount != null) {
            HeaderChip(
                label = "${snapshot.dueCount} due",
                palette = palette,
                onClick = null
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
        }

        if (snapshot.status == WidgetStatus.CARD) {
            HeaderChip(
                label = "Bury",
                palette = palette,
                onClick = actionRunCallback<BuryCardAction>()
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
        }

        HeaderChip(
            label = "↻",
            palette = palette,
            onClick = actionRunCallback<RefreshWidgetAction>()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        HeaderChip(
            label = "⚙",
            palette = palette,
            onClick = openConfigAction
        )
    }
}

@Composable
private fun HeaderChip(
    label: String,
    palette: WidgetPalette,
    onClick: Action?
) {
    val baseModifier = GlanceModifier
        .background(palette.cardSurface)
        .cornerRadius(10.dp)
        .padding(horizontal = 8.dp, vertical = 4.dp)
    val modifier = if (onClick != null) baseModifier.clickable(onClick) else baseModifier

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(palette.textSecondary),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun CardReviewBody(
    snapshot: WidgetStateSnapshot,
    palette: WidgetPalette
) {
    val context = LocalContext.current
    val widgetWidthDp = LocalSize.current.width.value.coerceAtLeast(220f) - 28f
    val hasStructuredFields = !snapshot.frontWordHtml.isNullOrBlank() ||
        !snapshot.backDefinitionHtml.isNullOrBlank()

    Column(
        modifier = GlanceModifier.fillMaxSize()
    ) {
        // Card surface
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .background(palette.cardSurface)
                .cornerRadius(14.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (!snapshot.showingAnswer) {
                if (hasStructuredFields) {
                    val wordParsed = HtmlCardFormatter.parse(
                        snapshot.frontWordHtml.orEmpty(),
                        stripFurigana = true
                    )
                    val sentenceParsed = HtmlCardFormatter.parse(
                        snapshot.frontSentenceHtml.orEmpty(),
                        stripFurigana = true
                    )
                    Column(
                        modifier = GlanceModifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (wordParsed.plainText.isNotBlank()) {
                            CardSideContent(
                                context = context,
                                parsed = wordParsed,
                                allowFurigana = false,
                                targetWidthDp = widgetWidthDp,
                                baseSizeSp = 24f,
                                furiganaSizeSp = 10f,
                                maxLines = 2,
                                bold = true,
                                palette = palette
                            )
                        }
                        if (sentenceParsed.plainText.isNotBlank()) {
                            Spacer(modifier = GlanceModifier.height(8.dp))
                            CardSideContent(
                                context = context,
                                parsed = sentenceParsed,
                                allowFurigana = false,
                                targetWidthDp = widgetWidthDp,
                                baseSizeSp = 14.5f,
                                furiganaSizeSp = 8.5f,
                                maxLines = 5,
                                palette = palette,
                                muted = true
                            )
                        }
                    }
                } else {
                    val parsedQuestion = HtmlCardFormatter.parse(
                        snapshot.questionHtml,
                        stripFurigana = true
                    )
                    CardSideContent(
                        context = context,
                        parsed = parsedQuestion,
                        allowFurigana = false,
                        targetWidthDp = widgetWidthDp,
                        baseSizeSp = 18f,
                        furiganaSizeSp = 10f,
                        maxLines = 5,
                        palette = palette
                    )
                }
            } else if (hasStructuredFields) {
                val backWordRaw = snapshot.backWordHtml ?: snapshot.frontWordHtml.orEmpty()
                val backWordParsed = HtmlCardFormatter.parse(backWordRaw, stripFurigana = false)
                val backSentenceParsed = HtmlCardFormatter.parse(
                    snapshot.backSentenceHtml ?: snapshot.frontSentenceHtml.orEmpty(),
                    stripFurigana = false
                )
                val definitionRaw = snapshot.backDefinitionHtml?.takeIf { it.isNotBlank() }
                    ?: snapshot.answerHtml
                val definitionParsed = HtmlCardFormatter.parse(
                    definitionRaw,
                    stripBeforeAnswerHr = snapshot.backDefinitionHtml.isNullOrBlank(),
                    stripFurigana = false
                )

                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (backWordParsed.plainText.isNotBlank()) {
                        CardSideContent(
                            context = context,
                            parsed = backWordParsed,
                            allowFurigana = snapshot.furiganaEnabled,
                            targetWidthDp = widgetWidthDp,
                            baseSizeSp = 21f,
                            furiganaSizeSp = 10f,
                            maxLines = 2,
                            bold = true,
                            palette = palette
                        )
                    }
                    if (backSentenceParsed.plainText.isNotBlank()) {
                        Spacer(modifier = GlanceModifier.height(3.dp))
                        CardSideContent(
                            context = context,
                            parsed = backSentenceParsed,
                            allowFurigana = snapshot.furiganaEnabled,
                            targetWidthDp = widgetWidthDp,
                            baseSizeSp = 13f,
                            furiganaSizeSp = 7.5f,
                            maxLines = 3,
                            palette = palette,
                            muted = true
                        )
                    }
                    if (definitionParsed.plainText.isNotBlank()) {
                        Spacer(modifier = GlanceModifier.height(5.dp))
                        Box(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(palette.divider)
                        ) {}
                        Spacer(modifier = GlanceModifier.height(5.dp))

                        val defLines = definitionParsed.plainText
                            .split('\n')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                        val alignStart = defLines.size > 1 || definitionParsed.plainText.length > 42

                        LazyColumn(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .defaultWeight(),
                            horizontalAlignment = if (alignStart) {
                                Alignment.Start
                            } else {
                                Alignment.CenterHorizontally
                            }
                        ) {
                            items(defLines) { line ->
                                Text(
                                    text = line,
                                    style = TextStyle(
                                        color = ColorProvider(palette.textPrimary),
                                        fontSize = 13.sp,
                                        textAlign = if (alignStart) TextAlign.Start else TextAlign.Center
                                    ),
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .padding(vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                val parsedQuestion = HtmlCardFormatter.parse(snapshot.questionHtml, stripFurigana = true)
                val parsedAnswer = HtmlCardFormatter.parse(snapshot.answerHtml, stripBeforeAnswerHr = true)
                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (parsedQuestion.plainText.isNotBlank()) {
                        CardSideContent(
                            context = context,
                            parsed = parsedQuestion,
                            allowFurigana = false,
                            targetWidthDp = widgetWidthDp,
                            baseSizeSp = 13.5f,
                            furiganaSizeSp = 8f,
                            maxLines = 2,
                            palette = palette,
                            muted = true
                        )
                        Spacer(modifier = GlanceModifier.height(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(palette.divider)
                        ) {}
                        Spacer(modifier = GlanceModifier.height(6.dp))
                    }

                    val answerLines = parsedAnswer.plainText
                        .split('\n')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }

                    if (snapshot.furiganaEnabled && parsedAnswer.hasFurigana) {
                        CardSideContent(
                            context = context,
                            parsed = parsedAnswer,
                            allowFurigana = true,
                            targetWidthDp = widgetWidthDp,
                            baseSizeSp = 16f,
                            furiganaSizeSp = 9f,
                            maxLines = 5,
                            palette = palette
                        )
                    } else {
                        LazyColumn(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .defaultWeight(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            items(answerLines) { line ->
                                Text(
                                    text = line,
                                    style = TextStyle(
                                        color = ColorProvider(palette.textPrimary),
                                        fontSize = 15.sp,
                                        textAlign = TextAlign.Center
                                    ),
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .padding(vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        if (!snapshot.showingAnswer) {
            ActionButton(
                label = "Show Answer",
                subLabel = null,
                bgColor = palette.accent,
                textColor = palette.accentText,
                onClick = actionRunCallback<ShowAnswerAction>(),
                modifier = GlanceModifier.fillMaxWidth()
            )
        } else {
            GradingButtonBar(snapshot = snapshot, palette = palette)
        }
    }
}

@Composable
private fun CardSideContent(
    context: Context,
    parsed: ParsedCardContent,
    allowFurigana: Boolean,
    targetWidthDp: Float,
    baseSizeSp: Float,
    furiganaSizeSp: Float,
    maxLines: Int,
    palette: WidgetPalette,
    muted: Boolean = false,
    bold: Boolean = false,
    textAlign: TextAlign = TextAlign.Center
) {
    val textColorInt = if (muted) palette.furiganaInt else palette.textPrimaryInt
    val bitmap = if (allowFurigana && parsed.hasFurigana) {
        FuriganaBitmapRenderer.render(
            context = context,
            content = parsed,
            style = FuriganaBitmapRenderer.RenderStyle(
                textColor = textColorInt,
                furiganaColor = palette.furiganaInt,
                clozeColor = palette.clozeColorInt,
                baseTextSizeSp = baseSizeSp,
                furiganaTextSizeSp = furiganaSizeSp,
                maxLines = maxLines,
                boldByDefault = bold
            ),
            targetWidthDp = targetWidthDp
        )
    } else {
        null
    }

    if (bitmap != null) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = parsed.plainText
        )
    } else {
        Text(
            text = parsed.plainText.ifBlank { "(Empty card)" },
            style = TextStyle(
                color = ColorProvider(if (muted) palette.textSecondary else palette.textPrimary),
                fontSize = baseSizeSp.sp,
                fontWeight = when {
                    bold -> FontWeight.Bold
                    muted -> FontWeight.Normal
                    else -> FontWeight.Medium
                },
                textAlign = textAlign
            ),
            maxLines = maxLines,
            modifier = if (textAlign == TextAlign.Start) GlanceModifier.fillMaxWidth() else GlanceModifier
        )
    }
}

@Composable
private fun GradingButtonBar(
    snapshot: WidgetStateSnapshot,
    palette: WidgetPalette
) {
    val cardMeta = DueCard(
        noteId = snapshot.noteId,
        cardOrd = snapshot.cardOrd,
        deckId = snapshot.lastServedDeckId ?: snapshot.deckIds.firstOrNull(),
        deckName = snapshot.cardDeckName,
        questionHtml = snapshot.questionHtml,
        answerHtml = snapshot.answerHtml,
        buttonCount = snapshot.buttonCount,
        nextReviewTimes = snapshot.nextReviewTimes
    )

    if (snapshot.gradingMode == GradingMode.PASS_FAIL) {
        // AnkiDroid muscle-memory alignment: Fail on the LEFT, Pass on the RIGHT.
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            ActionButton(
                label = "Fail",
                subLabel = cardMeta.intervalLabelForEase(ReviewEase.AGAIN),
                bgColor = palette.failBg,
                textColor = palette.failText,
                onClick = actionRunCallback<GradeCardAction>(
                    actionParametersOf(ActionParamKeys.EASE to ReviewEase.AGAIN.value)
                ),
                modifier = GlanceModifier.defaultWeight()
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            ActionButton(
                label = "Pass",
                subLabel = cardMeta.intervalLabelForEase(ReviewEase.GOOD),
                bgColor = palette.passBg,
                textColor = palette.passText,
                onClick = actionRunCallback<GradeCardAction>(
                    actionParametersOf(ActionParamKeys.EASE to ReviewEase.GOOD.value)
                ),
                modifier = GlanceModifier.defaultWeight()
            )
        }
    } else {
        // 4-button mode (or 2/3-button matching AnkiDroid's buttonCount): Again, Hard, Good, Easy.
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            ActionButton(
                label = "Again",
                subLabel = cardMeta.intervalLabelForEase(ReviewEase.AGAIN),
                bgColor = palette.failBg,
                textColor = palette.failText,
                onClick = actionRunCallback<GradeCardAction>(
                    actionParametersOf(ActionParamKeys.EASE to ReviewEase.AGAIN.value)
                ),
                modifier = GlanceModifier.defaultWeight()
            )

            if (snapshot.buttonCount >= 4) {
                Spacer(modifier = GlanceModifier.width(6.dp))
                ActionButton(
                    label = "Hard",
                    subLabel = cardMeta.intervalLabelForEase(ReviewEase.HARD),
                    bgColor = palette.hardBg,
                    textColor = palette.hardText,
                    onClick = actionRunCallback<GradeCardAction>(
                        actionParametersOf(ActionParamKeys.EASE to ReviewEase.HARD.value)
                    ),
                    modifier = GlanceModifier.defaultWeight()
                )
            }

            Spacer(modifier = GlanceModifier.width(6.dp))
            ActionButton(
                label = "Good",
                subLabel = cardMeta.intervalLabelForEase(ReviewEase.GOOD),
                bgColor = palette.passBg,
                textColor = palette.passText,
                onClick = actionRunCallback<GradeCardAction>(
                    actionParametersOf(ActionParamKeys.EASE to ReviewEase.GOOD.value)
                ),
                modifier = GlanceModifier.defaultWeight()
            )

            if (snapshot.buttonCount >= 3) {
                Spacer(modifier = GlanceModifier.width(6.dp))
                ActionButton(
                    label = "Easy",
                    subLabel = cardMeta.intervalLabelForEase(ReviewEase.EASY),
                    bgColor = palette.easyBg,
                    textColor = palette.easyText,
                    onClick = actionRunCallback<GradeCardAction>(
                        actionParametersOf(ActionParamKeys.EASE to ReviewEase.EASY.value)
                    ),
                    modifier = GlanceModifier.defaultWeight()
                )
            }
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    subLabel: String?,
    bgColor: Color,
    textColor: Color,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier
) {
    Box(
        modifier = modifier
            .background(bgColor)
            .cornerRadius(12.dp)
            .clickable(onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                style = TextStyle(
                    color = ColorProvider(textColor),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            if (!subLabel.isNullOrBlank()) {
                Text(
                    text = subLabel,
                    style = TextStyle(
                        color = ColorProvider(textColor.copy(alpha = 0.85f)),
                        fontSize = 10.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun EmptyOrErrorBody(
    title: String,
    subtitle: String,
    primaryLabel: String,
    primaryAction: Action,
    secondaryLabel: String,
    secondaryAction: Action,
    palette: WidgetPalette
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.cardSurface)
            .cornerRadius(14.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = ColorProvider(palette.textPrimary),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        )
        Spacer(modifier = GlanceModifier.height(6.dp))
        Text(
            text = subtitle,
            style = TextStyle(
                color = ColorProvider(palette.textSecondary),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            ),
            maxLines = 3
        )
        Spacer(modifier = GlanceModifier.height(12.dp))
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            ActionButton(
                label = secondaryLabel,
                subLabel = null,
                bgColor = palette.divider,
                textColor = palette.textPrimary,
                onClick = secondaryAction,
                modifier = GlanceModifier.defaultWeight()
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            ActionButton(
                label = primaryLabel,
                subLabel = null,
                bgColor = palette.accent,
                textColor = palette.accentText,
                onClick = primaryAction,
                modifier = GlanceModifier.defaultWeight()
            )
        }
    }
}

private data class WidgetPalette(
    val surface: Color,
    val cardSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val accent: Color,
    val accentText: Color,
    val failBg: Color,
    val failText: Color,
    val hardBg: Color,
    val hardText: Color,
    val passBg: Color,
    val passText: Color,
    val easyBg: Color,
    val easyText: Color,
    val clozeColorInt: Int,
    val textPrimaryInt: Int,
    val furiganaInt: Int
)
