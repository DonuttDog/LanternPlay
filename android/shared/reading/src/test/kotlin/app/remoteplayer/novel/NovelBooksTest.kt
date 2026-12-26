package app.remoteplayer.novel

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** 拿整本书跑一遍：设了环境变量 NOVEL_BOOKS 才跑，结果打印出来人工看。书用 testdata/novel/make_books.py 生成。 */
class NovelBooksTest {
    private object Phone : GlyphMeasurer {
        override fun width(cluster: String) = if (cluster[0].code < 0x2000) 27f else 54f * cluster.length
        override val lineHeight = 64f
        override val baseline = 50f
    }

    @Test fun books() {
        val dir = System.getenv("NOVEL_BOOKS")?.let(::File)
        assumeTrue(dir?.isDirectory == true)
        dir!!.listFiles { f -> f.extension in setOf("txt", "epub", "docx") }!!.sortedBy { it.name }.forEach { file ->
            val began = System.nanoTime()
            var about = ""
            var wrap: HardWrap? = null
            val raw: Book = if (file.extension == "txt") {
                val bytes = file.readBytes()
                BookText(bytes, TextEncoding.detect(bytes)).also {
                    if (HardWrap.detect(it)) wrap = HardWrap.of(it)
                    about = it.encoding.name + if (wrap != null) "，接行" else ""
                }
            } else try {
                BookFile.open(file) { input -> ImageIO.read(input)?.let { it.width to it.height } }.use { it.book }
            } catch (e: BookException) {
                println("BOOK|${file.name}|${file.length()}|${e.message}")
                return@forEach
            }
            val auto = TocRules.auto(raw)
            val rule = auto.rule
            val chapters = auto.chapters
            val book = wrap?.let { JoinedText(raw as BookText, it, chapters.map { c -> c.paragraph }.toSet()) } ?: raw
            val opened = System.nanoTime()
            var pages = 0
            var damaged = 0
            var slowest = 0L
            val starts = listOf(0) + chapters.map { it.paragraph }.filter { it > 0 }
            starts.forEachIndexed { i, from ->
                val until = starts.getOrElse(i + 1) { book.size }
                val at = System.nanoTime()
                val text = (from until until).map { LayoutParagraph(it, book[it], image = book.image(it)) }
                damaged += text.sumOf { p -> p.text.count { it == '\uFFFD' } }
                pages += PageLayout.layout(text, PageStyle(960f, 2000f), Phone).size
                slowest = maxOf(slowest, System.nanoTime() - at)
            }
            println(
                "BOOK|${file.name}|${file.length()}|$about|段 ${(0 until book.size).count { book[it].isNotBlank() }}|图 ${(0 until book.size).count { book.image(it) != null }}|规则 ${rule?.name ?: if (chapters.isEmpty()) "无" else "自带目录"}|章 ${chapters.size}" +
                    "|首 ${chapters.firstOrNull()?.title}|末 ${chapters.lastOrNull()?.title}|页 $pages|坏字 $damaged" +
                    "|打开 ${(opened - began) / 1_000_000}ms|最慢一章 ${slowest / 1_000_000}ms",
            )
        }
    }
}
