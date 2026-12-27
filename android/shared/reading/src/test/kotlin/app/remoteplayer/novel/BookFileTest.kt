package app.remoteplayer.novel

import app.remoteplayer.ChineseTexts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

/** EPUB 和 DOCX。书都在测试里现做，文字是自己造的。 */
class BookFileTest {
    init { ChineseTexts.use() }

    @get:Rule val folder = TemporaryFolder()

    private val sizer: ImageSizer = { input: InputStream -> ImageIO.read(input)?.let { it.width to it.height } }

    private fun png(width: Int, height: Int) = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()

    private fun zip(vararg files: Pair<String, Any>): File = folder.newFile().also { f ->
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, body) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(if (body is ByteArray) body else body.toString().toByteArray())
                z.closeEntry()
            }
        }
    }

    private fun texts(book: Book) = (0 until book.size).map { i -> book.image(i)?.let { "[${it.path} ${it.width}x${it.height}]" } ?: book[i] }
    private fun titles(book: Book) = (0 until book.size).filter(book::isTitle).map(book::get)
    private fun <T> open(file: File, block: (BookFile) -> T): T = BookFile.open(file, sizer).use(block)

    // ---- EPUB ----

    private val container = "META-INF/container.xml" to
        """<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""

    private fun opf(items: String, spine: String, attrs: String = "") = "OEBPS/content.opf" to
        """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf"><manifest>$items</manifest><spine $attrs>$spine</spine></package>"""

    private fun xhtml(body: String) = """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title/><style>p{}</style></head><body>$body</body></html>"""

    private val chapters = """<item id="a" href="Text/%E4%B8%80.xhtml" media-type="application/xhtml+xml"/><item id="b" href="Text/discovery.xhtml" media-type="application/xhtml+xml"/>"""

    @Test fun `EPUB2 的正文、目录和插图`() {
        val file = zip(
            container,
            opf("""$chapters<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""", """<itemref idref="a"/><itemref idref="b"/>""", """toc="ncx""""),
            "OEBPS/toc.ncx" to """<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><navMap>
                <navPoint><navLabel><text>第一卷</text></navLabel><content src="Text/一.xhtml"/>
                  <navPoint><navLabel><text>第一章 雨夜</text></navLabel><content src="Text/一.xhtml#c1"/></navPoint>
                  <navPoint><navLabel><text>第二章 天晴</text></navLabel><content src="Text/一.xhtml#c2"/></navPoint></navPoint>
                <navPoint><navLabel><text>第三章 发现</text></navLabel><content src="Text/discovery.xhtml"/></navPoint></navMap></ncx>""",
            "OEBPS/Text/一.xhtml" to xhtml(
                """<h2 id="c1">第一章<br/>雨夜</h2>
                <p>　　外面下着
                雨，<ruby>灯<rt>deng</rt></ruby>还亮着。&nbsp;</p><p/><p>他说：<br/>“走吧。”<img src="../Images/zhu.png" alt="注"/></p>
                <p class="t" id="c2">第二章　天晴</p><p>two
                words &amp; more</p><div><img src="../Images/big.png"/></div>""",
            ),
            "OEBPS/Text/discovery.xhtml" to xhtml("""<p>第三章 发现</p><p>文件名里带着 cover，正文也要在。</p><svg xmlns:xlink="http://www.w3.org/1999/xlink"><image xlink:href="../images/BIG.png"/></svg>"""),
            "OEBPS/Images/big.png" to png(300, 200),
            "OEBPS/Images/zhu.png" to png(16, 16),
        )
        open(file) { f ->
            val book = f.book
            assertEquals(
                listOf(
                    "第一章 雨夜", "外面下着雨，灯还亮着。", "他说：", "“走吧。”", "第二章　天晴", "two words & more", "[OEBPS/Images/big.png 300x200]",
                    "第三章 发现", "文件名里带着 cover，正文也要在。", "[OEBPS/images/BIG.png 300x200]",
                ),
                texts(book),
            )
            assertEquals(listOf(Chapter(0, "第一卷 第一章 雨夜"), Chapter(4, "第二章 天晴"), Chapter(7, "第三章 发现")), book.contents)
            assertEquals(listOf("第一章 雨夜", "第二章　天晴", "第三章 发现"), titles(book))
            assertArrayEquals(png(300, 200), f.image("OEBPS/images/BIG.png"))
            assertNull(f.image("OEBPS/没有.png"))
        }
    }

    @Test fun `EPUB3 用 nav 当目录，它自己不算正文`() {
        val file = zip(
            container,
            opf("""$chapters<item id="n" properties="nav" href="nav.xhtml" media-type="application/xhtml+xml"/>""", """<itemref idref="n"/><itemref idref="a"/><itemref idref="b"/>"""),
            "OEBPS/nav.xhtml" to xhtml("""<nav epub:type="landmarks"><a href="Text/一.xhtml">封面</a></nav><nav epub:type="toc"><ol><li><a href="Text/一.xhtml">开始</a></li><li><a href="Text/discovery.xhtml#x">后来</a></li></ol></nav>"""),
            "OEBPS/Text/一.xhtml" to xhtml("<p>甲</p>"),
            "OEBPS/Text/discovery.xhtml" to xhtml("""<p>乙</p><p><a id="x"/>丙</p>"""),
        )
        open(file) {
            assertEquals(listOf("甲", "乙", "丙"), texts(it.book))
            assertEquals(listOf(Chapter(0, "开始"), Chapter(2, "后来")), it.book.contents)
        }
    }

    @Test fun `没有目录时用标题，写得不规范的网页也能读`() {
        val file = zip(
            container, opf(chapters, """<itemref idref="a"/><itemref idref="b"/>"""),
            "OEBPS/Text/一.xhtml" to "<html><body><h1>上</h1><p>没关的段<p>下一段<br>又一行</body></html>",
            "OEBPS/Text/discovery.xhtml" to "<html><meta charset=gbk><body><h1>下</h1>中文</body></html>".toByteArray(charset("GBK")),
        )
        open(file) {
            assertEquals(listOf("上", "没关的段", "下一段", "又一行", "下", "中文"), texts(it.book))
            assertEquals(listOf("上", "下"), it.book.contents.map { c -> c.title })
        }
    }

    /** 古登堡的红楼梦就是这样 */
    @Test fun `整段 TXT 塞在一个 p 里的，按段拆开`() {
        val file = zip(
            container, opf(chapters, """<itemref idref="a"/><itemref idref="b"/>"""),
            "OEBPS/Text/一.xhtml" to xhtml(
                "<p>他們正說著話，忽然聽見門\n外有人來了。且聽下回\n分解．\n第二回　 雨夜來客　燈下長談\n————————\n話說那人進了門，也不坐下，\n開口便問。\n　　眾人都不作聲，看著他把\n傘收好。</p><p>第五回\n————————\n夢遊仙境　初聽新曲</p><p>第七回　送花\n————————</p><p>說完就走，大家送到門口。\n此事不提，第三回中\n再表。\n第三回</p>",
            ),
            "OEBPS/Text/discovery.xhtml" to xhtml("<p>普通的網頁\n  源碼裡換行，\n  不分段。</p>"),
        )
        open(file) {
            assertEquals(
                listOf(
                    "他們正說著話，忽然聽見門外有人來了。且聽下回分解．", "第二回　 雨夜來客　燈下長談", "————————", "話說那人進了門，也不坐下，開口便問。",
                    "眾人都不作聲，看著他把傘收好。", "第五回", "————————", "夢遊仙境　初聽新曲", "第七回　送花", "————————", "說完就走，大家送到門口。此事不提，第三回中再表。", "第三回", "普通的網頁源碼裡換行，不分段。",
                ),
                texts(it.book),
            )
        }
    }

    @Test fun `自带的目录粗得离谱时，听章节规则的`() {
        val long = "這一段是正文，寫得長一些才不會被當成兩個挨得太近的標題。".repeat(200)
        fun book(n: Int) = zip(
            container, opf(chapters, """<itemref idref="a"/><itemref idref="b"/>"""),
            "OEBPS/Text/一.xhtml" to xhtml("<h1>書名</h1>" + (1..n).joinToString("") { "<p>第${it}回：名字</p><p>$long</p>" }),
            "OEBPS/Text/discovery.xhtml" to xhtml("<h1>版權頁</h1><p>完</p>"),
        )
        open(book(40)) {
            assertEquals(2, it.book.contents.size)
            assertEquals(40, TocRules.auto(it.book).chapters.size)
        }
        // 不算长的书，目录是什么就是什么
        open(book(5)) { assertEquals(listOf("書名", "版權頁"), TocRules.auto(it.book).chapters.map { c -> c.title }) }
    }

    private fun message(file: File) = try { open(file) { fail("应该打不开") }; "" } catch (e: BookException) { e.message!! }

    @Test fun `打不开的说清楚原因`() {
        fun locked(algorithm: String) = zip(
            container, opf(chapters, """<itemref idref="a"/>"""), "OEBPS/Text/一.xhtml" to xhtml("<p>甲</p>"),
            "META-INF/encryption.xml" to """<encryption><enc:EncryptedData xmlns:enc="e"><enc:EncryptionMethod Algorithm="$algorithm"/><enc:CipherData><enc:CipherReference URI="OEBPS/Text/一.xhtml"/></enc:CipherData></enc:EncryptedData></encryption>""",
        )
        assertTrue("加密" in message(locked("http://www.w3.org/2001/04/xmlenc#aes128-cbc")))
        assertEquals(1, open(locked("http://www.idpf.org/2008/embedding")) { it.book.size })
        assertTrue("老式 DOC" in message(folder.newFile().apply { writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0)) }))
        assertTrue("坏了" in message(folder.newFile().apply { writeText("PK 不是压缩包") }))
        assertTrue("坏了" in message(folder.newFile()))
        assertTrue("没有找到" in message(zip("a.txt" to "x")))
        assertTrue("没有文字" in message(zip(container, opf(chapters, """<itemref idref="a"/>"""), "OEBPS/Text/一.xhtml" to xhtml(""))))
    }

    @Test fun `链接的写法`() {
        assertEquals("a/c.html", BookZip.resolve("a/b.html", "c.html#x"))
        assertEquals("c 1+.html", BookZip.resolve("a/b.html", "../c%201+.html"))
        assertEquals("a/b.html", BookZip.resolve("a/b.html", "#x"))
        assertEquals("c%zz", BookZip.resolve("a/b.html", "/c%zz"))
        assertEquals("c", BookZip.resolve("a", "../../c"))
    }

    // ---- DOCX ----

    private fun docx(body: String, vararg more: Pair<String, Any>) = zip(
        "[Content_Types].xml" to "<Types/>",
        "_rels/.rels" to """<Relationships><Relationship Id="r" Type="http://x/officeDocument" Target="word/document.xml"/></Relationships>""",
        "word/_rels/document.xml.rels" to """<Relationships><Relationship Id="s" Type="http://x/styles" Target="styles.xml"/><Relationship Id="n" Type="http://x/numbering" Target="numbering.xml"/>
            <Relationship Id="f" Type="http://x/footnotes" Target="footnotes.xml"/><Relationship Id="i" Type="http://x/image" Target="media/1.png"/>
            <Relationship Id="o" Type="http://x/image" TargetMode="External" Target="http://example.com/1.png"/></Relationships>""",
        "word/document.xml" to word("document", "<w:body>$body</w:body>"),
        "word/styles.xml" to word(
            "styles",
            """<w:style w:type="paragraph" w:styleId="1"><w:name w:val="heading 1"/><w:pPr><w:numPr><w:numId w:val="7"/></w:numPr></w:pPr></w:style>
            <w:style w:type="paragraph" w:styleId="mine"><w:name w:val="我的标题"/><w:basedOn w:val="1"/></w:style>
            <w:style w:type="paragraph" w:styleId="11"><w:name w:val="toc 1"/></w:style>""",
        ),
        "word/numbering.xml" to word(
            "numbering",
            """<w:abstractNum w:abstractNumId="3"><w:lvl w:ilvl="0"><w:start w:val="9"/><w:numFmt w:val="chineseCountingThousand"/><w:lvlText w:val="第%1章"/></w:lvl></w:abstractNum>
            <w:num w:numId="7"><w:abstractNumId w:val="3"/></w:num>""",
        ),
        "word/footnotes.xml" to word("footnotes", """<w:footnote w:id="2"><w:p><w:r><w:t>一条注释</w:t></w:r></w:p></w:footnote>"""),
        "word/media/1.png" to png(120, 90),
        *more,
    )

    private fun word(root: String, body: String) =
        """<?xml version="1.0"?><w:$root xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:a="http://a" xmlns:r="http://r" xmlns:mc="http://mc" xmlns:v="urn:v">$body</w:$root>"""

    private fun p(text: String, style: String = "") = "<w:p>${if (style.isEmpty()) "" else """<w:pPr><w:pStyle w:val="$style"/></w:pPr>"""}<w:r><w:t>$text</w:t></w:r></w:p>"

    @Test fun `DOCX 的标题、自动编号、脚注和插图`() {
        val file = docx(
            p("第九章 开头 1", "11") + p("开头", "1") + p("正文") +
                """<w:p><w:r><w:t>前</w:t><w:footnoteReference w:id="2"/><w:t>后</w:t></w:r></w:p>""" +
                p("接着", "mine") +
                """<w:p><w:r><w:t>图前</w:t></w:r><w:r><w:drawing><a:blip r:embed="i"/></w:drawing></w:r><w:r><w:drawing><a:blip r:embed="o"/></w:drawing><w:t>图后</w:t></w:r></w:p>""" +
                p("最后", "1"),
        )
        open(file) {
            assertEquals(
                listOf("第九章 开头", "正文", "前〔注1〕后", "〔注1〕一条注释", "第十章 接着", "图前", "[word/media/1.png 120x90]", "图后", "第十一章 最后"),
                texts(it.book),
            )
            assertEquals(listOf(0, 4, 8), it.book.contents.map { c -> c.paragraph })
            assertEquals(listOf("第九章 开头", "第十章 接着", "第十一章 最后"), titles(it.book))
        }
    }

    @Test fun `DOCX 里删掉的、隐藏的、重复的都不要`() {
        val file = docx(
            """<w:p><w:r><w:t>留</w:t></w:r><w:del><w:r><w:delText>删</w:delText></w:r></w:del><w:ins><w:r><w:t>下</w:t></w:r></w:ins><w:r><w:rPr><w:vanish/></w:rPr><w:t>藏</w:t></w:r></w:p>
            <w:p><w:pPr><w:rPr><w:del/></w:rPr></w:pPr><w:r><w:t>接</w:t></w:r></w:p><w:p><w:r><w:t>上</w:t></w:r></w:p>
            <w:p><w:r><w:instrText>PAGE</w:instrText><w:t>一</w:t><w:br/><w:t>二</w:t><w:tab/><w:t>三</w:t><w:br w:type="page"/></w:r></w:p>
            <w:p><w:r><mc:AlternateContent><mc:Choice><w:txbxContent>${p("框")}</w:txbxContent></mc:Choice><mc:Fallback><w:txbxContent>${p("框")}</w:txbxContent></mc:Fallback></mc:AlternateContent></w:r></w:p>
            <w:tbl><w:tblPr/><w:tr><w:tc>${p("格1")}</w:tc><w:tc>${p("格2")}</w:tc></w:tr></w:tbl><w:p/>""",
        )
        open(file) { assertEquals(listOf("留下", "接上", "一", "二 三", "框", "格1", "格2"), texts(it.book)) }
    }

    @Test fun `DOCX 没用标题样式时，章节规则照样能认`() {
        val long = "这一段是正文，写得长一些才不会被当成两个挨得太近的标题。".repeat(20)
        open(docx((1..5).joinToString("") { p("第${it}章 名字") + p(long) })) {
            assertTrue(it.book.contents.isEmpty())
            val rule = TocRules.pick(it.book)!!
            assertEquals(listOf(0, 2, 4, 6, 8), TocRules.chapters(it.book, rule.rule).map { c -> c.paragraph })
        }
    }

    @Test fun `不去读文件外面的东西`() {
        val secret = folder.newFile().apply { writeText("秘密") }
        val file = zip(
            "[Content_Types].xml" to "<Types/>",
            "word/document.xml" to """<?xml version="1.0"?><!DOCTYPE d [<!ENTITY x SYSTEM "${secret.toURI()}">]><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>甲&x;</w:t></w:r></w:p></w:body></w:document>""",
        )
        assertEquals(listOf("甲"), open(file) { texts(it.book) })
    }

    @Test fun `中文数字和罗马数字`() {
        assertEquals(listOf("一", "十", "十二", "二十", "一百零五", "一百一十", "一千零一", "二千三百", "10000"), listOf(1, 10, 12, 20, 105, 110, 1001, 2300, 10000).map(DocxReader::chinese))
        assertEquals(listOf("IV", "XIX", "MCMXCIV"), listOf(4, 19, 1994).map(DocxReader::roman))
    }

    // ---- 位置和插图排版 ----

    @Test fun `进度和段落能来回换算`() {
        open(docx((1..50).joinToString("") { p("第 $it 段".repeat(it)) })) {
            val book = it.book
            for (i in 0 until book.size) assertEquals(i, book.paragraphAt(book.fraction(i) + 1e-5f))
            assertEquals(1f, book.fraction(book.size))
            assertEquals(book.size - 1, book.paragraphAt(1f))
        }
    }

    @Test fun `插图缩到一页以内，前面放不下就换页`() {
        val glyphs = object : GlyphMeasurer {
            override fun width(cluster: String) = 10f
            override val lineHeight = 10f
            override val baseline = 8f
        }
        fun image(w: Int, h: Int) = LayoutParagraph(1, "", image = BookImage("x", w, h))
        fun pages(image: LayoutParagraph) = PageLayout.layout(listOf(LayoutParagraph(0, "甲"), image, LayoutParagraph(2, "乙")), PageStyle(100f, 100f, 1f, imageScale = 2f), glyphs)
        // 放大两倍是 40×20，居中
        val small = pages(image(20, 10))
        assertEquals(1, small.size)
        small[0].lines[1].let { assertEquals(listOf(30f, 70f, 10f, 30f), listOf(it.x[0], it.right, it.top, it.bottom)) }
        // 太大：按比例缩到版心里，自己占一页
        val big = pages(image(400, 800))
        assertEquals(listOf(1, 1, 1), big.map { it.lines.size })
        big[1].lines[0].let { assertEquals(listOf(25f, 75f, 0f, 100f), listOf(it.x[0], it.right, it.top, it.bottom)) }
        assertEquals(TextSpot(1, 0), big[1].start)
        assertFalse(big[2].lines[0].image != null)
    }
}
