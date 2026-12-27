package app.remoteplayer.novel

import app.remoteplayer.text.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/**
 * 读 DOCX 的正文、标题、自动编号、脚注和插图。正文边读边取，不在内存里搭整棵树，几百万字的文档也不会撑爆。
 *
 * 哪些元素该要、哪些该跳过，对照了 mammoth（BSD-2）。没有直接用它：它设的 XML 解析选项安卓不支持，
 * 自动编号的「第一章」也读不出来。
 */
internal class DocxReader(private val zip: BookZip, private val sizer: ImageSizer) {
    private class Style(val name: String, val parent: String?, val outline: Int?, val num: String?, val level: Int?)
    private class Level(val start: Int, val format: String, val text: String, val style: String?)

    private val out = BookBuilder()
    private var styles = emptyMap<String, Style>()
    private var levels = emptyMap<String, Map<Int, Level>>()
    /** 编号写到几了：编号的 ID → 各级的数 */
    private val counters = HashMap<String, IntArray>()
    private var notes = emptyMap<String, String>()
    private var links = emptyMap<String, String>()

    fun read(): ParsedBook {
        val main = rels("").values.firstOrNull { it.first.endsWith("/officeDocument") }?.second?.takeIf { it in zip } ?: "word/document.xml"
        val rels = rels(main)
        fun part(type: String) = rels.values.firstOrNull { it.first.endsWith("/$type") }?.second
        links = rels.filterValues { it.first.endsWith("/image") }.mapValues { it.value.second }
        part("styles")?.let(::xml)?.let(::readStyles)
        part("numbering")?.let(::xml)?.let(::readNumbering)
        val found = HashMap<String, String>()
        for (type in listOf("footnotes", "endnotes")) part(type)?.let { path ->
            parse(path, Body({ text, _ -> text.replace('\n', ' ') }) { id, text -> found["$type:$id"] = text })
        }
        notes = found
        if (!parse(main, Body(::paragraph))) throw BookException(say(Say.THIS_DOCX_HAS_NO_MAIN_TEXT))
        return out.build()
    }

    // ---- 样式、编号、引用 ----

    private fun xml(path: String): Document? = zip.read(path)?.let { Jsoup.parse(it.inputStream(), null, "", Parser.xmlParser()) }

    /** 引用的 ID → 类型和它指的文件 */
    private fun rels(path: String): Map<String, Pair<String, String>> {
        val at = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } + "_rels/" + path.substringAfterLast('/') + ".rels"
        return xml(at)?.named("Relationship").orEmpty().filter { !it.attr("TargetMode").equals("External", true) }
            .associate { it.attr("Id") to (it.attr("Type") to BookZip.resolve(path, it.attr("Target"))) }
    }

    private fun Element.child(name: String): Element? = children().firstOrNull { it.tagName().substringAfter(':') == name }
    private fun Element.value(name: String): String? = child(name)?.attr("w:val")?.ifEmpty { null }

    private fun readStyles(doc: Document) {
        styles = doc.named("style").filter { it.attr("w:type") == "paragraph" }.associate { s ->
            val p = s.child("pPr")
            val num = p?.child("numPr")
            s.attr("w:styleId") to Style(
                s.value("name").orEmpty(), s.value("basedOn"), p?.value("outlineLvl")?.toIntOrNull(), num?.value("numId"), num?.value("ilvl")?.toIntOrNull(),
            )
        }
    }

    private fun readNumbering(doc: Document) {
        val shapes = doc.named("abstractNum").associate { a ->
            a.attr("w:abstractNumId") to a.children().filter { it.tagName().substringAfter(':') == "lvl" }.associate { l ->
                (l.attr("w:ilvl").toIntOrNull() ?: 0) to
                    Level(l.value("start")?.toIntOrNull() ?: 1, l.value("numFmt").orEmpty(), l.value("lvlText").orEmpty(), l.value("pStyle"))
            }
        }
        levels = doc.named("num").mapNotNull { n -> shapes[n.value("abstractNumId")]?.let { n.attr("w:numId") to it } }.toMap()
    }

    /** 从这个样式往上找，第一个说了的为准 */
    private fun <T> inherited(style: String?, get: (Style) -> T?): T? {
        var id = style
        repeat(20) {
            val s = styles[id ?: return null] ?: return null
            get(s)?.let { return it }
            id = s.parent
        }
        return null
    }

    /** 自动编号显示出来的样子，例如「第一章」；没有编号或只是个圆点时为空 */
    private fun number(p: Properties): String {
        val id = p.num ?: inherited(p.style) { it.num } ?: return ""
        val all = levels[id] ?: return ""
        val at = (p.level ?: inherited(p.style) { it.level } ?: all.entries.firstOrNull { it.value.style != null && it.value.style == p.style }?.key ?: 0).coerceIn(0, 8)
        val level = all[at] ?: return ""
        val now = counters.getOrPut(id) { IntArray(9) { (all[it]?.start ?: 1) - 1 } }
        now[at]++
        for (i in at + 1..8) now[i] = (all[i]?.start ?: 1) - 1
        if (level.format == "bullet" || level.format == "none") return ""
        return placeholder.replace(level.text) { m ->
            val i = m.groupValues[1].toInt() - 1
            count(maxOf(now[i], all[i]?.start ?: 1), all[i]?.format.orEmpty())
        }
    }

    private fun count(n: Int, format: String): String = when {
        listOf("chinese", "japaneseCounting", "taiwaneseCounting", "ideographDigital").any(format::startsWith) -> chinese(n)
        format == "upperLetter" && n in 1..26 -> ('A' + n - 1).toString()
        format == "lowerLetter" && n in 1..26 -> ('a' + n - 1).toString()
        format == "upperRoman" -> roman(n)
        format == "lowerRoman" -> roman(n).lowercase()
        else -> n.toString()
    }

    private fun paragraph(text: String, p: Properties): String {
        val name = inherited(p.style) { it.name.lowercase().ifEmpty { null } }.orEmpty()
        // Word 自己生成的目录，App 里另外有目录
        if (name.startsWith("toc ")) return ""
        val heading = inherited(p.style) { heading.matchEntire(it.name.lowercase())?.groupValues?.get(1)?.toInt() }
        val outline = p.outline ?: inherited(p.style) { it.outline }
        val level = when {
            outline != null -> if (outline < 9) outline + 1 else 0
            heading != null -> heading
            name == "title" -> 9
            else -> 0
        }
        val whole = listOf(number(p), text).filter { it.isNotEmpty() }.joinToString(" ")
        // 手动换的行：标题里的接成一行，正文里的各算一段
        if (level > 0) out.text(whole.replace('\n', ' '), level) else whole.split('\n').forEach { out.text(it) }
        return ""
    }

    // ---- 正文 ----

    private class Properties {
        var style: String? = null
        var outline: Int? = null
        var num: String? = null
        var level: Int? = null
        /** 段落结尾被删掉了（修订），下一段要接上来 */
        var merged = false
        val text = StringBuilder()
        val notes = ArrayList<String>()
        var first = true
    }

    private fun parse(path: String, body: Body): Boolean {
        val input = zip.stream(path) ?: return false
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        input.use { factory.newSAXParser().parse(it, body) }
        return true
    }

    /** [onParagraph] 收到每一段文字；读脚注时 [onNote] 收到每一条 */
    private inner class Body(
        private val onParagraph: (String, Properties) -> String,
        private val onNote: ((id: String, text: String) -> Unit)? = null,
    ) : DefaultHandler() {
        /** 文本框里的段落套在别的段落里 */
        private val open = ArrayDeque<Properties>()
        private var carried: Properties? = null
        private var skip = 0
        private var inText = false
        private var hidden = false
        private var inProperties = 0
        private var noteId = ""
        private val note = StringBuilder()

        /** 不去读文件外面的东西 */
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        private fun Attributes.named(name: String): String? = (0 until length).firstOrNull { getLocalName(it) == name }?.let(::getValue)
        private fun Attributes.on() = named("val").let { it != "0" && it != "false" && it != "off" }

        override fun startElement(uri: String, name: String, qName: String, a: Attributes) {
            if (skip > 0 || name == "Fallback") { skip++; return }
            if ("wordprocessingml" !in uri) {
                when (name) {
                    "blip" -> image(a.named("embed"))
                    "imagedata" -> image(a.named("id"))
                }
                return
            }
            val p = open.lastOrNull()
            if (inProperties > 0) {
                inProperties++
                when (name) {
                    "pStyle" -> p?.style = a.named("val")
                    "outlineLvl" -> p?.outline = a.named("val")?.toIntOrNull()
                    "numId" -> p?.num = a.named("val")
                    "ilvl" -> p?.level = a.named("val")?.toIntOrNull()
                    "del" -> p?.merged = true
                    // 改格式之前的样子
                    "pPrChange", "rPrChange" -> { inProperties--; skip = 1 }
                }
                return
            }
            when (name) {
                "p" -> open += carried ?: Properties()
                "pPr" -> if (p != null) inProperties = 1
                "del", "moveFrom", "rPrChange", "sectPr", "tblPr", "trPr", "tcPr" -> skip = 1
                "r" -> hidden = false
                "vanish" -> hidden = a.on()
                "t" -> inText = true
                "tab" -> if (p != null && p.text.isNotEmpty()) p.text.append(' ')
                "noBreakHyphen" -> p?.text?.append('-')
                "cr" -> p?.text?.append('\n')
                "br" -> if (a.named("type").let { it == null || it == "textWrapping" }) p?.text?.append('\n')
                "footnoteReference", "endnoteReference" -> if (p != null) notes[name.removeSuffix("Reference") + "s:" + a.named("id")]?.let {
                    p.notes += it
                    p.text.append("〔注").append(p.notes.size).append('〕')
                }
                "footnote", "endnote" -> { noteId = a.named("id").orEmpty(); note.setLength(0) }
            }
            if (name == "p") carried = null
        }

        override fun endElement(uri: String, name: String, qName: String) {
            if (skip > 0) { skip--; return }
            if (inProperties > 0) { inProperties--; return }
            if ("wordprocessingml" !in uri) return
            when (name) {
                "t" -> inText = false
                "r" -> hidden = false
                "p" -> {
                    val p = open.removeLastOrNull() ?: return
                    if (p.merged) { p.merged = false; carried = p; return }
                    flush(p)
                    p.notes.forEachIndexed { i, text -> out.text("〔注${i + 1}〕$text") }
                }
                "footnote", "endnote" -> onNote?.invoke(noteId, note.toString())
                "body" -> carried?.let(::flush)
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inText && !hidden && skip == 0) open.lastOrNull()?.text?.append(ch, start, length)
        }

        private fun flush(p: Properties?) {
            if (p == null || p.text.isBlank()) return
            // 一段中间有插图，后面的不再重复编号
            val style = if (p.first) p else Properties().also { it.style = p.style; it.outline = p.outline; it.num = "" }
            p.first = false
            val text = onParagraph(p.text.toString(), style)
            if (onNote != null) note.append(text)
            p.text.setLength(0)
        }

        private fun image(id: String?) {
            if (onNote != null) return
            val path = links[id ?: return] ?: return
            val (width, height) = runCatching { zip.stream(path)?.use(sizer) }.getOrNull() ?: return
            if (width <= 0 || height <= 0) return
            flush(open.lastOrNull())
            out.image(BookImage(path, width, height))
        }
    }

    companion object {
        private val heading = Regex("(?:heading|标题) ?([1-9])")
        private val placeholder = Regex("%([1-9])")

        /** 1 到 9999 的中文数字：十二、一百零五、两千写作二千 */
        internal fun chinese(n: Int): String {
            if (n !in 1..9999) return n.toString()
            val out = StringBuilder()
            var zero = false
            for ((unit, name) in listOf(1000 to "千", 100 to "百", 10 to "十", 1 to "")) {
                val d = n / unit % 10
                if (d == 0) { zero = out.isNotEmpty(); continue }
                if (zero) out.append('零')
                zero = false
                if (!(unit == 10 && d == 1 && out.isEmpty())) out.append("零一二三四五六七八九"[d])
                out.append(name)
            }
            return out.toString()
        }

        internal fun roman(n: Int): String {
            if (n !in 1..3999) return n.toString()
            val out = StringBuilder()
            var left = n
            for ((v, s) in listOf(1000 to "M", 900 to "CM", 500 to "D", 400 to "CD", 100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I"))
                while (left >= v) { out.append(s); left -= v }
            return out.toString()
        }
    }
}
