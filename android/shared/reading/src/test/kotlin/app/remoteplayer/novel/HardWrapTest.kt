package app.remoteplayer.novel

import app.remoteplayer.data.Root
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 每行都硬换行的 TXT。文字随机造，按固定宽度折行，再看能不能原样接回来。 */
class HardWrapTest {
    private val random = Random(7)
    private fun book(text: String) = BookText(text.toByteArray(), TextEncoding.UTF8)

    private fun sentence(n: Int) = buildString {
        repeat(n) { append(('一'.code + random.nextInt(3000)).toChar()); if (random.nextInt(12) == 0) append('，') }
        append(if (random.nextInt(4) == 0) "？”" else "。")
    }
    private fun chinese(n: Int) = List(n) { "　　" + (0..random.nextInt(5)).joinToString("") { sentence(random.nextInt(4, 40)) } }
    private fun wrap(p: String, columns: Int) = p.chunked(columns)

    private fun words(n: Int) = List(n) { "abcdefghijklmnop".take(random.nextInt(1, 12)) }
    private fun english(n: Int) = List(n) { words(random.nextInt(5, 120)).joinToString(" ") + "." }
    private fun wrapWords(p: String, columns: Int): List<String> {
        val out = mutableListOf(StringBuilder())
        for (w in p.split(' ')) {
            if (out.last().isNotEmpty() && out.last().length + 1 + w.length > columns) out += StringBuilder()
            if (out.last().isNotEmpty()) out.last().append(' ')
            out.last().append(w)
        }
        return out.map { it.toString() }
    }

    private fun joined(raw: BookText, heads: Set<Int> = emptySet()) = JoinedText(raw, HardWrap.of(raw), heads)
    private fun shown(b: Book) = (0 until b.size).map { b[it] }.filter { it.isNotBlank() }

    @Test fun `中文按固定宽度折行，有缩进`() {
        for (columns in listOf(20, 32, 40)) {
            val text = chinese(400)
            val raw = book(text.flatMap { wrap(it, columns) }.joinToString("\r\n"))
            assertTrue("$columns", HardWrap.detect(raw))
            assertEquals("$columns", text, shown(joined(raw)))
        }
    }

    @Test fun `前后两部分折得不一样宽，中间夹着诗`() {
        val a = chinese(300)
        val poem = List(300) { "　　　　" + sentence(7).replace("，", "").take(7) }
        val b = chinese(300)
        val raw = book((a.flatMap { wrap(it, 27) } + poem + b.flatMap { wrap(it, 36) }).joinToString("\n"))
        assertTrue(HardWrap.detect(raw))
        val shown = shown(joined(raw))
        // 换宽度的地方落在同一批行里，允许那一小截接错
        val lost = (a + poem + b).count { it !in shown.toHashSet() }
        assertTrue("$lost 段没有还原", lost <= 40)
    }

    @Test fun `一批行中间变窄变宽，两边都接得上`() {
        // 宽度变化的地方随便落在哪里都一样
        for (n in listOf(60, 75, 90)) for ((a, b) in listOf(27 to 36, 36 to 27)) {
            val first = chinese(n)
            val second = chinese(300)
            val raw = book((first.flatMap { wrap(it, a) } + second.flatMap { wrap(it, b) }).joinToString("\n"))
            val shown = shown(joined(raw)).toHashSet()
            val lost = (first + second).count { it !in shown }
            assertTrue("$n $a $b：$lost 段没有还原", lost <= 2)
        }
    }

    @Test fun `按字数折行，夹着英文和数字`() {
        val text = List(400) {
            "　　" + (0..random.nextInt(5)).joinToString("") {
                if (random.nextInt(4) == 0) "他看了看 Windows ${random.nextInt(7, 12)} 的屏幕，写着“Hello, world!”。" else sentence(random.nextInt(4, 40))
            }
        }
        val raw = book(text.flatMap { wrap(it, 34) }.joinToString("\n"))
        assertTrue(HardWrap.detect(raw))
        // 折行时行首的空格会去掉，比的时候也不看空格
        fun bare(s: String) = s.filter { !it.isWhitespace() }
        assertEquals(text.map(::bare), shown(joined(raw)).map(::bare))
    }

    @Test fun `英文折行，段落之间空一行`() {
        val text = english(300)
        val raw = book(text.joinToString("\n\n") { wrapWords(it, 72).joinToString("\n") })
        assertTrue(HardWrap.detect(raw))
        assertEquals(text, shown(joined(raw)))
    }

    @Test fun `成批取和一段段取一样`() {
        val text = (chinese(50) + "" + english(50) + "" + "").joinToString("\r\n")
        for (e in TextEncoding.entries) for (tail in listOf("", "\n", "\r\n\r\n")) {
            val bytes = (text + tail).toByteArray(e.charset)
            // 再弄坏几处
            for (broken in listOf(bytes, bytes.clone().also { b -> for (i in b.indices step 97) b[i] = 0x81.toByte() })) {
                val b = BookText(broken, e)
                assertEquals("$e", (0 until b.size).map(b::get), b.lines(0, b.size))
                assertEquals(b.lines(0, b.size).subList(3, 9), b.lines(3, 9))
            }
        }
        val old = BookText("一\r二\r\r三".toByteArray(), TextEncoding.UTF8)
        assertEquals(listOf("一", "二", "", "三"), old.lines(0, old.size))
        assertEquals(listOf(""), book("").let { it.lines(0, it.size) })
    }

    @Test fun `正常的一行一段不动`() {
        assertFalse(HardWrap.detect(book(chinese(2000).joinToString("\n"))))
        assertFalse(HardWrap.detect(book(english(2000).joinToString("\n\n"))))
        assertFalse(HardWrap.detect(book(List(500) { sentence(random.nextInt(3, 14)) }.joinToString("\n"))))
        assertFalse("诗", HardWrap.detect(book(List(500) { "春眠不觉晓" }.joinToString("\n"))))
        assertFalse(HardWrap.detect(book("")))
        // 用户硬要打开也不该出错
        for (t in listOf("", "一", "\n\n\n", "a\nb")) joined(book(t)).let { b -> repeat(b.size) { b[it] } }
    }

    @Test fun `标题单独一段，位置能来回换算`() {
        val body = List(200) { if (it % 20 == 0) listOf("第${it / 20 + 1}章 名字很长很长很长很长很长很长很长很长") else wrap(chinese(1)[0], 20) }
        val raw = book(body.flatten().joinToString("\n"))
        val heads = TocRules.chapters(raw, TocRules.pick(raw)!!.rule).map { it.paragraph }.toSet()
        assertEquals(10, heads.size)
        val book = joined(raw, heads)
        for (h in heads) assertEquals(raw[h], book[h])
        var moved = 0
        for (line in 0 until raw.size) for (offset in listOf(0, raw[line].length / 2)) {
            val lead = raw[line].length - raw[line].trimStart().length
            val spot = TextSpot(line, maxOf(offset, lead))
            val there = book.fromRaw(spot)
            assertEquals(raw[line][spot.offset], book[there.paragraph][there.offset])
            assertEquals(spot, book.toRaw(there))
            if (there != spot) moved++
        }
        assertTrue(moved > 100)
    }

    @Test fun `听书时开关接行，还念同一个字`() {
        val raw = book(chinese(60).flatMap { wrap(it, 20) }.joinToString("\n"))
        val on = joined(raw)
        val onHeads = joined(raw, setOf(7))
        fun source(b: Book, lines: Int = raw.size) = SpeechSource(Root("本机", "x"), "a.txt", "a", SpeechFeed(b, emptyList(), emptyList()), b, lines)
        var moved = 0
        for (line in 0 until raw.size) {
            val spot = TextSpot(line, raw[line].length - 1)
            if (raw[line].isBlank()) continue
            val there = source(on).spotFrom(source(raw), spot)!!
            assertEquals(raw[line][spot.offset], on[there.paragraph][there.offset])
            assertEquals(spot, source(raw).spotFrom(source(on), there))
            val other = source(onHeads).spotFrom(source(on), there)!!
            assertEquals(raw[line][spot.offset], onHeads[other.paragraph][other.offset])
            if (there != spot) moved++
        }
        assertTrue(moved > 100)
        assertEquals(null, source(on, 3).spotFrom(source(raw), TextSpot(0, 0)))
    }

    /** 以前的规则少接了一处，存下来的位置落在后半截；现在接上了，还要停在同一个字 */
    @Test fun `规则改了，以前存的位置还对得上`() {
        val raw = book(chinese(60).flatMap { wrap(it, 20) }.joinToString("\n"))
        val now = joined(raw)
        var moved = 0
        for (line in 1 until raw.size) {
            // 拿章节标题在前一行断开，代替以前没接上
            val old = joined(raw, setOf(line - 1))
            for (offset in listOf(0, old[line].length / 2, old[line].lastIndex)) {
                if (old[line].getOrNull(offset)?.isWhitespace() != false) continue
                val there = now.fromRaw(TextSpot(line, offset))
                assertEquals(old[line][offset], now[there.paragraph][there.offset])
                if (there.paragraph != line) moved++ else assertEquals(offset, there.offset)
            }
        }
        assertTrue(moved > 100)
    }
}
