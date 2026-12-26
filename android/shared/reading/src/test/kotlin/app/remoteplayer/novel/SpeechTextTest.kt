package app.remoteplayer.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    private fun split(text: String) = SpeechText.split(LayoutParagraph(3, text)).map { it.text }
    private fun feed(text: String, rules: List<TextRule> = emptyList(), heads: List<Chapter> = emptyList()) =
        SpeechFeed(BookText(text.toByteArray(), TextEncoding.UTF8), rules, heads)

    @Test fun `按句号切开，引号跟着前一句`() {
        assertEquals(
            listOf("他沿着河岸走了很久。", "“你到底要去哪里？！”", "她又一次大声地问……"),
            split("　　他沿着河岸走了很久。“你到底要去哪里？！”她又一次大声地问……"),
        )
    }

    @Test fun `太短的并进下一句`() {
        assertEquals(listOf("“好！”他点了点头。", "走。"), split("“好！”他点了点头。走。"))
    }

    @Test fun `小数和网址不切开，英文按句子切`() {
        assertEquals(listOf("圆周率约等于3.14，见example.com的说明。"), split("圆周率约等于3.14，见example.com的说明。"))
        assertEquals(listOf("It was raining.", "Nobody came home."), split("It was raining. Nobody came home."))
    }

    @Test fun `长句在逗号处切，没有标点时硬切，一个字都不丢`() {
        val commas = "春夏秋冬又一年，".repeat(60)
        assertTrue(split(commas).size > 3)
        assertTrue(split(commas).all { it.length <= 90 })
        assertEquals(commas, split(commas).joinToString(""))
        val bare = "字".repeat(159) + "😀".repeat(200)
        assertTrue(split(bare).all { it.length <= 160 && !it.first().isLowSurrogate() && !it.last().isHighSurrogate() })
        assertEquals(bare, split(bare).joinToString(""))
        val words = "wonderful ".repeat(50).trim()
        assertTrue(split(words).all { s -> s.split(' ').all { it == "wonderful" } })
    }

    @Test fun `没有字的不念`() {
        assertEquals(emptyList<String>(), split("　　＊＊＊　＊＊＊"))
        assertEquals(emptyList<String>(), split("…………"))
        assertEquals(emptyList<String>(), split(""))
    }

    @Test fun `范围指着原文`() {
        val text = "　　第一句话说得很长。第二句话也不算短。"
        SpeechText.split(LayoutParagraph(3, text)).forEach { assertEquals(it.text, text.substring(it.from, it.until)) }
        // 念替换后的，标的是原文
        val s = feed("他吃了一片吐司面包就走了。", listOf(TextRule("吐司", "多士"))).at(TextSpot(0, 0))!!
        assertEquals("他吃了一片多士面包就走了。", s.text)
        assertEquals(0 to 13, s.from to s.until)
        // 替换让字数变了，后一句的位置也要对得上
        val f = feed("小明明明慢慢地走到了门口。然后他停下来不走了。", listOf(TextRule("小明明明", "张")))
        val next = f.after(f.at(TextSpot(0, 0))!!)!!
        assertEquals("然后他停下来不走了。", next.text)
        assertEquals(13, next.from)
    }

    @Test fun `从头念到尾，跳过空段`() {
        val f = feed((0 until 200).joinToString("\n\n***\n") { "这是第${it}段里的一句话。" })
        var s = f.at(TextSpot(0, 0))
        var n = 0
        while (s != null) { assertEquals("这是第${n}段里的一句话。", s.text); n++; s = f.after(s) }
        assertEquals(200, n)
        assertNull(f.at(TextSpot(100_000, 0)))
    }

    @Test fun `从句子中间开始时念整句，过了末尾就念下一段`() {
        val f = feed("第一句话说得很长。第二句话也不算短。\n另外一段的第一句话。")
        assertEquals("第二句话也不算短。", f.at(TextSpot(0, 12))!!.text)
        assertEquals("另外一段的第一句话。", f.at(TextSpot(0, 18))!!.text)
    }

    @Test fun `上一段先回到本段开头`() {
        val f = feed("第一段的第一句话。\n\n第二段的第一句话。第二段的第二句话。\n第三段的第一句话。")
        assertEquals(TextSpot(2, 0), f.paragraph(TextSpot(2, 9), -1)!!.start)
        assertEquals(TextSpot(0, 0), f.paragraph(TextSpot(2, 0), -1)!!.start)
        assertNull(f.paragraph(TextSpot(0, 0), -1))
        assertEquals(TextSpot(3, 0), f.paragraph(TextSpot(2, 9), 1)!!.start)
        assertNull(f.paragraph(TextSpot(3, 0), 1))
    }

    @Test fun `往回跳很多段`() {
        val f = feed((0 until 300).joinToString("\n") { "这是第${it}段里的一句话。" })
        var at = 299
        while (at > 0) { at = f.paragraph(TextSpot(at, 0), -1)!!.paragraph.also { assertEquals(at - 1, it) } }
    }

    @Test fun `章节和语言`() {
        val f = feed("前言\n第一章\n正文正文\n第二章\n正文", heads = listOf(Chapter(1, "第一章"), Chapter(3, "第二章")))
        assertEquals(listOf(-1, 0, 0, 1, 1), (0..4).map(f::chapterAt))
        assertEquals("第一章", f.titleAt(2))
        assertEquals("", f.titleAt(0))
        assertTrue(f.chineseAt(TextSpot(0, 0)))
        assertFalse(feed("Call me Ishmael. 白鲸").chineseAt(TextSpot(0, 0)))
        assertFalse(SpeechText.chinese("……"))
    }
}
