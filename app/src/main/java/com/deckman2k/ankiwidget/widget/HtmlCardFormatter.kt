package com.deckman2k.ankiwidget.widget

/**
 * Structured representation of an Anki card side suitable for both plain TextView/GlanceText
 * and true above-text ruby furigana rendering.
 */
data class ParsedCardContent(
    val lines: List<List<CardSegment>>,
    val plainText: String,
    val hasFurigana: Boolean
)

sealed interface CardSegment {
    data class Plain(
        val text: String,
        val isBold: Boolean = false,
        val isCloze: Boolean = false
    ) : CardSegment

    data class Ruby(
        val baseText: String,
        val furigana: String,
        val isBold: Boolean = false,
        val isCloze: Boolean = false
    ) : CardSegment
}

object HtmlCardFormatter {

    private val styleRegex = Regex("(?is)<style[^>]*>.*?</style>")
    private val scriptRegex = Regex("(?is)<script[^>]*>.*?</script>")
    private val soundRegex = Regex("\\[sound:[^]]+]")
    private val hrAnswerRegex = Regex("(?is)^.*?<hr\\s+id=[\"']?answer[\"']?\\s*/?>")
    private val rpRegex = Regex("(?is)<rp[^>]*>.*?</rp>")
    private val rubyBlockRegex = Regex("(?is)<ruby[^>]*>(.*?)</ruby>")
    private val rtTagRegex = Regex("(?is)<rt[^>]*>(.*?)</rt>")
    private val rbTagRegex = Regex("(?is)<rb[^>]*>(.*?)</rb>")
    private val lineBreakTagRegex = Regex("(?is)<(?:br\\s*/?|/p|/div|/li|/tr|/h[1-6])\\s*>")
    private val listItemOpenTagRegex = Regex("(?is)<li(?:\\s[^>]*)?>")
    private val blockOpenTagRegex = Regex("(?is)<(?:p|div|h[1-6])(?:\\s[^>]*)?>")
    private val boldOpenRegex = Regex("(?is)<(?:b|strong)(?:\\s[^>]*)?>")
    private val boldCloseRegex = Regex("(?is)</(?:b|strong)\\s*>")
    private val clozeSpanOpenRegex = Regex("(?is)<span[^>]*class=[\"'][^\"']*cloze[^\"']*[\"'][^>]*>")
    private val spanCloseRegex = Regex("(?is)</span\\s*>")
    private val anyTagRegex = Regex("(?is)<[^>]+>")

    // Matches Anki bracket furigana syntax such as:
    //   日本語[にほんご]  or  食[た]べる  or  漢[かん]字[じ]
    // Kanji/CJK ideographs + iteration mark 々 followed by [kana].
    private val bracketFuriganaRegex = Regex(
        "([\\u4E00-\\u9FFF\\u3400-\\u4DBF々ヶ]+)\\[([\\u3040-\\u309F\\u30A0-\\u30FFー・]+)]"
    )

    fun parse(
        rawHtml: String,
        stripBeforeAnswerHr: Boolean = false,
        stripFurigana: Boolean = false
    ): ParsedCardContent {
        if (rawHtml.isBlank()) {
            return ParsedCardContent(emptyList(), "", hasFurigana = false)
        }

        var working = rawHtml
            .replace(styleRegex, "")
            .replace(scriptRegex, "")
            .replace(soundRegex, "")

        if (stripBeforeAnswerHr) {
            working = working.replace(hrAnswerRegex, "")
        }

        // Normalize ruby tags into internal sentinel tokens (or strip readings if front-only).
        working = working.replace(rpRegex, "")
        working = normalizeRubyTags(working, stripFurigana = stripFurigana)

        // Normalize line breaks, list items, and inline emphasis/cloze spans.
        working = working
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(lineBreakTagRegex, "\n")
            .replace(listItemOpenTagRegex, "\n• ")
            .replace(blockOpenTagRegex, "\n")
            .replace(boldOpenRegex, "\uE001")
            .replace(boldCloseRegex, "\uE002")
            .replace(clozeSpanOpenRegex, "\uE003")
            .replace(spanCloseRegex, "\uE004")
            .replace(anyTagRegex, "")

        working = decodeHtmlEntities(working)
        working = normalizeBracketFurigana(working, stripFurigana = stripFurigana)

        val rawLines = working
            .split('\n')
            .map { line ->
                val trimmed = line.trim()
                // Clean up nested <li><ol><li>... artifacts so blank bullets or "• 1 ..." don't appear.
                if (trimmed.startsWith("• ")) {
                    val afterBullet = trimmed.removePrefix("• ").trim()
                    when {
                        afterBullet.isEmpty() -> ""
                        Regex("^\\d+[.)\\s].*").matches(afterBullet) -> afterBullet
                        else -> "• $afterBullet"
                    }
                } else {
                    trimmed
                }
            }
            .filter { it.isNotEmpty() && it != "•" }

        var anyFurigana = false
        val parsedLines = mutableListOf<List<CardSegment>>()
        val plainBuilder = StringBuilder()

        rawLines.forEachIndexed { lineIdx, line ->
            val segments = tokenizeLine(line)
            if (segments.isNotEmpty()) {
                if (lineIdx > 0 && plainBuilder.isNotEmpty()) {
                    plainBuilder.append('\n')
                }
                segments.forEach { seg ->
                    when (seg) {
                        is CardSegment.Plain -> plainBuilder.append(seg.text)
                        is CardSegment.Ruby -> {
                            anyFurigana = true
                            plainBuilder.append(seg.baseText)
                            if (seg.furigana.isNotBlank()) {
                                plainBuilder.append('(').append(seg.furigana).append(')')
                            }
                        }
                    }
                }
                parsedLines += segments
            }
        }

        return ParsedCardContent(
            lines = parsedLines,
            plainText = plainBuilder.toString().trim(),
            hasFurigana = anyFurigana
        )
    }

    private fun normalizeRubyTags(html: String, stripFurigana: Boolean): String {
        return rubyBlockRegex.replace(html) { match ->
            val inner = match.groupValues[1]
            val sb = StringBuilder()
            var cursor = 0
            for (rtMatch in rtTagRegex.findAll(inner)) {
                val baseRaw = inner.substring(cursor, rtMatch.range.first)
                val baseClean = stripTagsAndWhitespace(rbTagRegex.replace(baseRaw) { it.groupValues[1] })
                val rtClean = stripTagsAndWhitespace(rtMatch.groupValues[1])
                if (!stripFurigana && baseClean.isNotEmpty() && rtClean.isNotEmpty()) {
                    sb.append("\uE010").append(baseClean).append("\uE011").append(rtClean).append("\uE012")
                } else {
                    sb.append(baseClean)
                }
                cursor = rtMatch.range.last + 1
            }
            if (cursor < inner.length) {
                sb.append(stripTagsAndWhitespace(rbTagRegex.replace(inner.substring(cursor)) { it.groupValues[1] }))
            }
            sb.toString()
        }
    }

    private fun normalizeBracketFurigana(text: String, stripFurigana: Boolean): String {
        return bracketFuriganaRegex.replace(text) { match ->
            val base = match.groupValues[1]
            val reading = match.groupValues[2]
            if (stripFurigana) base else "\uE010$base\uE011$reading\uE012"
        }
    }

    private fun stripTagsAndWhitespace(input: String): String {
        return input.replace(anyTagRegex, "").trim()
    }

    private fun tokenizeLine(line: String): List<CardSegment> {
        val segments = mutableListOf<CardSegment>()
        val buffer = StringBuilder()
        var isBold = false
        var isCloze = false
        var i = 0

        fun flushPlain() {
            if (buffer.isNotEmpty()) {
                segments += CardSegment.Plain(
                    text = buffer.toString(),
                    isBold = isBold,
                    isCloze = isCloze
                )
                buffer.setLength(0)
            }
        }

        while (i < line.length) {
            when (val ch = line[i]) {
                '\uE001' -> {
                    flushPlain()
                    isBold = true
                    i++
                }
                '\uE002' -> {
                    flushPlain()
                    isBold = false
                    i++
                }
                '\uE003' -> {
                    flushPlain()
                    isCloze = true
                    i++
                }
                '\uE004' -> {
                    flushPlain()
                    isCloze = false
                    i++
                }
                '\uE010' -> {
                    flushPlain()
                    val sep = line.indexOf('\uE011', i + 1)
                    val end = if (sep != -1) line.indexOf('\uE012', sep + 1) else -1
                    if (sep != -1 && end != -1) {
                        val base = line.substring(i + 1, sep)
                        val rt = line.substring(sep + 1, end)
                        if (base.isNotEmpty()) {
                            segments += CardSegment.Ruby(
                                baseText = base,
                                furigana = rt,
                                isBold = isBold,
                                isCloze = isCloze
                            )
                        }
                        i = end + 1
                    } else {
                        i++
                    }
                }
                else -> {
                    buffer.append(ch)
                    i++
                }
            }
        }
        flushPlain()
        return segments
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
    }
}
