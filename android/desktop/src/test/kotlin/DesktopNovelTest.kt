import androidx.compose.ui.text.TextRange
import app.remoteplayer.i18n.Lang
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.Folders
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.desktop.novel.SkiaType
import app.remoteplayer.desktop.novel.Spread
import app.remoteplayer.desktop.novel.measureImage
import app.remoteplayer.desktop.ui.novel.wordAt
import app.remoteplayer.novel.NovelHost
import app.remoteplayer.novel.NovelReader
import app.remoteplayer.novel.NovelStore
import app.remoteplayer.novel.NovelStyle
import app.remoteplayer.novel.TextRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import app.remoteplayer.desktop.net.LocalApi
import app.remoteplayer.desktop.playback.desktopEvents
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DesktopNovelTest {
    private val lib = Root("lib-n", "小说")
    private fun temp() = kotlin.io.path.createTempDirectory("desk").toFile().also { it.deleteOnExit() }

    private class Host(val dir: File, private val data: ByteArray) : NovelHost {
        override val novels = NovelStore(File(dir, "novels.json"), dir, { _, _ -> true })
        override val style = MutableStateFlow(NovelStyle())
        override fun setStyle(style: NovelStyle) { this.style.value = style }
        override val rules = MutableStateFlow(emptyList<TextRule>())
        override fun setRules(rules: List<TextRule>) { this.rules.value = rules }
        override suspend fun read(root: Root, path: String) = data
        override fun type(style: NovelStyle) = SkiaType(style, 1f)
        override fun imageSize(input: InputStream) = measureImage(input)
        override fun explain(e: Exception) = e.toString()
    }

    /** 打开一本书，排好以后做 [f]，再像离开页面那样取消 */
    private fun reading(host: Host, name: String, f: suspend CoroutineScope.(NovelReader) -> Unit) = runBlocking {
        val job = Job(coroutineContext.job)
        val reader = NovelReader(lib, name, CoroutineScope(coroutineContext + job), host)
        reader.resize(400, 500)
        withTimeout(20_000) { while (reader.phase != NovelReader.Phase.Ready) { assertFalse("${reader.phase}", reader.phase is NovelReader.Phase.Failed); delay(10) } }
        reader.arrived()
        coroutineScope { f(reader) }
        job.cancelAndJoin()
    }

    private val txt = (1..6).joinToString("\n") { c -> "第${c}章 桌上的茶\n" + (1..30).joinToString("\n") { "　　街上的灯一盏盏亮起来，他说：“再等等……”第 $it 段。" } }

    /** 两页一起看：左边总是一章里的单数页，往后翻一章都不漏，往前翻能翻回去 */
    @Test fun twoPages() = reading(Host(temp(), txt.toByteArray()), "书.txt") { r ->
        fun now() = Spread.of(r.pages, r.page!!, true)
        val seen = mutableListOf<String>()
        while (true) {
            val s = now()
            assertEquals(0, s.left.index % 2)
            s.right?.let { assertEquals(s.left.index + 1, it.index); assertEquals(s.left.section, it.section) }
            seen += s.pages.map { "${it.chapter}/${it.index}" }
            if (s.last.chapter >= 2 && s.last.index == s.last.count - 1) break
            withTimeout(5_000) { while (Spread.next(r.pages, now(), 1, true) == null) delay(5) }
            r.settled(Spread.next(r.pages, now(), 1, true)!!.left)
        }
        assertEquals(seen.distinct(), seen)
        for (c in 0..2) {
            val indexes = seen.filter { it.startsWith("$c/") }.map { it.substringAfter('/').toInt() }
            assertTrue(indexes.size > 1)
            assertEquals(indexes.indices.toList(), indexes)
        }
        val here = now()
        val back = Spread.next(r.pages, here, -1, true)!!
        r.settled(back.left)
        assertEquals(here.left.key, Spread.next(r.pages, now(), 1, true)!!.left.key)
        // 只看一页时一页一页翻
        assertNull(Spread.of(r.pages, r.page!!, false).right)
    }

    /** 电子书要先存成临时文件才能打开，看完必须删掉 */
    @Test fun epubLeavesNoTempFile() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="b.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put("b.opf", """<package xmlns="http://www.idpf.org/2007/opf"><manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="a"/></spine></package>""")
            put("a.xhtml", "<html><body><h1>第一章 开头</h1><p>街上的灯亮了。</p></body></html>")
        }
        val dir = temp()
        reading(Host(dir, out.toByteArray()), "书.epub") { r -> assertTrue(r.page!!.lines.isNotEmpty()) }
        assertEquals(emptyList<String>(), dir.list()!!.filter { it != "novels.json" && it != "novels.json.bak" })
    }

    @Test fun picksTheWordUnderTheMouse() {
        assertEquals("Hello", "say Hello now".let { t -> wordAt(t, 6).let { t.substring(it.min, it.max) } })
        assertEquals(TextRange.Zero, wordAt("", 3))
        wordAt("灯。", 9) // 超出末尾不能崩
    }

    /** 语言：新装的跟随系统；0.28 以前就在用的（数据里没有这一项）保持中文；选过的照旧 */
    @Test fun languageAfterUpgrade() {
        fun after(json: String?) = DesktopStore(temp().also { d -> json?.let { File(d, "desktop.json").writeText(it) } }).data.value.language
        assertEquals(Lang.AUTO, after(null))
        assertEquals(Lang.CHINESE, after("""{"volume":50}"""))
        assertEquals("en", after("""{"language":"en"}"""))
        assertEquals(Lang.AUTO, after("""{"language":"auto"}"""))
    }

    /** 0.18 及以前私密库的最近记录和普通的混在一起：设为私密后要挪到专页那份里，普通的不动 */
    @Test fun privateRecentsMoveOut() {
        val s = DesktopStore(temp())
        val b = Root("lib-b", "电影")
        s.addRecent(lib, "a/x.mkv", "x.mkv"); s.addRecent(b, "y.mkv", "y.mkv")
        s.private.setAllowed(PrivateAllow.HISTORY, true)
        s.private.setPrivate(lib.key, "D:/N", clear = false)
        assertEquals(listOf("y.mkv"), s.data.value.recents.map { it.name })
        assertEquals(listOf("a/x.mkv"), s.shelf.data.value.recents.map { it.path })
        // 之后新看的也直接进专页
        s.addRecent(lib, "z.mkv", "z.mkv")
        val events = desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), s, CoroutineScope(Dispatchers.Unconfined))
        events.bookOpened(lib, "书.txt")
        events.bookOpened(b, "书.txt") // 普通库的不进
        assertEquals(listOf("y.mkv"), s.data.value.recents.map { it.name })
        assertEquals(setOf("a/x.mkv", "z.mkv", "书.txt"), s.shelf.data.value.recents.map { it.path }.toSet())
        // 不许记了：清掉
        s.private.setAllowed(PrivateAllow.HISTORY, false)
        assertTrue(s.shelf.data.value.recents.isEmpty())
    }

    @Test fun clearingPrivateKeepsShelfAndOthers() {
        val s = DesktopStore(temp())
        val b = Root("lib-b", "漫画")
        s.private.setPrivate(lib.key, "D:/N", clear = false)
        s.shelf.addToShelf(lib, "手动加的", "手动加的", MediaType.IMAGE)
        s.records.saveReadSpot(lib, "甲", "甲/3.jpg", 2, 9); s.records.saveReadSpot(b, "乙", "乙/2.jpg", 1, 9)
        assertNotNull(s.history.reading[lib.itemKey("甲")])
        s.records.clearHistoryOf(lib.key)
        assertEquals(setOf(b.itemKey("乙")), s.history.reading.keys)
        assertEquals(1, s.shelf.data.value.picks.size)
    }

    /** 私密库不许记进度时，图片看到哪也不记 */
    @Test fun noSpotWhenProgressOff() {
        val s = DesktopStore(temp())
        s.private.setPrivate(lib.key, "D:/N", clear = false)
        s.private.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true)
        s.records.saveReadSpot(lib, "甲", "甲/3.jpg", 2, 9)
        assertTrue(s.history.reading.isEmpty())
    }

    /** 删了书签、规则，退出重开这本书又加了新的，再点以前那条「撤销」：旧的回来，新的也在 */
    @Test fun undoAfterReopen() {
        val host = Host(temp(), txt.toByteArray())
        var back = {}
        val gone = TextRule("灯", "火"); val all = TextRule("茶", "酒")
        reading(host, "书.txt") { r ->
            r.toggleBookmark(); r.saveRules(listOf(gone), listOf(all))
            val m = r.bookmarks.single(); r.removeBookmark(m)
            val a = r.removeRule(gone, false); val b = r.removeRule(all, true)
            back = { r.restoreBookmark(m); a(); b() }
        }
        reading(host, "书.txt") { r ->
            r.go(r.chapters[3].let { app.remoteplayer.novel.TextSpot(it.paragraph, 0) })
            withTimeout(5_000) { while (r.page?.chapter != 3) { r.arrived(); delay(10) } }
            r.toggleBookmark(); r.saveRules(listOf(TextRule("他", "她")), listOf(TextRule("街", "路")))
            back()
            assertEquals(2, r.bookmarks.size)
            assertEquals(setOf("灯", "他"), r.bookRules.map { it.from }.toSet())
        }
        val saved = host.novels.of(lib, "书.txt")
        assertEquals(2, saved.marks.size); assertEquals(2, saved.rules.size)
        assertEquals(setOf("茶", "街"), host.rules.value.map { it.from }.toSet())
    }
}
