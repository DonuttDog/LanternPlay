package app.remoteplayer.novel

import app.remoteplayer.ChineseTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/** 移植 Legado 代码前的审计：上游的毛病用测试固定下来，再确认我们这边没有。文字都是自己造的。 */
class NovelTest {
    init { ChineseTexts.use() }

    /** 搜索结果的摘录不从英文单词中间开始；汉字从哪个字开始都行 */
    @Test fun excerptStartsAtWord() {
        assertEquals("10 begins ", "Chapter 10 begins here".let { it.substring(wordStart(it, 3, 18), 18).trimStart() })
        assertEquals("章灯火通明", "第十章灯火通明".let { it.substring(wordStart(it, 2, 7), 7) })
        assertEquals("tional", "Unconditional".let { it.substring(wordStart(it, 7, 13), 13) })
    }

    /** 汉字和全角标点 10，其余 5。 */
    private object Mono : GlyphMeasurer {
        override fun width(cluster: String) = when {
            cluster.length == 2 && (cluster == "……" || cluster == "——") -> 20f
            cluster[0].code < 0x2000 -> 5f
            else -> 10f
        }
        override val lineHeight = 10f
        override val baseline = 8f
    }

    private fun style(width: Float, height: Float = 1e6f, indent: Int = 2, spacing: Float = 0f) =
        PageStyle(width, height, lineSpacing = 1f, indentChars = indent, letterSpacingPx = spacing)

    private fun lines(text: String, width: Float, indent: Int = 2) =
        PageLayout.layout(listOf(LayoutParagraph(0, text)), style(width, indent = indent), Mono).flatMap { it.lines }

    private val simplified = "　　他推开门，屋里没有人。桌上的灯还亮着，茶已经凉了。“你终于来了……”有人在身后说。\n"
    private val traditional = "　　他推開門，屋裡沒有人。桌上的燈還亮著，茶已經涼了。「你終於來了……」有人在身後說。\n"

    // ---- 断行和分页 ----

    @Test fun `省略号后面是引号时上游会把它拆到两行，我们不会`() {
        val chars = "一二三……”四".map(Char::toString)
        val upstream = ChineseLineBreaker(chars, FloatArray(chars.size) { 10f }, 0, 40, 10f, 0f)
        assertEquals("…", chars[upstream.lineClusterStarts[1]])

        for (width in 40..200 step 10) for (mark in listOf("……", "——")) {
            lines("一二三四五六七${mark}”八九十甲乙${mark}丙丁", width.toFloat()).forEach { line ->
                assertFalse(line.clusters.any { it == "…" || it == "—" })
            }
        }
    }

    @Test fun `段落以字母或引号开头时，断行结果不变`() {
        // 上游拿段落第一个字的宽度当汉字宽度：换成窄字母，同一段文字断在不同的地方
        val chars = "一二三四。”五六".map(Char::toString)
        val widths = FloatArray(chars.size) { if (chars[it] == "。" || chars[it] == "”") 7f else 10f }
        fun starts(ideograph: Float) = ChineseLineBreaker(chars, widths, 0, 50, ideograph, 0f).lineClusterStarts.toList()
        assertNotEquals(starts(10f), starts(5f))
    }

    @Test fun `随机文字和宽度：不丢字、不越界、标点不在行首`() {
        val pool = "一二三四五六七八九十，。！？、；：“”‘’（）《》「」…—ab cD1 2.,!?\"'　～·".toList()
        val random = Random(20261223)
        var bad = 0
        repeat(20_000) { round ->
            val text = String(CharArray(random.nextInt(1, 80)) { pool[random.nextInt(pool.size)] })
            val width = random.nextInt(30, 260).toFloat()
            val spacing = random.nextInt(0, 3).toFloat()
            val s = style(width, 60f, spacing = spacing)
            val pages = PageLayout.layout(listOf(LayoutParagraph(0, text)), s, Mono)
            val all = pages.flatMap { it.lines }
            val message = "round=$round width=$width spacing=$spacing text=$text"
            fun visible(t: String) = t.filterNot { it.isWhitespace() || Character.isSpaceChar(it) }
            assertEquals(message, visible(text), visible(all.joinToString("") { it.clusters.joinToString("") }))
            all.forEachIndexed { i, line ->
                val right = line.x.last() + Mono.width(line.clusters.last())
                assertTrue("$message 第 $i 行超出版心 $right", right <= maxOf(width, 10f) + 0.01f || line.clusters.size == 1)
                assertTrue(message, line.x.toList().zipWithNext().all { (a, b) -> b > a - 0.01f })
                if (i > 0) assertTrue(message, all[i - 1].start < line.start)
            }
            pages.forEach { p -> assertTrue(message, p.lines.last().top + Mono.lineHeight <= 60f) }
            // 很窄的版心顾不上避头；上一行全是标点时也没有合法的地方可断
            if (width >= 120) for (i in 1 until all.size) {
                val head = all[i].clusters.first()
                val before = all[i - 1].clusters
                val couldMove = (1 until before.size).any {
                    before[it][0] in '一'..'龥' && (before[it - 1][0] in '一'..'龥' || before[it - 1] in setOf("，", "。"))
                }
                if (couldMove && head in setOf("，", "。", "！", "？", "、", "；", "：") && before.last() != head) {
                    bad++
                    if (bad <= 5) println("行首标点：$message 第 $i 行")
                }
            }
        }
        println("行首出现句读标点的行数：$bad")
        assertEquals(0, bad)
    }

    @Test fun `版心窄到放不下一个字也能排完`() {
        for (w in listOf(0f, 3f, 10f, 11f)) assertEquals(6, lines("一二三四五六", w).sumOf { it.clusters.size })
    }

    @Test fun `首行缩进，末行不拉开，其余行两端对齐`() {
        val out = lines("一二三四五六七八九十一二三", 65f)
        assertEquals(20f, out[0].x[0])
        assertEquals(0f, out[1].x[0])
        assertEquals(65f, out[0].x.last() + 10f, 0.01f)
        assertEquals(listOf(0f, 10f, 20f), out.last().x.toList().take(3))
    }

    @Test fun `按位置找页，翻到哪页都能找回来`() {
        val paragraphs = List(200) { LayoutParagraph(it, "一二三四五六七八九十".repeat(it % 7 + 1)) }
        val pages = PageLayout.layout(paragraphs, style(95f, 100f), Mono)
        assertTrue(pages.size > 20)
        pages.forEachIndexed { i, page ->
            assertEquals(i, PageLayout.pageOf(pages, page.start))
            assertEquals(i, PageLayout.pageOf(pages, page.lines.last().start))
        }
        // 换字号后还落在包含原来那个字的页
        val spot = pages[13].start
        val again = PageLayout.layout(paragraphs, style(130f, 100f), Mono)
        val at = PageLayout.pageOf(again, spot)
        assertTrue(again[at].start <= spot && (at == again.lastIndex || again[at + 1].start > spot))
    }

    // ---- 编码 ----

    @Test fun `认出常见编码`() {
        val gbk = simplified.repeat(40)
        val big = traditional.repeat(40)
        for (e in listOf(TextEncoding.UTF8, TextEncoding.GB18030, TextEncoding.UTF16LE, TextEncoding.UTF16BE))
            assertEquals(e, TextEncoding.detect(gbk.toByteArray(e.charset)))
        for (e in listOf(TextEncoding.UTF8, TextEncoding.BIG5)) assertEquals(e, TextEncoding.detect(big.toByteArray(e.charset)))
        // 繁体字也常存成 GBK
        assertEquals(TextEncoding.GB18030, TextEncoding.detect(big.toByteArray(TextEncoding.GB18030.charset)))
        assertEquals(TextEncoding.GB18030, TextEncoding.detect("第一章 开始\n他来了。".toByteArray(TextEncoding.GB18030.charset)))
        assertEquals(TextEncoding.UTF8, TextEncoding.detect(ByteArray(0)))
    }

    @Test fun `没有 BOM 的 UTF-16，每段都用全角空格缩进`() {
        val text = "　　他来了。\r\n　　她走了。\r\n".repeat(200)
        for (e in listOf(TextEncoding.UTF16LE, TextEncoding.UTF16BE)) assertEquals(e, TextEncoding.detect(text.toByteArray(e.charset)))
    }

    @Test fun `开头是大段英文，后面才是中文`() {
        val head = "Downloaded from an example site. All rights reserved.\r\n".repeat(300)
        for (e in listOf(TextEncoding.GB18030, TextEncoding.UTF8))
            assertEquals(e, TextEncoding.detect((head + simplified.repeat(2000)).toByteArray(e.charset)))
        assertEquals(TextEncoding.BIG5, TextEncoding.detect((head + traditional.repeat(2000)).toByteArray(TextEncoding.BIG5.charset)))
    }

    @Test fun `有坏字节也不会整本变乱码`() {
        val bytes = simplified.repeat(2000).toByteArray()
        for (i in 1000 until bytes.size step 5000) bytes[i] = 0xFF.toByte()
        assertEquals(TextEncoding.UTF8, TextEncoding.detect(bytes))
        val book = BookText(bytes, TextEncoding.UTF8)
        assertEquals(2000, book.size)
        assertTrue(book[1999].endsWith("有人在身后说。"))
    }

    @Test fun `换编码后段落编号不变`() {
        val bytes = (simplified.repeat(300) + "尾").toByteArray(TextEncoding.GB18030.charset)
        val sizes = listOf(TextEncoding.GB18030, TextEncoding.BIG5, TextEncoding.UTF8).map { BookText(bytes, it).size }
        assertEquals(listOf(301, 301, 301), sizes)
    }

    @Test fun `换行的各种写法`() {
        fun texts(s: String, e: TextEncoding = TextEncoding.UTF8, head: ByteArray = ByteArray(0)) =
            BookText(head + s.toByteArray(e.charset), e).let { b -> List(b.size) { b[it] } }
        assertEquals(listOf("甲", "乙"), texts("甲\r\n乙"))
        assertEquals(listOf("甲", "乙"), texts("甲\r乙\r"))
        assertEquals(listOf("甲", "", "乙"), texts("甲\n\n乙", TextEncoding.UTF16LE, byteArrayOf(-1, -2)))
        // 上字节是 0x0A 的字（ਊ U+0A0A）不能当成换行
        assertEquals(listOf("甲\u0A0A乙", "丙"), texts("甲\u0A0A乙\n丙", TextEncoding.UTF16BE))
        assertEquals(listOf("甲"), texts("甲", TextEncoding.UTF8, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())))
        assertEquals(1, BookText(ByteArray(0), TextEncoding.UTF8).size)
    }

    // ---- 章节 ----

    private fun book(chapters: Int, words: Int, title: (Int) -> String) = BookText(buildString {
        repeat(chapters) { append(title(it + 1)).append('\n').append(("　　" + "他走在路上想着心事".repeat(5) + "。\n").repeat(words / 46)) }
    }.toByteArray(), TextEncoding.UTF8)

    @Test fun `各种标题都能选到合适的规则`() {
        val samples = mapOf<String, (Int) -> String>(
            "章" to { "第${it}章 标题" }, "全角数字" to { "第${"０１２３４５６７８９"[it % 10]}章 标题" },
            "回" to { "第${"一二三四五六七八九十"[it % 10]}回　夜雨" }, "话" to { "第${it}话 放学后" },
            "英文" to { "Chapter $it" }, "数字" to { "$it、出发" }, "缩进" to { "　　第${it}章 标题" },
        )
        for ((name, title) in samples) {
            val b = book(12, 1500, title)
            val rule = TocRules.pick(b)
            if (rule == null) fail("$name 没有认出规则")
            val found = TocRules.chapters(b, rule!!.rule)
            assertEquals("$name 用了「${rule.name}」", 12, found.size)
            assertEquals(name, title(1).trim(), found.first().title)
            assertEquals(name, 0, found.first().paragraph)
        }
    }

    @Test fun `短章节：上游的间隔会数少`() {
        // 每章约 500 字：间隔一千字时只数到一半，间隔放宽后都数得到，规则不会因此输给别的
        val b = book(3, 500) { "第${it}章" }
        assertNull(TocRules.pick(b, minGap = 5000))
        assertEquals(3, TocRules.chapters(b, TocRules.pick(b)!!.rule).size)
    }

    @Test fun `正文里提到章节不算`() {
        val text = "第一章 开始\n第三章里他提到过这件事，后来没有人再说。\n这一节课很长\n第一节课开始了\n第三部分游客走了\n第二章 继续\n正文完\n"
        val rule = TocRules.defaults.first { it.id == 1 }.rule
        assertEquals(listOf("第一章 开始", "第二章 继续"), TocRules.chapters(BookText(text.toByteArray(), TextEncoding.UTF8), rule).map { it.title })
    }

    @Test fun `真书里遇到的：圆圈当零、折行的正文、重复的标题`() {
        val text = "第四回　甲\n他没有说话。\n第五回　乙\n第四回中既將前事表明，此回暫不能寫\n第五回　乙\n第一○○回　丙\n第一〇九回：丁\n"
        val rule = TocRules.defaults.first { it.id == 3 }.rule
        assertEquals(
            listOf("第四回　甲", "第五回　乙", "第一○○回　丙", "第一〇九回：丁"),
            TocRules.chapters(BookText(text.toByteArray(), TextEncoding.UTF8), rule).map { it.title },
        )
        // 每卷重新编号的书，章号重复是正常的
        val volumes = "第一卷 上\n第一章\n第二章\n第二卷 下\n第一章\n第二章\n"
        assertEquals(6, TocRules.chapters(BookText(volumes.toByteArray(), TextEncoding.UTF8), rule).size)
    }

    @Test fun `没有章节的书不硬选规则`() {
        assertNull(TocRules.pick(BookText(simplified.repeat(500).toByteArray(), TextEncoding.UTF8)))
    }

    @Test fun `写坏的规则会超时退出，不会卡死`() {
        val b = BookText(("a".repeat(40) + "!\n").toByteArray(), TextEncoding.UTF8)
        val began = System.nanoTime()
        try {
            TocRules.chapters(b, "^(a+)+\\1!!$", timeoutMillis = 200)
            fail("应该超时")
        } catch (_: RegexTimeout) {
        }
        assertTrue((System.nanoTime() - began) / 1_000_000 < 2000)
    }

    @Test fun `默认规则都能编译`() = TocRules.defaults.forEach { TocRules.compile(it.rule) }

    // ---- 换名字 ----

    @Test fun `对调两个名字，长名字优先，特殊符号按字面`() {
        fun replace(text: String, vararg pairs: Pair<String, String>) =
            TextReplacer(pairs.map { TextRule(it.first, it.second) }).apply(text).text
        assertEquals("李四打了张三", replace("张三打了李四", "张三" to "李四", "李四" to "张三"))
        assertEquals("王五丰来了，小明走了", replace("张三丰来了，张三走了", "张三" to "小明", "张三丰" to "王五丰"))
        assertEquals("$1\\n来了", replace("A.B来了", "A.B" to "$1\\n"))
        assertEquals("AxB来了", replace("AxB来了", "A.B" to "甲"))
        assertEquals("来了", replace("来了"))
    }

    @Test fun `替换后位置仍指向原文`() {
        val text = "张三说：“李四，走。”张三走了"
        val r = TextReplacer(listOf(TextRule("张三", "欧阳小明"), TextRule("李四", ""))).apply(text)
        assertEquals("欧阳小明说：“，走。”欧阳小明走了", r.text)
        val p = LayoutParagraph(0, r.text, origin = r.origin)
        assertEquals(text.indexOf("走。"), p.originOf(r.text.indexOf("走。")))
        assertEquals(text.length, p.originOf(r.text.length))
    }

    @Test fun `正则替换和按字面的一起用，位置仍指向原文`() {
        val text = "他说吐司（求票）很好吃（求 收藏）吧"
        val r = TextReplacer(listOf(TextRule("（求(.+?)）", "[$1]", regex = true), TextRule("吐司", "多士面包"))).apply(text)
        assertEquals("他说多士面包[票]很好吃[ 收藏]吧", r.text)
        val p = LayoutParagraph(0, r.text, origin = r.origin)
        for (word in listOf("很好吃", "吧")) assertEquals(text.indexOf(word), p.originOf(r.text.indexOf(word)))
        assertEquals(text.indexOf("（求票"), p.originOf(r.text.indexOf("[票")))
        assertEquals(text.length, p.originOf(r.text.length))
        assertEquals(3, r.hits)
        assertEquals("甲乙", TextReplacer(listOf(TextRule("x*", "-", regex = true))).apply("甲乙").text)
        assertEquals("甲-乙", TextReplacer(listOf(TextRule("x*", "-", regex = true))).apply("甲xx乙").text)
        assertEquals("甲", TextReplacer(listOf(TextRule("甲", "乙", enabled = false))).apply("甲").text)
    }

    @Test fun `写错的正则跳过并说明原因`() {
        assertEquals(null, TextRules.check(TextRule("(a)(b)", "$2$1", regex = true)))
        assertEquals(null, TextRules.check(TextRule("(a", "$9")))
        for (bad in listOf(TextRule("(a", "", true), TextRule("a", "$1", true), TextRule("a", "$", true), TextRule(""))) {
            assertTrue("$bad", TextRules.check(bad) != null)
            assertEquals("(a) a$", TextReplacer(listOf(bad)).apply("(a) a$").text)
        }
    }

    @Test fun `正则的报错说成中文`() {
        fun why(from: String) = TextRules.check(TextRule(from, regex = true))!!
        for ((bad, part) in listOf("第(章" to "圆括号", "第)章" to "圆括号", "第[章" to "方括号", "*章" to "前面没有", "章{2,1}" to "花括号", "\\q" to "反斜杠")) {
            assertTrue("$bad: ${why(bad)}", part in why(bad))
            assertTrue(why(bad), Regex("第 [1-7] 个字附近").containsMatchIn(why(bad)))
        }
    }

    @Test fun `太慢的正则跳过，其他规则照常`() {
        val slow = TextRule("^(a+)\\1*(a+)\\2*(a+)\\3*(a+)\\4*$", "", regex = true)
        val told = mutableListOf<TextRule>()
        val r = TextReplacer(listOf(slow, TextRule("b", "c"), TextRule("c", "d", regex = true)), timeoutMillis = 200) { told += it }
        assertEquals("a".repeat(400) + "d", r.apply("a".repeat(400) + "b").text)
        r.apply("a".repeat(400) + "b")
        assertEquals(listOf(slow), told)
    }

    @Test fun `替换规则导出再导入，手写清单也认`() {
        val rules = listOf(TextRule("吐司", "多士"), TextRule("(a)", "$1\"", regex = true, enabled = false))
        assertEquals(rules, TextRules.parse(TextRules.export(rules)))
        assertEquals(listOf(TextRule("吐司", "多士"), TextRule("求票")), TextRules.parse("\uFEFF吐司 => 多士\n\n说明\n求票→\n"))
        assertEquals(listOf(TextRule("第\\d+更", "", true)), TextRules.parse("re:第\\d+更=>"))
        assertEquals(listOf(TextRule("a", "b", true)), TextRules.parse("""[{"id":1,"name":"x","pattern":"a","replacement":"b","isRegex":true,"scope":null}]"""))
        assertTrue(runCatching { TextRules.parse("没有规则") }.isFailure)
        assertEquals(listOf(TextRule("a", "2"), TextRule("b", "1")), TextRules.merge(listOf(TextRule("a", "1"), TextRule("b", "1")), listOf(TextRule("a", "2"))))
    }
}
