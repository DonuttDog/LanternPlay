package app.remoteplayer.novel

import app.remoteplayer.data.Root

/** 听书时一次念的一句。[from]、[until] 是它在原文段落里的范围，[text] 是念出来的文字（替换过的按替换后的念） */
data class Sentence(val paragraph: Int, val from: Int, val until: Int, val text: String) {
    val start get() = TextSpot(paragraph, from)
    val end get() = TextSpot(paragraph, until)
}

/** 把一段文字切成一句一句，好让语音引擎边合成边念。 */
object SpeechText {
    /** 不到这么多字的并进下一句：「“好！”他说。」分开念会一顿一顿的 */
    private const val SHORT = 8
    /** 超过这么多字还没到句号，就在逗号处切开 */
    private const val LONG = 80
    /** 连逗号也没有时硬切 */
    private const val MOST = 160

    private const val ENDS = "。！？!?…；;"
    private const val PAUSES = "，、,：:—"
    private const val CLOSERS = "”’」』）)】》〉］]\"'"

    /** 没有能念的字的句子（一排星号、一串省略号）不要 */
    fun split(p: LayoutParagraph): List<Sentence> {
        val t = p.text
        val out = ArrayList<Sentence>()
        var start = 0
        fun cut(until: Int) {
            var a = start
            var b = until
            start = until
            while (a < b && blank(t[a])) a++
            while (b > a && blank(t[b - 1])) b--
            if ((a until b).none { t[it].isLetterOrDigit() || t[it].isSurrogate() }) return
            val from = p.originOf(a)
            // 替换出来的字都指着原文同一处，起点可能等于终点
            out += Sentence(p.index, from, maxOf(p.originOf(b), from + 1), t.substring(a, b))
        }
        var i = 0
        while (i < t.length) {
            val size = i + 1 - start
            when {
                ends(t, i) -> {
                    var end = i + 1
                    while (end < t.length && (t[end] in ENDS || t[end] == '.' || t[end] in CLOSERS)) end++
                    if (end - start >= SHORT) cut(end)
                    i = end
                    continue
                }
                size >= LONG && t[i] in PAUSES && t.getOrNull(i + 1) != t[i] -> cut(i + 1)
                size >= MOST -> {
                    // 英文退回到上一个空格，不把词切开；表情的两半也不能拆
                    val space = t.lastIndexOf(' ', i)
                    cut(if (space > start + MOST / 2) space + 1 else if (t[i].isHighSurrogate()) i else i + 1)
                }
            }
            i++
        }
        if (start < t.length) cut(t.length)
        return out
    }

    /** 英文的句点后面要有空格才算，免得切开 3.14 和网址 */
    private fun ends(t: String, i: Int): Boolean =
        t[i] in ENDS || t[i] == '.' && (i + 1 == t.length || blank(t[i + 1]) || t[i + 1] in CLOSERS)

    private fun blank(c: Char) = c.isWhitespace() || Character.isSpaceChar(c) || c.isISOControl() || c == '\uFEFF'

    /** 大半是汉字：手机的语音默认不是中文时，要换成中文的来念 */
    fun chinese(sample: String): Boolean {
        val letters = sample.count { it.isLetter() }
        return letters > 0 && sample.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } * 2 >= letters
    }
}

/**
 * 按顺序给出一本书里要念的句子。离开阅读页后还要接着念，所以自己留着书的文字，不依赖阅读页。
 * 有正则替换时会等，不要在界面线程调。
 */
class SpeechFeed(private val book: Book, rules: List<TextRule>, @Volatile var heads: List<Chapter>) {
    private val replacer = TextReplacer(rules)
    private var from = 0
    private var batch: List<List<Sentence>> = emptyList()

    @Synchronized
    private fun of(paragraph: Int): List<Sentence> {
        if (paragraph !in from until from + batch.size) {
            // 往回找时也别每段都重新读一批
            from = maxOf(0, if (paragraph == from - 1) paragraph - BATCH + 1 else paragraph)
            val until = minOf(from + BATCH, book.size)
            batch = replacer.apply(book.lines(from, until)).mapIndexed { i, r -> SpeechText.split(LayoutParagraph(from + i, r.text, origin = r.origin)) }
        }
        return batch[paragraph - from]
    }

    private fun first(paragraphs: IntProgression): Sentence? = paragraphs.firstNotNullOfOrNull { of(it).firstOrNull() }

    /** [spot] 所在的那一句；那里没有可念的就往后找。后面都没有了返回 null */
    fun at(spot: TextSpot): Sentence? {
        if (spot.paragraph >= book.size) return null
        val here = maxOf(0, spot.paragraph)
        return of(here).firstOrNull { it.until > spot.offset } ?: first(here + 1 until book.size)
    }

    fun after(s: Sentence): Sentence? = of(s.paragraph).firstOrNull { it.from > s.from } ?: first(s.paragraph + 1 until book.size)

    /** 上一段、下一段的开头。往回时，先回到这一段的开头；到头了返回 null */
    fun paragraph(spot: TextSpot, step: Int): Sentence? {
        if (step > 0) return first(spot.paragraph + 1 until book.size)
        val here = of(spot.paragraph.coerceIn(0, maxOf(0, book.size - 1))).firstOrNull()
        return if (here != null && here.from < spot.offset) here else first(spot.paragraph - 1 downTo 0)
    }

    /** 把 [old] 里的位置换算成这一份的。两份的行号要一样，只是接行开关或章节标题不同 */
    fun spotFrom(old: SpeechFeed, spot: TextSpot): TextSpot {
        val raw = (old.book as? JoinedText)?.toRaw(spot) ?: spot
        return (book as? JoinedText)?.fromRaw(raw) ?: raw
    }

    /** 第几章；第一章之前为 -1 */
    fun chapterAt(paragraph: Int): Int = heads.indexOfLast { it.paragraph <= paragraph }
    fun titleAt(paragraph: Int): String = heads.getOrNull(chapterAt(paragraph))?.title.orEmpty()

    /** 念到 [s] 时的全书进度 */
    fun progress(s: Sentence): Float = book.fraction(s.paragraph + 1)

    /** 从 [spot] 往后取一点文字，看是什么语言 */
    fun chineseAt(spot: TextSpot): Boolean {
        val at = spot.paragraph.coerceIn(0, book.size)
        val text = StringBuilder()
        for (i in at until minOf(at + BATCH, book.size)) { text.append(book[i]); if (text.length > 400) break }
        return SpeechText.chinese(text.toString())
    }

    private companion object {
        const val BATCH = 40
    }
}

/**
 * 要念的一本书：阅读页打开时的文字、替换和章节。
 * [text] 不同说明念出来的会不一样；[numbering] 不同说明行号变了，原来的位置不能用。
 */
class SpeechSource(val root: Root, val path: String, val title: String, val feed: SpeechFeed, val text: Any, val numbering: Any) {
    fun sameBook(other: SpeechSource?) = other != null && root == other.root && path == other.path

    /** 从 [old] 换成这一份时，念到的位置 [spot] 在这里是哪里；对不上时返回 null */
    fun spotFrom(old: SpeechSource, spot: TextSpot): TextSpot? = if (numbering == old.numbering) feed.spotFrom(old.feed, spot) else null
}
