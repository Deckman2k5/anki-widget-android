package com.deckman2k.ankiwidget.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import kotlin.math.ceil
import kotlin.math.max

/**
 * Renders [ParsedCardContent] onto a crisp, Binder-safe [Bitmap] with true above-kanji ruby
 * furigana positioning, word/character wrapping, and ellipsis truncation.
 */
object FuriganaBitmapRenderer {

    private const val MAX_BITMAP_WIDTH_PX = 680
    private const val MAX_BITMAP_HEIGHT_PX = 280

    data class RenderStyle(
        val textColor: Int,
        val furiganaColor: Int,
        val clozeColor: Int,
        val baseTextSizeSp: Float = 17f,
        val furiganaTextSizeSp: Float = 9.5f,
        val maxLines: Int = 5,
        val boldByDefault: Boolean = false
    )

    private sealed interface MeasuredUnit {
        val widthPx: Float
        val hasFurigana: Boolean

        data class PlainGlyph(
            val text: String,
            val isBold: Boolean,
            val isCloze: Boolean,
            override val widthPx: Float
        ) : MeasuredUnit {
            override val hasFurigana: Boolean = false
        }

        data class RubyCluster(
            val baseText: String,
            val furigana: String,
            val isBold: Boolean,
            val isCloze: Boolean,
            val baseWidthPx: Float,
            val furiganaWidthPx: Float,
            override val widthPx: Float
        ) : MeasuredUnit {
            override val hasFurigana: Boolean = furigana.isNotBlank()
        }
    }

    fun render(
        context: Context,
        content: ParsedCardContent,
        style: RenderStyle,
        targetWidthDp: Float = 260f
    ): Bitmap? {
        if (content.lines.isEmpty()) return null

        val metrics = context.resources.displayMetrics
        val baseSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, style.baseTextSizeSp, metrics)
        val rtSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, style.furiganaTextSizeSp, metrics)
        val maxWidthPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, targetWidthDp, metrics)
            .toInt()
            .coerceIn(320, MAX_BITMAP_WIDTH_PX)

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseSizePx
            color = style.textColor
            typeface = if (style.boldByDefault) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val boldPaint = Paint(basePaint).apply {
            typeface = Typeface.DEFAULT_BOLD
        }
        val rtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = rtSizePx
            color = style.furiganaColor
            typeface = Typeface.DEFAULT
        }

        val rtMetrics = rtPaint.fontMetrics
        val baseMetrics = basePaint.fontMetrics
        val rtHeight = rtMetrics.descent - rtMetrics.ascent
        val baseHeight = baseMetrics.descent - baseMetrics.ascent
        val rubyGapPx = rtSizePx * 0.08f
        val lineSpacingPx = baseSizePx * 0.16f

        val wrappedLines = mutableListOf<List<MeasuredUnit>>()
        for (logicalLine in content.lines) {
            val units = explodeIntoUnits(logicalLine, basePaint, boldPaint, rtPaint, rtSizePx * 0.14f)
            wrapUnits(units, maxWidthPx.toFloat(), wrappedLines)
        }

        if (wrappedLines.isEmpty()) return null

        val truncated = wrappedLines.size > style.maxLines
        val visibleLines = if (truncated) wrappedLines.take(style.maxLines).toMutableList() else wrappedLines
        if (truncated && visibleLines.isNotEmpty()) {
            val ellipsisWidth = basePaint.measureText("…")
            val lastLine = visibleLines.last().toMutableList()
            if (lastLine.isNotEmpty()) {
                lastLine.removeAt(lastLine.lastIndex)
            }
            lastLine += MeasuredUnit.PlainGlyph("…", isBold = false, isCloze = false, widthPx = ellipsisWidth)
            visibleLines[visibleLines.lastIndex] = lastLine
        }

        val lineHeights = visibleLines.map { line ->
            val hasRuby = line.any { it.hasFurigana }
            if (hasRuby) rtHeight + rubyGapPx + baseHeight else baseHeight
        }
        val contentHeightPx = (lineHeights.sum() + lineSpacingPx * max(0, visibleLines.size - 1))
            .let { ceil(it).toInt() }
            .coerceIn(1, MAX_BITMAP_HEIGHT_PX)

        val maxUsedWidthPx = visibleLines
            .maxOfOrNull { line -> line.sumOf { it.widthPx.toDouble() }.toFloat() }
            ?.let { ceil(it).toInt() }
            ?.coerceIn(1, maxWidthPx)
            ?: maxWidthPx

        val bitmap = Bitmap.createBitmap(maxUsedWidthPx, contentHeightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        var currentY = 0f
        visibleLines.forEachIndexed { lineIdx, line ->
            val hasRuby = line.any { it.hasFurigana }
            val lineTotalWidth = line.sumOf { it.widthPx.toDouble() }.toFloat()
            var cursorX = max(0f, (maxUsedWidthPx - lineTotalWidth) / 2f)

            val rtBaselineY = currentY - rtMetrics.ascent
            val baseTopY = if (hasRuby) currentY + rtHeight + rubyGapPx else currentY
            val baseBaselineY = baseTopY - baseMetrics.ascent

            for (unit in line) {
                when (unit) {
                    is MeasuredUnit.PlainGlyph -> {
                        val paint = if (unit.isBold) boldPaint else basePaint
                        paint.color = if (unit.isCloze) style.clozeColor else style.textColor
                        canvas.drawText(unit.text, cursorX, baseBaselineY, paint)
                        cursorX += unit.widthPx
                    }
                    is MeasuredUnit.RubyCluster -> {
                        val paint = if (unit.isBold) boldPaint else basePaint
                        paint.color = if (unit.isCloze) style.clozeColor else style.textColor
                        val baseX = cursorX + (unit.widthPx - unit.baseWidthPx) / 2f
                        canvas.drawText(unit.baseText, baseX, baseBaselineY, paint)

                        if (unit.furigana.isNotBlank()) {
                            rtPaint.color = if (unit.isCloze) style.clozeColor else style.furiganaColor
                            val rtX = cursorX + (unit.widthPx - unit.furiganaWidthPx) / 2f
                            canvas.drawText(unit.furigana, rtX, rtBaselineY, rtPaint)
                        }
                        cursorX += unit.widthPx
                    }
                }
            }
            currentY += lineHeights[lineIdx] + lineSpacingPx
        }

        return bitmap
    }

    private fun explodeIntoUnits(
        segments: List<CardSegment>,
        basePaint: Paint,
        boldPaint: Paint,
        rtPaint: Paint,
        rubyPaddingPx: Float
    ): List<MeasuredUnit> {
        val units = mutableListOf<MeasuredUnit>()
        for (segment in segments) {
            when (segment) {
                is CardSegment.Plain -> {
                    val paint = if (segment.isBold) boldPaint else basePaint
                    // Split Latin words so spaces wrap cleanly, while CJK wraps per character.
                    val tokens = tokenizeForWrapping(segment.text)
                    for (token in tokens) {
                        units += MeasuredUnit.PlainGlyph(
                            text = token,
                            isBold = segment.isBold,
                            isCloze = segment.isCloze,
                            widthPx = paint.measureText(token)
                        )
                    }
                }
                is CardSegment.Ruby -> {
                    val paint = if (segment.isBold) boldPaint else basePaint
                    val baseW = paint.measureText(segment.baseText)
                    val rtW = if (segment.furigana.isNotBlank()) rtPaint.measureText(segment.furigana) else 0f
                    val cellW = max(baseW, rtW + rubyPaddingPx)
                    units += MeasuredUnit.RubyCluster(
                        baseText = segment.baseText,
                        furigana = segment.furigana,
                        isBold = segment.isBold,
                        isCloze = segment.isCloze,
                        baseWidthPx = baseW,
                        furiganaWidthPx = rtW,
                        widthPx = cellW
                    )
                }
            }
        }
        return units
    }

    private val kinsokuEndChars = setOf(
        "。", "、", "，", "．", ".", ",", "！", "？", "!", "?", "」", "』", "）", ")", "】", "〕", "・"
    )

    private fun wrapUnits(
        units: List<MeasuredUnit>,
        maxWidthPx: Float,
        outLines: MutableList<List<MeasuredUnit>>
    ) {
        var currentLine = mutableListOf<MeasuredUnit>()
        var currentWidth = 0f

        for (unit in units) {
            val isClosingPunct = unit is MeasuredUnit.PlainGlyph && unit.text in kinsokuEndChars
            if (currentLine.isNotEmpty() && currentWidth + unit.widthPx > maxWidthPx) {
                if (isClosingPunct && currentWidth + unit.widthPx <= maxWidthPx + unit.widthPx * 0.65f) {
                    // Keep trailing Japanese punctuation attached rather than orphaning it on a new line.
                    currentLine += unit
                    currentWidth += unit.widthPx
                    continue
                }
                if (isClosingPunct && currentLine.size >= 2) {
                    val pulled = currentLine.removeAt(currentLine.lastIndex)
                    outLines += currentLine
                    currentLine = mutableListOf(pulled, unit)
                    currentWidth = pulled.widthPx + unit.widthPx
                    continue
                }
                outLines += currentLine
                currentLine = mutableListOf()
                currentWidth = 0f
                // Avoid leading space on wrapped lines.
                if (unit is MeasuredUnit.PlainGlyph && unit.text == " ") {
                    continue
                }
            }
            currentLine += unit
            currentWidth += unit.widthPx
        }
        if (currentLine.isNotEmpty()) {
            outLines += currentLine
        }
    }

    private fun tokenizeForWrapping(text: String): List<String> {
        val result = mutableListOf<String>()
        val asciiWord = StringBuilder()

        fun flushAscii() {
            if (asciiWord.isNotEmpty()) {
                result += asciiWord.toString()
                asciiWord.setLength(0)
            }
        }

        for (ch in text) {
            if (ch.code in 0x21..0x7E) {
                asciiWord.append(ch)
            } else {
                flushAscii()
                result += ch.toString()
            }
        }
        flushAscii()
        return result
    }
}
