package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.download.DlItem
import app.remoteplayer.download.DlState
import app.remoteplayer.download.Offline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTest {
    private fun dl(path: String, state: DlState = DlState.DONE, root: String = "lib", size: Long = 100, type: MediaType? = null) = DlItem(
        root, "动画", path, path.substringAfterLast('/'), type ?: when (path.substringAfterLast('.')) { "mp3" -> MediaType.AUDIO; "jpg" -> MediaType.IMAGE; else -> MediaType.VIDEO },
        size = size, file = Offline.localName(path), state = state, done = if (state == DlState.DONE) size else 0, added = path.length.toLong(),
    )

    private val items = listOf(
        dl("剧A/第10集.mkv"), dl("剧A/第2集.mkv"), dl("剧A/第3集.mkv", DlState.RUNNING),
        dl("漫画/第1话/01.jpg"), dl("漫画/第1话/02.jpg"), dl("漫画/第2话/01.jpg"),
        dl("歌.mp3"), dl("别的库/x.mkv", root = "other"),
    )

    /** 文件夹的图：第一个视频或图片；只有歌的取第一首 */
    @Test fun folderPicture() {
        assertEquals("a/2.mkv", Offline.previewOf(listOf(dl("a/10.mkv"), dl("a/2.mkv"), dl("a/1.mp3")).map { it.toEntry() }))
        assertEquals("", Offline.previewOf(listOf(dl("a/1.mp3").toEntry())))
        assertEquals("歌/2.mp3", Offline.folders(listOf(dl("歌/10.mp3"), dl("歌/2.mp3"))).single().preview)
    }

    @Test fun rootListingShowsFoldersAndFiles() {
        val l = Offline.listing(items, "lib", "")!!
        assertTrue(l.offline)
        assertEquals(listOf("剧A", "漫画"), l.folders.map { it.name })
        assertEquals(listOf("歌.mp3"), l.items.map { it.name })
        assertEquals("动画", l.name)
    }

    @Test fun onlyFinishedFilesAndNaturalOrder() {
        val l = Offline.listing(items, "lib", "剧A")!!
        assertEquals(listOf("第2集.mkv", "第10集.mkv"), l.items.map { it.name }) // 下载中的不显示，自然排序
        assertEquals(2, Offline.listing(items, "lib", "")!!.folders.first { it.name == "剧A" }.videos)
    }

    @Test fun nestedFolderCounts() {
        val comic = Offline.listing(items, "lib", "")!!.folders.first { it.name == "漫画" }
        assertEquals(2, comic.folders) // 第1话、第2话
        assertEquals(0, comic.images) // 图片都在下一层
        val ch = Offline.listing(items, "lib", "漫画")!!
        assertEquals(listOf("第1话", "第2话"), ch.folders.map { it.name })
        assertEquals(2, ch.folders.first().images)
        assertEquals("漫画", ch.name)
    }

    @Test fun nothingDownloadedGivesNull() {
        assertNull(Offline.listing(items, "lib", "不存在"))
        assertNull(Offline.listing(items, "nope", ""))
        // 只有没下完的也算没有
        assertNull(Offline.listing(listOf(dl("a/b.mkv", DlState.QUEUED)), "lib", "a"))
    }

    @Test fun folderPrefixIsNotAMatchForSimilarNames() {
        val xs = listOf(dl("剧A/1.mkv"), dl("剧AB/1.mkv"))
        assertEquals(1, Offline.listing(xs, "lib", "剧A")!!.items.size)
    }

    @Test fun search() {
        val r = Offline.search(items, "lib", "第2", "")
        assertEquals(listOf("剧A/第2集.mkv"), r.items.map { it.path })
        assertEquals(listOf("漫画/第2话"), r.folders.map { it.path })
        assertTrue(Offline.search(items, "lib", "第2", "剧A").folders.isEmpty())
        assertTrue(Offline.search(items, "lib", "  ", "").items.isEmpty())
    }

    @Test fun foldersSummary() {
        val fs = Offline.folders(items).associateBy { it.root + ":" + it.path }
        val a = fs["lib:剧A"]!!
        assertEquals(3, a.count); assertEquals(2, a.complete); assertEquals(200, a.bytes)
        assertEquals(1, fs["other:别的库"]!!.count)
        assertEquals(3, Offline.doneIn(items, "lib", "漫画"))
        assertEquals(2, Offline.inFolder(items, "lib", "漫画/第1话", recursive = false).size)
        assertEquals(3, Offline.inFolder(items, "lib", "漫画", recursive = true).size)
    }

    @Test fun localNamesAreSafeAndStable() {
        val n = Offline.localName("../../etc/passwd.mkv")
        assertFalse(n.contains('/')); assertFalse(n.contains(".."))
        assertTrue(n.endsWith(".mkv"))
        assertEquals(n, Offline.localName("../../etc/passwd.mkv"))
        assertEquals("lib-1_x", Offline.dirName("lib-1/x"))
    }

    @Test fun resumeOnlyOnPartialContent() {
        assertTrue(Offline.append(100, 206))
        assertFalse(Offline.append(100, 200)) // 服务器不支持断点：从头写
        assertFalse(Offline.append(0, 206))
    }

    @Test fun outdatedAndBytesToGet() {
        val d = dl("剧A/第2集.mkv", size = 100)
        assertTrue(d.outdatedBy(FileEntry("第2集.mkv", "剧A/第2集.mkv", size = 120)))
        assertFalse(d.outdatedBy(FileEntry("第2集.mkv", "剧A/第2集.mkv", size = 100)))
        val existing = items.associateBy { it.key }
        val files = listOf(FileEntry("第2集.mkv", "剧A/第2集.mkv", size = 100), FileEntry("第4集.mkv", "剧A/第4集.mkv", size = 50))
        assertEquals(50, Offline.bytesToGet(files, existing, "lib"))
        assertTrue(Offline.needsConvert(FileEntry("a.heic", "a.heic", type = MediaType.IMAGE)))
        assertFalse(Offline.needsConvert(FileEntry("a.jpg", "a.jpg", type = MediaType.IMAGE)))
    }

    @Test fun strayFilesAreOnlyThoseNobodyUses() {
        val v = DlItem("lib-1", "", "a/1.mkv", "1.mkv", MediaType.VIDEO, 1, 1, file = "v.mkv", art = "v.art", sidecars = mapOf("a/1.srt" to "s.srt"), state = DlState.DONE)
        val all = listOf("lib-1" to "v.mkv", "lib-1" to "v.mkv.part", "lib-1" to "v.art", "lib-1" to "s.srt", "lib-1" to "没人要.mkv", "lib-2" to "v.mkv")
        assertEquals(listOf("lib-1" to "没人要.mkv", "lib-2" to "v.mkv"), Offline.stray(all, listOf(v)))
    }
}
