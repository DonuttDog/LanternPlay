package app.remoteplayer.novel

import app.remoteplayer.text.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/**
 * 读 EPUB 2 和 3：按书里规定的顺序把各个网页的文字和插图接起来，再把目录对应到段落。网页用 jsoup 解析。
 *
 * 没有搬 Legado 的 EpubFile：它把文件名里带 cover 的网页整个换成封面图（discovery.xhtml 也算），
 * 而且一次只取一章，和这里「整本书一段段编号」的做法合不来。
 */
internal class EpubReader(private val zip: BookZip, private val sizer: ImageSizer) {
    private class Item(val path: String, val type: String, val properties: String)

    private val out = BookBuilder()
    /** 「文件#锚点」和「文件」各在第几段 */
    private val anchors = HashMap<String, Int>()

    fun read(): ParsedBook {
        val opf = zip.read("META-INF/container.xml")?.let { xml(it).named("rootfile").firstOrNull()?.attr("full-path") }
            ?.takeIf { it in zip } ?: zip.names.firstOrNull { it.endsWith(".opf", true) } ?: throw BookException(say(Say.THIS_BOOK_HAS_NO_PACKAGE_FILE_AND_CANT))
        val doc = xml(zip.read(opf)!!)
        val items = doc.named("item").associate { it.attr("id") to Item(BookZip.resolve(opf, it.attr("href")), it.attr("media-type"), it.attr("properties")) }
        val nav = items.values.firstOrNull { "nav" in it.properties.split(' ') }
        val spine = doc.named("itemref").mapNotNull { items[it.attr("idref")] }.ifEmpty { items.values.filter { "html" in it.type } }
            .filter { it !== nav && "image" !in it.type }.distinctBy { it.path }
        checkLocked(spine)
        for (item in spine) zip.read(item.path)?.let { page(item.path, it) }

        val ncx = items[doc.named("spine").firstOrNull()?.attr("toc")] ?: items.values.firstOrNull { "ncx" in it.type }
        val toc = nav?.let(::navToc).orEmpty().ifEmpty { ncx?.let(::ncxToc).orEmpty() }
        return out.build(toc)
    }

    /** 字体混淆不影响看书，正文加密了才是打不开 */
    private fun checkLocked(spine: List<Item>) {
        val list = zip.read("META-INF/encryption.xml") ?: return
        val locked = xml(list).named("EncryptedData")
            .filter { data -> data.named("EncryptionMethod").none { it.attr("Algorithm") in FONT_ONLY } }
            .flatMapTo(HashSet()) { data -> data.named("CipherReference").map { BookZip.resolve("", it.attr("URI")) } }
        if (spine.any { it.path in locked }) throw BookException(say(Say.THIS_BOOK_IS_COPY_PROTECTED_AND_CANT_BE))
    }

    private fun navToc(item: Item): List<Chapter> {
        val doc = zip.read(item.path)?.let(::html) ?: return emptyList()
        val navs = doc.named("nav")
        val nav = navs.firstOrNull { "toc" in it.attr("epub:type").split(' ') } ?: navs.firstOrNull() ?: return emptyList()
        return nav.named("a").mapNotNull { chapter(item.path, it.attr("href"), it.text()) }
    }

    private fun ncxToc(item: Item): List<Chapter> {
        val doc = zip.read(item.path)?.let(::xml) ?: return emptyList()
        return doc.named("navPoint").mapNotNull { point ->
            // navPoint 可以套着下一级，只看它自己的
            fun own(name: String) = point.children().firstOrNull { it.tagName().substringAfter(':').equals(name, true) }
            val href = own("content")?.attr("src") ?: return@mapNotNull null
            chapter(item.path, href, own("navLabel")?.text().orEmpty())
        }
    }

    private fun chapter(base: String, href: String, title: String): Chapter? {
        val path = BookZip.resolve(base, href)
        val at = anchors["$path#${href.substringAfter('#', "")}"] ?: anchors[path] ?: return null
        return Chapter(at, title)
    }

    // ---- 一个网页 ----

    private fun xml(bytes: ByteArray): Document = Jsoup.parse(bytes.inputStream(), null, "", Parser.xmlParser())

    /** XHTML 要按 XML 读：按 HTML 读时 `<title/>` 会把后面整页吞掉。写得不规范的才按 HTML 读 */
    private fun html(bytes: ByteArray): Document {
        val head = String(bytes, 0, minOf(bytes.size, 1024), Charsets.ISO_8859_1).replace("\u0000", "")
        return if ("<?xml" in head || "/xhtml" in head) xml(bytes) else Jsoup.parse(bytes.inputStream(), null, "")
    }

    private fun page(path: String, bytes: ByteArray) {
        anchors[path] = out.next
        val page = Page(path)
        NodeTraversor.traverse(page, html(bytes))
        page.flush()
    }

    private inner class Page(private val path: String) : NodeVisitor {
        private val line = StringBuilder()
        /** 同样的文字，保留源码里的换行和行首空白，见 [plainText] */
        private val source = StringBuilder()
        /** 攒着的空白：接着还有字时才写 */
        private var gap = false
        private var broken = false
        private var skipping: Node? = null
        private var level = 0

        override fun head(node: Node, depth: Int) {
            if (skipping != null) return
            if (node is TextNode) return append(node.wholeText, preserve = '\n' in node.wholeText && node.parents { it == "pre" })
            if (node !is Element) return
            val name = node.tagName().substringAfter(':').lowercase()
            if (name in SKIPPED || node.hasAttr("hidden")) { skipping = node; return }
            if (name in BLOCKS) flush()
            if (name in HEADINGS) level = name[1] - '0'
            for (key in listOf("id", "name", "xml:id")) node.attr(key).let { if (it.isNotEmpty()) anchors.putIfAbsent("$path#$it", out.next) }
            when (name) {
                "br" -> if (level > 0) gap = true else flush()
                "td", "th" -> gap = true
                "img" -> image(node.attr("src"), node.attr("alt"))
                "image" -> image(node.attr("xlink:href").ifEmpty { node.attr("href") }, "")
            }
        }

        override fun tail(node: Node, depth: Int) {
            if (node === skipping) { skipping = null; return }
            if (skipping != null || node !is Element) return
            val name = node.tagName().substringAfter(':').lowercase()
            if (name in BLOCKS) flush()
            if (name in HEADINGS) level = 0
        }

        private fun append(text: String, preserve: Boolean) {
            if (!preserve) source.append(text)
            for (c in text) when {
                preserve && c == '\n' -> flush()
                c == '\n' || c == '\r' -> { gap = true; broken = true }
                c == ' ' || c == '\t' || c == '\u000C' -> gap = true
                else -> {
                    // 网页源码里在汉字中间换的行不是空格
                    if (gap && line.isNotEmpty() && !(broken && line.last().code >= 0x2E80 && c.code >= 0x2E80)) line.append(' ')
                    gap = false
                    broken = false
                    line.append(c)
                }
            }
        }

        private fun image(src: String, alt: String) {
            if (src.isEmpty() || src.startsWith("data:")) return
            val at = BookZip.resolve(path, src)
            val (width, height) = runCatching { zip.stream(at)?.use(sizer) }.getOrNull() ?: return
            if (width <= 0 || height <= 0) return
            if (width <= SMALL && height <= SMALL) {
                // 行里的小图：生僻字用它代替的字，注释图标不要
                if (alt.length == 1 && alt != "注") append(alt, false)
                return
            }
            flush()
            out.image(BookImage(at, width, height))
        }

        fun flush() {
            val parts = if (level == 0) plainText(source) else null
            if (parts != null) parts.forEach { out.text(it) } else out.text(line.toString(), level)
            line.setLength(0)
            source.setLength(0)
            gap = false
            broken = false
        }
    }

    /**
     * 有的 EPUB 是拿 TXT 直接转的，几十个自然段连同「第几回」都塞在一个 `<p>` 里，只靠换行和行首的两个全角空格区分。
     * 认出这种写法时按段拆开；普通的网页返回 null，里面的换行只是源码排版。
     */
    private fun plainText(source: CharSequence): List<String>? {
        val lines = source.trim('\n', '\r', ' ', '\t').split('\n').map { it.trimEnd() }
        // 正则在安卓上每次都要进系统底层，先看有没有「第」字开头
        fun head(line: String) = line.firstOrNull { it != ' ' && it != '　' && it != '\t' } == '第' && headLine.matches(line)
        // 一整行都是横线、星号
        fun rule(line: String) = line.length >= 3 && line.none { it.isLetterOrDigit() || it.isWhitespace() }
        if (lines.drop(1).none { it.startsWith("　　") || head(it) || rule(it) }) return null
        val full = lines.maxOf { it.length }.coerceAtMost(60)
        val out = ArrayList<StringBuilder>()
        var alone = true
        for (text in lines) {
            if (text.isBlank()) { alone = true; continue }
            val single = head(text) || rule(text)
            if (alone || single || text.startsWith("　　")) out += StringBuilder(text)
            else {
                val last = out.last()
                if (last.last().code < 0x2E80 && text.trimStart().first().code < 0x2E80) last.append(' ')
                last.append(text.trimStart())
            }
            // 离行尾还远就停在句末，这一段到此为止
            alone = single || text.length < full * 0.6 && text.last() in "。．！？”」』"
        }
        return out.map { it.toString() }
    }

    private fun Node.parents(match: (String) -> Boolean): Boolean {
        var p = parent()
        while (p != null) {
            if (match(p.nodeName().lowercase())) return true
            p = p.parent()
        }
        return false
    }

    private companion object {
        val FONT_ONLY = setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")
        val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
        /** 注音（rt、rp）也不要，不然会插在字中间 */
        val SKIPPED = setOf("head", "script", "style", "rt", "rp", "template", "audio", "video", "math")
        val BLOCKS = HEADINGS + setOf(
            "body", "p", "div", "section", "article", "aside", "header", "footer", "main", "nav", "blockquote", "pre", "ul", "ol", "li",
            "dl", "dt", "dd", "table", "tr", "caption", "figure", "figcaption", "hr", "center", "address", "form", "fieldset", "details", "summary",
        )
        /** 单独一行的章节标题；「第四回中既将……」是折行后碰巧落在行首的正文 */
        val headLine = Regex("[\\s　]*第[〇○零一二三四五六七八九十百千两兩0-9０-９]{1,9}[章回节節话話卷部集折](?:[\\s　:：].{0,45})?")
        /** 宽高都不超过这么多像素的图不当插图 */
        const val SMALL = 64
    }
}
