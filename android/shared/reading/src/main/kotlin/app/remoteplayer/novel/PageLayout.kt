package app.remoteplayer.novel

/** 量字宽。安卓上用 Paint，测试里用固定宽度。 */
interface GlyphMeasurer {
    fun width(cluster: String): Float
    val lineHeight: Float
    val baseline: Float
}

data class PageStyle(
    val widthPx: Float,
    val heightPx: Float,
    /** 行高的倍数 */
    val lineSpacing: Float = 1.5f,
    val paragraphSpacingPx: Float = 0f,
    val letterSpacingPx: Float = 0f,
    val indentChars: Int = 2,
    val justify: Boolean = true,
    val titleSpacingPx: Float = 0f,
    /** 插图的一个像素画成几个屏幕像素 */
    val imageScale: Float = 1f,
)

/** [text] 是显示出来的文字，[origin] 把它的位置换算回原文；没有替换时为 null。[image] 不为 null 时这一段是插图。 */
class LayoutParagraph(val index: Int, val text: String, val title: Boolean = false, val origin: IntArray? = null, val image: BookImage? = null) {
    fun originOf(offset: Int): Int = origin?.let { it[offset.coerceIn(0, it.lastIndex)] } ?: offset
}

/** 位置一律指原文：第几段、段内第几个字符。 */
data class TextSpot(val paragraph: Int, val offset: Int) : Comparable<TextSpot> {
    override fun compareTo(other: TextSpot) = compareValuesBy(this, other, { it.paragraph }, { it.offset })
}

class PageLine(
    val start: TextSpot,
    val title: Boolean,
    val clusters: List<String>,
    /** 每个字的左边缘，相对版心左侧 */
    val x: FloatArray,
    /** 每个字在原文段落里的位置，最后多一个行末 */
    val offsets: IntArray,
    val right: Float,
    val top: Float,
    val bottom: Float,
    val baseline: Float,
    /** 插图占一行，画在 x[0]、[right]、[top]、[bottom] 围成的框里 */
    val image: BookImage? = null,
) {
    /** 原文里 [from] 到 [until] 的字在这一行占的左右边缘；这一行没有时返回 null */
    fun span(from: Int, until: Int): Pair<Float, Float>? {
        // 替换出来的几个字都指着原文同一处，起点等于终点，所以还要看起点
        val hit = clusters.indices.filter { offsets[it] < until && (offsets[it + 1] > from || offsets[it] >= from) }
        return if (hit.isEmpty()) null else x[hit.first()] to x.getOrElse(hit.last() + 1) { right }
    }
}

class BookPage(val lines: List<PageLine>) {
    val start: TextSpot get() = lines.first().start
}

/**
 * 把一节文字排成页。行怎么断交给 [ChineseLineBreaker]；落位、收紧、两端对齐和分页的算法取自
 * Legado with MD3 的 ReaderPaginator（提交 b63553c，GPL-3.0），去掉了图片、注音、配音、气泡等用不到的部分。
 *
 * 与上游不同的地方：汉字宽度单独量，不拿段落的第一个字代替；成对的「……」「——」当成一个字，不会被拆到两行。
 */
object PageLayout {
    fun layout(
        paragraphs: List<LayoutParagraph>,
        style: PageStyle,
        body: GlyphMeasurer,
        title: GlyphMeasurer = body,
    ): List<BookPage> {
        val pages = mutableListOf<BookPage>()
        var lines = mutableListOf<PageLine>()
        var y = 0f
        for ((order, paragraph) in paragraphs.withIndex()) {
            val measurer = if (paragraph.title) title else body
            if (paragraph.image != null) {
                val line = place(paragraph.index, paragraph.image, style)
                if (lines.isNotEmpty() && y + line.bottom > style.heightPx) {
                    pages += BookPage(lines)
                    lines = mutableListOf()
                    y = 0f
                }
                lines += PageLine(line.start, false, line.clusters, line.x, line.offsets, line.right, y, y + line.bottom, y, paragraph.image)
                y += line.bottom + maxOf(style.paragraphSpacingPx, body.lineHeight / 2)
                continue
            }
            val broken = breakParagraph(paragraph, style, measurer)
            if (broken.isEmpty()) continue
            for (line in broken) {
                if (lines.isNotEmpty() && y + measurer.lineHeight > style.heightPx) {
                    pages += BookPage(lines)
                    lines = mutableListOf()
                    y = 0f
                }
                lines += PageLine(line.start, paragraph.title, line.clusters, line.x, line.offsets, line.right, y, y + measurer.lineHeight, y + measurer.baseline)
                y += measurer.lineHeight * style.lineSpacing
            }
            val nextIsTitle = paragraphs.getOrNull(order + 1)?.title == true
            y += if (paragraph.title && !nextIsTitle) style.titleSpacingPx else style.paragraphSpacingPx
        }
        if (lines.isNotEmpty()) pages += BookPage(lines)
        return pages
    }

    /** 插图居中，放不下就按比例缩小 */
    private fun place(index: Int, image: BookImage, style: PageStyle): PageLine {
        val scale = minOf(style.imageScale, style.widthPx / image.width, style.heightPx / image.height)
        val width = image.width * scale
        val left = (style.widthPx - width) / 2
        return PageLine(TextSpot(index, 0), false, listOf(""), floatArrayOf(left), intArrayOf(0, 1), left + width, 0f, image.height * scale, 0f, image)
    }

    /** 包含 [spot] 的那一页。 */
    fun pageOf(pages: List<BookPage>, spot: TextSpot): Int {
        val at = pages.binarySearch { it.start.compareTo(spot) }
        return (if (at >= 0) at else -at - 2).coerceIn(0, maxOf(0, pages.lastIndex))
    }

    private class Broken(val start: TextSpot, val clusters: List<String>, val x: FloatArray, val offsets: IntArray, val right: Float)

    private fun breakParagraph(paragraph: LayoutParagraph, style: PageStyle, measurer: GlyphMeasurer): List<Broken> {
        val text = paragraph.text
        var from = 0
        var until = text.length
        while (from < until && isBlank(text[from])) from++
        while (until > from && isBlank(text[until - 1])) until--
        if (from == until) return emptyList()

        val clusters = clusters(text, from, until)
        val offsets = IntArray(clusters.size + 1)
        offsets[0] = from
        clusters.forEachIndexed { i, c -> offsets[i + 1] = offsets[i] + c.length }

        val spacing = style.letterSpacingPx
        val ideograph = measurer.width("中")
        val widths = FloatArray(clusters.size) { measurer.width(clusters[it]) }
        // 屏幕再窄也至少留一个字宽，否则断行没有意义
        val full = maxOf(style.widthPx, ideograph)
        val indent = if (paragraph.title) 0f
        else ((ideograph + spacing) * style.indentChars).coerceIn(0f, maxOf(0f, full - ideograph))
        val broken = ChineseLineBreaker(
            clusters = clusters,
            widthsPx = FloatArray(clusters.size) { widths[it] + spacing },
            indentCharacters = 0,
            widthPx = full.toInt(),
            ideographWidthPx = ideograph + spacing,
            letterSpacingPx = spacing,
            firstLineWidthPx = (full - indent).toInt(),
        ).lineClusterStarts
        val starts = splitOverfull(broken, widths, clusters, spacing, full, indent, ideograph)

        return (0 until starts.lastIndex).filter { starts[it] < starts[it + 1] }.map { line ->
            val a = starts[line]
            val b = starts[line + 1]
            val left = if (line == 0) indent else 0f
            var visible = b
            while (visible > a + 1 && ChineseLineBreaker.isWordSpace(clusters[visible - 1])) visible--
            var width = spacing * (visible - a - 1)
            for (i in a until visible) width += widths[i]
            val slack = full - left - width
            // 悬挂的标点会让这一行超宽，任何一行都要收回来；放宽只用于两端对齐，段落末行除外
            val last = line == starts.lastIndex - 1
            val gap = if (visible - a > 1 && (slack < 0 || style.justify && !paragraph.title && !last)) slack / (visible - a - 1) else 0f
            val x = FloatArray(visible - a)
            var at = left
            for (i in a until visible) {
                x[i - a] = at
                at += widths[i] + spacing + gap
            }
            Broken(
                TextSpot(paragraph.index, paragraph.originOf(offsets[a])),
                clusters.subList(a, visible).toList(), x,
                IntArray(visible - a + 1) { paragraph.originOf(offsets[a + it]) },
                x.last() + widths[visible - 1],
            )
        }
    }

    /**
     * 断行会让标点悬挂在行尾，再靠缩小字距收回来。一行只有几个字时要缩得太多，字会叠在一起，
     * 这时宁可让标点到下一行行首。
     */
    private fun splitOverfull(
        starts: IntArray, widths: FloatArray, clusters: List<String>,
        spacing: Float, full: Float, indent: Float, ideograph: Float,
    ): IntArray {
        val out = mutableListOf(0)
        for (line in 0 until starts.lastIndex) {
            var from = starts[line]
            val until = starts[line + 1]
            while (from < until) {
                val room = full - if (from == 0) indent else 0f
                var visible = until
                while (visible > from + 1 && ChineseLineBreaker.isWordSpace(clusters[visible - 1])) visible--
                var width = -spacing
                var fits = from
                for (i in from until visible) {
                    width += widths[i] + spacing
                    if (width <= room) fits = i + 1
                }
                val gaps = visible - from - 1
                val tooTight = gaps > 0 && (width - room) / gaps > ideograph * MAX_SQUEEZE
                from = if (tooTight) maxOf(fits, from + 1) else until
                out += from
            }
        }
        return out.toIntArray()
    }

    /** 每个字距最多缩掉多少个字宽 */
    private const val MAX_SQUEEZE = 0.25f

    private fun isBlank(c: Char) = c.isWhitespace() || Character.isSpaceChar(c) || c.isISOControl() || c == '\uFEFF'

    /** 切成不能拆开的字：代理对、组合符号、连写表情，还有成对的省略号和破折号。 */
    internal fun clusters(text: String, from: Int = 0, until: Int = text.length): List<String> {
        val out = ArrayList<String>(until - from)
        var i = from
        while (i < until) {
            val c = text[i]
            if ((c == '…' || c == '—') && i + 1 < until && text[i + 1] == c) {
                out += if (c == '…') "……" else "——"
                i += 2
                continue
            }
            var end = i + Character.charCount(text.codePointAt(i)).coerceAtMost(until - i)
            while (end < until) {
                val cp = text.codePointAt(end)
                val joined = text[end - 1] == '\u200D'
                val type = Character.getType(cp)
                val attaches = type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() ||
                    type == Character.COMBINING_SPACING_MARK.toInt() || cp == 0x200D || cp in 0x1F3FB..0x1F3FF
                if (!joined && !attaches) break
                end = (end + Character.charCount(cp)).coerceAtMost(until)
            }
            out += if (end - i == 1) single(c) else text.substring(i, end)
            i = end
        }
        return out
    }

    private fun single(c: Char): String = c.toString()
}
