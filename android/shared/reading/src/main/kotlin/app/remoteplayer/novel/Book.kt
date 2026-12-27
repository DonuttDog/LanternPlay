package app.remoteplayer.novel

import app.remoteplayer.text.*
import app.remoteplayer.util.Said

/** 书里的一张插图。[path] 是它在书这个压缩包里的位置，宽高是图片自己的像素。 */
data class BookImage(val path: String, val width: Int, val height: Int)

/** 打不开这本书；[message] 直接给用户看。 */
class BookException(message: String) : Exception(message), Said

/** 一本书：一段一段的文字。段的编号从 0 开始，同一个文件每次打开都一样，阅读位置靠它记。 */
interface Book {
    val size: Int
    val byteCount: Int

    /** 某段在全书里的位置，0 到 1。 */
    fun fraction(paragraph: Int): Float
    fun paragraphAt(fraction: Float): Int
    fun byteLength(from: Int, until: Int): Int

    /** 不含换行符。插图和没有文字的段是空的。 */
    operator fun get(paragraph: Int): String

    /** 连着的好多段。要读遍全书时用它，比一段一段取快。 */
    fun lines(from: Int, until: Int): List<String> = (from until until).map(::get)

    /** 书自带的目录；没有时为空。 */
    val contents: List<Chapter> get() = emptyList()

    /** 书里标明了是标题的段。 */
    fun isTitle(paragraph: Int): Boolean = false
    fun image(paragraph: Int): BookImage? = null
}

/** 从 EPUB、DOCX 里读出来的书。 */
class ParsedBook internal constructor(
    private val texts: List<String>,
    private val images: Map<Int, BookImage>,
    private val titles: Set<Int>,
    override val contents: List<Chapter>,
) : Book {
    /** 每段的起始位置，按一个字两个字节算，和 TXT 差不多；最后多一个书末尾。 */
    private val starts = IntArray(texts.size + 1).also { out ->
        texts.forEachIndexed { i, t -> out[i + 1] = out[i] + if (i in images) IMAGE_BYTES else t.length * 2 + 2 }
    }

    override val size: Int get() = texts.size
    override val byteCount: Int get() = starts.last()
    override fun fraction(paragraph: Int): Float = if (byteCount == 0) 0f else starts[paragraph.coerceIn(0, size)].toFloat() / byteCount
    override fun paragraphAt(fraction: Float): Int {
        val at = starts.binarySearch((byteCount * fraction.toDouble()).toInt())
        return (if (at >= 0) at else -at - 2).coerceIn(0, maxOf(0, size - 1))
    }
    override fun byteLength(from: Int, until: Int): Int = starts[until] - starts[from]
    override fun get(paragraph: Int): String = texts[paragraph]
    override fun isTitle(paragraph: Int): Boolean = paragraph in titles
    override fun image(paragraph: Int): BookImage? = images[paragraph]

    private companion object {
        /** 一张插图大约占半页，算进度时当成这么多字 */
        const val IMAGE_BYTES = 400
    }
}

/** 一段一段地攒出一本 [ParsedBook]。 */
internal class BookBuilder {
    private class Head(val paragraph: Int, val level: Int)

    private val texts = ArrayList<String>()
    private val images = HashMap<Int, BookImage>()
    private val titles = HashSet<Int>()
    private val heads = ArrayList<Head>()
    private var chars = 0L

    /** 下一段的编号 */
    val next: Int get() = texts.size

    /** 空白的不要。[level] 从 1 开始，是标题的级别；0 为正文 */
    fun text(value: String, level: Int = 0) {
        val text = value.trim { it.isWhitespace() || Character.isSpaceChar(it) || it == '\uFEFF' || it == '\u200B' }
        if (text.isEmpty()) return
        chars += text.length
        if (chars > MAX_CHARS) throw BookException(say(Say.THIS_BOOK_HAS_TOO_MUCH_TEXT_TO_OPEN))
        if (level > 0 && text.length <= MAX_TITLE) {
            titles += next
            heads += Head(next, level)
        }
        texts += text
    }

    fun image(image: BookImage) {
        images[next] = image
        texts += ""
    }

    /** [toc] 是书里写好的目录，不足两条时改用标题。 */
    fun build(toc: List<Chapter> = emptyList()): ParsedBook {
        val listed = merge(toc.filter { it.paragraph in texts.indices && it.title.isNotBlank() })
        for (c in listed) {
            // 很多书的标题只是一个普通段落，和目录对得上的才放大
            val at = (c.paragraph until minOf(c.paragraph + 3, texts.size)).firstOrNull { texts[it].isNotEmpty() } ?: continue
            if (texts[at].length <= MAX_TITLE && bare(texts[at]).let { it.isNotEmpty() && it in bare(c.title) }) titles += at
        }
        val contents = if (listed.size >= 2) listed else heads.filter { it.level <= 3 }.map { Chapter(it.paragraph, texts[it.paragraph]) }
        return ParsedBook(texts, images, titles, contents.takeIf { it.size >= 2 }.orEmpty())
    }

    /** 按位置排好；「第一卷」和「第一章」指着同一处时合成一条 */
    private fun merge(toc: List<Chapter>): List<Chapter> {
        val out = ArrayList<Chapter>()
        for (c in toc.sortedBy { it.paragraph }) {
            val last = out.lastOrNull()
            val title = c.title.replace(spaces, " ").trim()
            if (last?.paragraph != c.paragraph) out += Chapter(c.paragraph, title)
            else if (title !in last.title) out[out.lastIndex] = Chapter(c.paragraph, "${last.title} $title")
        }
        return out
    }

    private fun bare(s: String) = s.filter { it.isLetterOrDigit() }

    private companion object {
        const val MAX_TITLE = 100
        const val MAX_CHARS = 40_000_000L
        val spaces = Regex("[\\s\\u3000\\u00A0]+")
    }
}
