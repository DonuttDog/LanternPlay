package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.data.LibraryPreview
import app.remoteplayer.data.Library
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.util.Format
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryPreviewTest {
    init { ChineseTexts.use() }

    private fun listing(path: String, folders: List<String> = emptyList(), files: List<String> = emptyList()) = Listing(
        "r", path, path, folders = folders.map { FolderEntry(it, it) }, items = files.map { FileEntry(it.substringAfterLast('/'), it) },
    )

    @Test fun takesOneFromEachFolderFirst() = runBlocking {
        val all = mapOf("" to listing("", listOf("a", "b")), "a" to listing("a", files = listOf("a/1.mp4", "a/2.mp4")), "b" to listing("b", files = listOf("b/1.mp4", "b/x.jpg")))
        assertEquals(listOf("a/1.mp4", "b/1.mp4", "a/2.mp4"), LibraryPreview.of(MediaType.VIDEO) { all.getValue(it) }.map { it.path })
    }

    @Test fun stopsAfterAFewFolders() = runBlocking {
        var n = 0
        LibraryPreview.of(null) { p -> n++; if (p.isEmpty()) listing("", (1..50).map { "d$it" }) else listing(p) }
        assertEquals(5, n)
    }

    @Test fun booksOnlyWhenNothingElse() = runBlocking {
        assertEquals(listOf("p.jpg"), LibraryPreview.of(null) { listing("", files = listOf("红楼梦.txt", "p.jpg")) }.map { it.path })
        assertEquals(listOf("红楼梦.txt"), LibraryPreview.of(null) { listing("", files = listOf("红楼梦.txt")) }.map { it.path })
    }

    /** 数量变了才重新挑；读不到时用上次的 */
    @Test fun pickedAgainOnlyWhenLibraryChanges() = runBlocking {
        val r = Root("lib-pick", "库")
        fun lib(n: Int) = Library(r.key, r.title, videos = n)
        var file = "a.mp4"; var n = 0
        suspend fun pick(count: Int) = LibraryPreview.of(r, lib(count)) { n++; listing("", files = listOf(file)) }.map { it.path }
        assertEquals(listOf("a.mp4"), pick(1))
        file = "b.mp4"
        assertEquals(listOf("a.mp4"), pick(1)); assertEquals(1, n)
        assertEquals(listOf("b.mp4"), pick(2))
        assertEquals(listOf("b.mp4"), LibraryPreview.of(r, lib(3)) { throw java.io.IOException() }.map { it.path })
    }

    @Test fun remainingByRatio() {
        assertEquals("剩余 12 分钟", Format.remaining(48 * 60_000L, 60 * 60_000L))
        assertEquals("剩余 25 秒", Format.remaining(5_000, 30_000))
        assertEquals("快看完了", Format.remaining(28_000, 30_000))
    }

    @Test fun videoTitlesKeepNamesThatWouldCollide() {
        val t = Format.videoTitles(listOf("夜航船.S01E01.1080p.WEB-DL", "夜航船.S01E02.1080p.WEB-DL", "夜航船.S01E02.2160p.WEB-DL"))
        assertEquals("夜航船 S01E01", t["夜航船.S01E01.1080p.WEB-DL"])
        assertEquals("夜航船.S01E02.1080p.WEB-DL", t["夜航船.S01E02.1080p.WEB-DL"])
        assertEquals("夜航船.S01E02.2160p.WEB-DL", t["夜航船.S01E02.2160p.WEB-DL"])
    }

    @Test fun videoTitleDropsReleaseTags() {
        assertEquals("The Lighthouse Keeper S01E06", Format.videoTitle("The.Lighthouse.Keeper.S01E06.1080p.WEB-DL.x264"))
        assertEquals("雪山下的河流", Format.videoTitle("雪山下的河流 [国语中字] 2160p HDR"))
        assertEquals("VID 20240811 173402", Format.videoTitle("VID_20240811_173402"))
        assertEquals("灯塔 第6集", Format.videoTitle("灯塔 第6集"))
        assertEquals("[花絮] 片场", Format.videoTitle("[花絮] 片场"))
        assertEquals("Mr. Robot", Format.videoTitle("Mr. Robot"))
        assertEquals("1080p", Format.videoTitle("1080p"))
        // 第几集写在片源信息后面的，不能跟着去掉
        assertEquals("夜航船 第01集", Format.videoTitle("夜航船.1080P.第01集"))
        assertEquals("夜航船 S02E03", Format.videoTitle("夜航船.2160p.WEB-DL.S02E03.x265"))
        assertEquals("夜航船 [07]", Format.videoTitle("[字幕组] 夜航船 [1080P][07]"))
    }
}
