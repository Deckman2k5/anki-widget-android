package com.deckman2k.ankiwidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlCardFormatterTest {

    @Test
    fun parsesStandardRubyAndRbTags() {
        val html = "<style>.card{font-size:20px;}</style><ruby><rb>日本語</rb><rp>(</rp><rt>にほんご</rt><rp>)</rp></ruby>を勉強する"
        val parsed = HtmlCardFormatter.parse(html)

        assertTrue(parsed.hasFurigana)
        assertEquals("日本語(にほんご)を勉強する", parsed.plainText)
        assertEquals(1, parsed.lines.size)
        val first = parsed.lines[0][0] as CardSegment.Ruby
        assertEquals("日本語", first.baseText)
        assertEquals("にほんご", first.furigana)
    }

    @Test
    fun parsesAnkiBracketFuriganaAndStripsSoundTags() {
        val html = "<div> 漢字[かんじ]を覚[おぼ]える[sound:rec123.mp3]</div>"
        val parsed = HtmlCardFormatter.parse(html)

        assertTrue(parsed.hasFurigana)
        assertEquals("漢字(かんじ)を覚(おぼ)える", parsed.plainText)
    }

    @Test
    fun stripsQuestionBeforeAnswerHrWhenRequested() {
        val html = "Front Question<hr id=answer>Back Meaning"
        val parsed = HtmlCardFormatter.parse(html, stripBeforeAnswerHr = true)

        assertFalse(parsed.hasFurigana)
        assertEquals("Back Meaning", parsed.plainText)
    }

    @Test
    fun stripsRubyAndBracketFuriganaWhenRequested() {
        val html = "<ruby><rb>日本語</rb><rt>にほんご</rt></ruby>と 漢字[かんじ]"
        val parsed = HtmlCardFormatter.parse(html, stripFurigana = true)

        assertFalse(parsed.hasFurigana)
        assertEquals("日本語と 漢字", parsed.plainText)
    }

    @Test
    fun formatsGlossaryListItemsCleanly() {
        val html = "<ul><li>to be satisfied</li><li><ol><li>1 sense one</li><li></li></ol></li></ul>"
        val parsed = HtmlCardFormatter.parse(html)

        assertEquals("• to be satisfied\n1 sense one", parsed.plainText)
    }

    @Test
    fun preservesClozeFlagOnSpan() {
        val html = "これは<span class=\"cloze\">テスト</span>です"
        val parsed = HtmlCardFormatter.parse(html)

        assertFalse(parsed.hasFurigana)
        assertEquals("これはテストです", parsed.plainText)
        val clozeSeg = parsed.lines[0].first { it is CardSegment.Plain && it.isCloze } as CardSegment.Plain
        assertEquals("テスト", clozeSeg.text)
    }
}
