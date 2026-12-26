package app.remoteplayer.novel

import java.util.BitSet

/**
 * 每行都硬换行的 TXT：一段话被切成许多一样宽的行，例如古登堡的公版书和早年的网络小说。
 * 这里认出哪些行是上一行的继续。[JoinedText] 用它把一段话接起来。
 */
class HardWrap private constructor(private val continued: BitSet) {
    fun continues(line: Int): Boolean = continued[line]

    private class Line(text: String) {
        val blank: Boolean
        val width: Int
        /** 几个字。按字数折行的书，恰好折在空格后面时那个空格也算 */
        val chars: Int
        val indent: Int
        /** 停在句子中间 */
        val open: Boolean
        /** 换行时要整个留在一起的开头：一个汉字，或一个英文单词连同前面的空格 */
        val head: Int

        // 整本书的行都要留着，只记数，不留文字
        init {
            val body = text.trimEnd { it.isBlankChar() }
            blank = body.isEmpty()
            width = body.sumOf(::columns)
            chars = minOf(text.length, body.length + 1)
            indent = body.takeWhile { it.isBlankChar() }.sumOf(::columns)
            open = !blank && body.last() !in ENDS
            head = body.trimStart { it.isBlankChar() }.let { t ->
                if (t.isEmpty()) 0 else if (columns(t[0]) == 2) 2 else 1 + t.takeWhile { !it.isBlankChar() && columns(it) == 1 }.length
            }
        }
    }

    private class Shape(val width: Int, val indented: Boolean, val spaced: Boolean)

    /** 逐行判断是不是接着上一行。[lines] 是全书的行 */
    private class Joiner(private val lines: List<Line>, private val shape: Shape) {
        /** 有字的行，和每一行前面有几个这样的行 */
        private val filled = lines.indices.filter { !lines[it].blank }
        private val rank = IntArray(lines.size).also { r -> filled.forEachIndexed { n, i -> r[i] = n } }

        /** 诗、名单这种本来就短的不能拿来当行宽，所以不低于全书的六成 */
        private fun atLeast(width: Int) = maxOf(width, (shape.width * 0.6).toInt())

        /**
         * [line] 前后两边量到的行宽里窄的那个。拼起来的书在 [NEAR] 行中间变了宽度时，一整批只量得出宽的，
         * 窄的那些行会一行都接不上。
         */
        private fun around(line: Int): Int {
            val at = rank[line]
            return listOf(at - AROUND until at, at until at + AROUND).filter { it.first >= 0 && it.last < filled.size }
                .minOfOrNull { part -> atLeast(most(part.map { lines[filled[it]].width })) } ?: Int.MAX_VALUE
        }

        fun mark(from: Int, until: Int, out: BitSet) {
            val text = lines.subList(from, until).filter { !it.blank }
            // 拼起来的书各部分折得不一样宽，所以一批一批地量
            val width = if (text.size < 20) shape.width else atLeast(most(text.map { it.width }))
            val chars = if (text.size < 20) Int.MAX_VALUE else most(text.map { it.chars })
            for (i in maxOf(from, 1) until until) if (joins(i, width, chars)) out.set(i)
        }

        private fun joins(line: Int, width: Int, chars: Int): Boolean {
            val before = lines[line - 1]
            val after = lines[line]
            if (before.blank || after.blank || shape.indented && after.indent >= 2) return false
            // 恰好在句号处换行：要靠缩进或空行才分得清是不是新的一段
            if (!before.open && !shape.indented && !shape.spaced) return false
            // 是不是因为再也放不下下一行的开头才换的行
            val reach = before.width + after.head + if (before.open) 10 else 4
            return reach > width ||
                // 按字数折的行，夹着数字、英文时占的列数不满
                before.chars >= chars ||
                (before.open || shape.indented) && reach > atLeast(0) && reach > around(line)
        }
    }

    companion object {
        private const val ENDS = "。！？!?….”」』）)》】〕~～—：:；;\"'’*"

        /** 占几列：汉字和全角标点两列，其余一列 */
        private fun columns(c: Char): Int = if (c.code >= 0x2E80 || c in '\u2014'..'\u2026') 2 else 1

        /** 这本书是不是每行都硬换行。只看开头、中间和后面各一段。 */
        fun detect(book: BookText): Boolean {
            val lines = sample(book)
            val text = lines.filter { !it.blank }
            if (text.size < 30) return false
            val width = width(text)
            if (width !in 36..140) return false
            val open = text.filter { it.open }
            val wide = open.count { it.width >= width * 0.75 }
            // 正常的 TXT 一行一段，几乎都停在句末，长短也差得多
            return wide >= text.size * 0.3 && wide >= open.size * 0.6 && text.count { it.width > width * 1.3 } <= text.size * 0.02
        }

        fun of(book: BookText): HardWrap {
            val lines = (0 until book.size step NEAR).flatMap { from -> book.lines(from, minOf(from + NEAR, book.size)).map(::Line) }
            val joiner = Joiner(lines, shape(sample(book)))
            val out = BitSet(book.size)
            for (from in lines.indices step NEAR) joiner.mark(from, minOf(from + NEAR, lines.size), out)
            return HardWrap(out)
        }

        /** 除了个别特别长的，最多到多少 */
        private fun most(values: List<Int>) = values.sorted().let { if (it.isEmpty()) 0 else it[(it.lastIndex * 0.95).toInt()] }
        private fun width(text: List<Line>) = most(text.map { it.width })

        private fun shape(lines: List<Line>): Shape {
            val text = lines.filter { !it.blank }
            val width = width(text)
            val pairs = lines.zipWithNext().filter { !it.first.blank }
            // 停在句子中间的满行，下一行肯定是接着的：它们不缩进，而别处有缩进，缩进才说明是新的一段
            val sure = pairs.filter { (a, b) -> a.open && a.width >= width * 0.75 && !b.blank }
            val indented = text.count { it.indent >= 2 } >= text.size * 0.03 && sure.count { it.second.indent >= 2 } <= sure.size * 0.2
            val ends = pairs.filter { (a, _) -> !a.open && a.width < width * 0.75 }
            val spaced = ends.isNotEmpty() && ends.count { it.second.blank } >= ends.size * 0.6
            return Shape(width, indented, spaced)
        }

        private fun sample(book: BookText): List<Line> {
            if (book.size <= SAMPLE * 3) return book.lines(0, book.size).map(::Line)
            return listOf(0, book.size / 2, book.size - SAMPLE).flatMap { from -> book.lines(from, from + SAMPLE).map(::Line) }
        }

        private const val SAMPLE = 1500
        /** 每这么多行单独量一次行宽 */
        private const val NEAR = 200
        /** 一行前后各看这么多行，见 [Joiner.around] */
        private const val AROUND = 20
    }
}

private fun Char.isBlankChar() = isWhitespace() || Character.isSpaceChar(this) || this == '\uFEFF'

/**
 * 把硬换行接起来的 TXT。段的编号仍然是原来的行号：一段话算在它的第一行上，其余的行是空的，
 * 所以开关接行时目录、单条修正和阅读位置都还对得上。[heads] 是章节标题所在的行，它们总是单独一段。
 */
class JoinedText(private val raw: BookText, private val wrap: HardWrap, private val heads: Set<Int>) : Book by raw {
    private fun starts(line: Int) = !wrap.continues(line) || line in heads || line - 1 in heads

    override fun get(paragraph: Int): String = if (starts(paragraph)) join(paragraph).text.toString() else ""

    override fun lines(from: Int, until: Int): List<String> = (from until until).map(::get)

    /** 行里去掉行首空白后的文字接在 [at] 处，原来从第 [lead] 个字开始 */
    private class Piece(val line: Int, val at: Int, val lead: Int)
    private class Joined(val text: StringBuilder, val pieces: List<Piece>)

    private fun join(first: Int): Joined {
        val text = StringBuilder(raw[first])
        val pieces = arrayListOf(Piece(first, 0, 0))
        var line = first + 1
        while (line < size && !starts(line)) {
            val more = raw[line]
            val lead = more.indexOfFirst { !it.isBlankChar() }.coerceAtLeast(0)
            while (text.isNotEmpty() && text.last().isBlankChar()) text.setLength(text.length - 1)
            // 英文单词之间补回空格；行末的连字符多半是词里本来就有的
            if (text.isNotEmpty() && narrow(text.last()) && narrow(more[lead]) && text.last() != '-') text.append(' ')
            pieces += Piece(line, text.length, lead)
            text.append(more, lead, more.length)
            line++
        }
        return Joined(text, pieces)
    }

    private fun narrow(c: Char) = c.code < 0x2E80

    /** 没接行时的位置换算成接行后的 */
    fun fromRaw(spot: TextSpot): TextSpot {
        if (spot.paragraph !in 0 until size) return spot
        var first = spot.paragraph
        while (first > 0 && !starts(first)) first--
        val piece = join(first).pieces.last { it.line <= spot.paragraph }
        return TextSpot(first, piece.at + (spot.offset - piece.lead).coerceAtLeast(0))
    }

    fun toRaw(spot: TextSpot): TextSpot {
        if (spot.paragraph !in 0 until size || !starts(spot.paragraph)) return spot
        val piece = join(spot.paragraph).pieces.last { it.at <= spot.offset }
        return TextSpot(piece.line, spot.offset - piece.at + piece.lead)
    }
}
