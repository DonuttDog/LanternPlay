package app.remoteplayer

import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateData
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.RecentLists
import app.remoteplayer.data.SavedPosition
import app.remoteplayer.data.ShelfPick
import app.remoteplayer.data.History
import app.remoteplayer.data.HistoryPart
import app.remoteplayer.data.HistoryScope
import app.remoteplayer.novel.NovelRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfTest {
    private val priv = setOf("p")
    private val reading = mapOf(
        "p:漫画/甲" to ReadSpot("漫画/甲/03.jpg", 2, 10, 100),
        "p:漫画/看完的" to ReadSpot("漫画/看完的/9.jpg", 9, 10, 300),
        "a:普通漫画" to ReadSpot("普通漫画/1.jpg", 1, 10, 900),
    )
    private val novels = mapOf(
        "p:书/乙.txt" to NovelRecord(progress = 0.3f, chapter = "第三章", updated = 200),
        "p:书/只设过编码.txt" to NovelRecord(progress = 0f, updated = 0),
        "a:普通.txt" to NovelRecord(progress = 0.5f, updated = 900),
    )
    private val read = Shelf.read(priv::contains, reading, novels)
    private fun shelf(d: PrivateData) = Shelf.shelf(priv::contains, read, d).map { it.path }

    @Test fun shelfHasOnlyReadPrivateBooks() {
        assertEquals(listOf("漫画/看完的", "书/乙.txt", "漫画/甲"), shelf(PrivateData()))
        assertEquals("乙", read.first { it.type == MediaType.BOOK }.title)
        assertEquals("漫画/甲/03.jpg", read.first { it.path == "漫画/甲" }.cover)
    }

    @Test fun pickedBooksJoinAndCanBeRemoved() {
        val pick = ShelfPick("p", "书/没看过.txt", "没看过.txt", MediaType.BOOK, 250)
        val d = PrivateData(picks = listOf(pick, pick.copy(root = "a")))
        assertEquals(listOf("漫画/看完的", "书/没看过.txt", "书/乙.txt", "漫画/甲"), shelf(d))
        assertNull(Shelf.shelf(priv::contains, read, d).first { it.path == "书/没看过.txt" }.progress)
    }

    @Test fun removedComesBackAfterReadingAgain() {
        assertEquals(listOf("漫画/看完的", "漫画/甲"), shelf(PrivateData(offShelf = mapOf("p:书/乙.txt" to 201))))
        assertEquals(3, shelf(PrivateData(offShelf = mapOf("p:书/乙.txt" to 199))).size) // 移除后又看过
    }

    @Test fun continuingMixesUnfinishedOnly() {
        val store = History(positions = mapOf(
            "p:片/一.mp4" to SavedPosition(50_000, 100_000, 150),
            "a:普通.mp4" to SavedPosition(50_000, 100_000, 999),
        ))
        fun go(d: PrivateData) = Shelf.continuing(priv::contains, store.watching(), read, d.offContinue, d.continueCleared).map { it.path }
        assertEquals(listOf("书/乙.txt", "片/一.mp4", "漫画/甲"), go(PrivateData()))
        assertEquals(listOf("书/乙.txt"), go(PrivateData(continueCleared = 150)))
        assertEquals(listOf("书/乙.txt", "漫画/甲"), go(PrivateData(offContinue = mapOf("p:片/一.mp4" to 150))))
    }

    @Test fun recentsKeepLatestOfEach() {
        fun r(path: String, t: Long) = RecentEntry("p", path, path, t, MediaType.VIDEO)
        val out = RecentLists.add(listOf(r("a", 2), r("b", 1)), listOf(r("b", 3)))
        assertEquals(listOf("b" to 3L, "a" to 2L), out.map { it.path to it.time })
        assertEquals(100, RecentLists.add(emptyList(), (1..150L).map { r("$it", it) }).size)
    }

    /** 电脑上每首歌记一条，折成文件夹后同一个文件夹有好几条：「继续」里只出现一次，也不占掉别的歌的位置 */
    @Test fun sameFolderListedOnce() {
        fun song(folder: String, t: Long) = RecentEntry("a", folder, folder, t, MediaType.AUDIO)
        val h = Shelf.home(priv::contains, emptyList(), emptyMap(), emptyMap(), listOf(song("甲", 1), song("乙", 9), song("乙", 8), song("乙", 7), song("甲", 6)), emptyMap(), 0)
        assertEquals(listOf("乙", "甲"), h.going.map { it.path })
        assertEquals(emptyList<RecentEntry>(), h.recents)
    }

    /** 看着视频直接点了歌：视频的位置和歌同一刻记下，排最前的是歌 */
    @Test fun songOpenedFromVideoComesFirst() {
        val store = History(positions = mapOf("a:片.mp4" to SavedPosition(50_000, 100_000, 500)))
        val h = Shelf.home(priv::contains, store.watching(), emptyMap(), emptyMap(), listOf(RecentEntry("a", "专辑", "专辑", 500, MediaType.AUDIO)), emptyMap(), 0)
        assertEquals(listOf("专辑", "片.mp4"), h.going.map { it.path })
    }

    /** 首页：私密库的一样都不进来，看过的都混在一起，「继续」里有的「最近」不重复列 */
    @Test fun homeMixesEverythingButPrivate() {
        val store = History(positions = mapOf(
            "p:片/一.mp4" to SavedPosition(50_000, 100_000, 999),
            "a:片/没看完.mp4" to SavedPosition(50_000, 100_000, 800),
            "a:片/刚开头.mp4" to SavedPosition(1_000, 100_000, 990),
            "a:片/快完了.mp4" to SavedPosition(98_000, 100_000, 991),
            "a:片/时长未知.mp4" to SavedPosition(5_000, 0, 992),
        ))
        fun seen(root: String, path: String, t: Long, type: MediaType) = RecentEntry(root, path, path, t, type)
        val recents = listOf(
            seen("a", "片/没看完.mp4", 800, MediaType.VIDEO), seen("a", "片/看完的.mp4", 700, MediaType.VIDEO), seen("p", "片/一.mp4", 999, MediaType.VIDEO),
            seen("a", "歌1", 850, MediaType.AUDIO), seen("a", "歌2", 840, MediaType.AUDIO), seen("a", "歌3", 830, MediaType.AUDIO), seen("a", "歌4", 820, MediaType.AUDIO),
        )
        fun home(off: Map<String, Long> = emptyMap(), cleared: Long = 0, books: Map<String, NovelRecord> = novels) =
            Shelf.home(priv::contains, store.watching(), reading, books, recents, off, cleared)
        val h = home()
        assertEquals(listOf("普通漫画", "普通.txt", "歌1", "歌2", "歌3", "片/没看完.mp4"), h.going.map { it.path })
        assertEquals(listOf("歌4", "片/看完的.mp4"), h.recents.map { it.path })
        // 清空、移除只影响这个列表；移除后歌补上下一项，没看完的视频回到「最近」
        assertEquals(emptyList<String>(), home(cleared = 1000).going.map { it.path })
        assertEquals(listOf("歌1", "歌2", "歌3", "歌4", "片/没看完.mp4", "片/看完的.mp4"), home(cleared = 1000).recents.map { it.path })
        assertEquals(listOf("普通漫画", "普通.txt", "歌2", "歌3", "歌4"), home(off = mapOf("a:歌1" to 850, "a:片/没看完.mp4" to 900)).going.map { it.path })
        // 以前从「接着看」移除的书不回来
        assertEquals(false, home(books = novels.mapValues { it.value.copy(unlisted = true) }).going.any { it.type == MediaType.BOOK })
    }

    // 首页清空「继续观看」以前会把私密库的进度也清掉
    @Test fun homeClearKeepsPrivateProgress() {
        val at = SavedPosition(1, 2, 3)
        val d = History(positions = mapOf("p:x:y.mp4" to at, "a:z.mp4" to at), unsynced = setOf("p:x:y.mp4", "a:z.mp4", "a:done.mp4"), unsyncedDone = setOf("a:done.mp4"), clearedAt = mapOf("a:done.mp4" to 5L))
            .without(setOf(HistoryPart.VIDEO), HistoryScope.Normal { root, _ -> root in priv })
        // 没补传的也一起去掉，否则连上后会把电脑上的进度清掉
        assertEquals(History(positions = mapOf("p:x:y.mp4" to at), unsynced = setOf("p:x:y.mp4")), d)
    }
}
