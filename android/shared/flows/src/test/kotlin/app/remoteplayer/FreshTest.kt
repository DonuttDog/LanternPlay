package app.remoteplayer

import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshFeed
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.FreshImages
import app.remoteplayer.data.FreshItems
import app.remoteplayer.data.FreshLibraries
import app.remoteplayer.data.FreshSource
import app.remoteplayer.data.LibraryPreview.Pick
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.util.ReadMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class FreshTest {
    init { ChineseTexts.use() }

    private val root = Root("a", "影视")
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun at(day: Int, hour: Int = 12) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    private val movie = FreshGroup("片.2160p.WEB-DL.mkv", "片.2160p.WEB-DL.mkv", first = "片.2160p.WEB-DL.mkv", videos = 1)
    private val series = FreshGroup("剧", "剧", folder = true, first = "剧/剧.S01E07.mkv", videos = 3, episodes = true)
    private val album = FreshGroup("专辑", "专辑", folder = true, first = "专辑/1.mp3", type = MediaType.AUDIO, songs = 11)
    private val comic = FreshGroup("漫画", "漫画", folder = true, first = "漫画/001.jpg", type = MediaType.IMAGE, images = listOf(FreshImages("漫画/001.jpg", 42)))
    private val photos = FreshGroup("照片", "照片", folder = true, first = "照片/IMG_1234.jpg", type = MediaType.IMAGE, images = listOf(FreshImages("照片/IMG_1234.jpg", 30)))
    private val book = FreshGroup("书.txt", "书.txt", first = "书.txt", type = MediaType.BOOK, books = 1)

    @Test fun 照片和关掉的小说不列() {
        assertEquals(listOf(movie, comic, book), Fresh.tidy(listOf(movie, comic, photos, book), books = true))
        assertEquals(listOf(comic), Fresh.tidy(listOf(comic, photos, book), books = false))
        // 选过日漫、条漫的一定是漫画
        assertEquals(listOf("照片"), Fresh.tidy(listOf(photos), true) { if (it == "照片") ReadMode.RTL else ReadMode.LTR }.map { it.path })
        // 一个文件夹里又有照片又有漫画：封面换成漫画的
        val both = photos.copy(images = photos.images + FreshImages("照片/本子/01.jpg", 20))
        assertEquals("照片/本子/01.jpg", Fresh.tidy(listOf(both), true).single().first)
        assertEquals(1, Fresh.tidy(listOf(both), true).single().images.size)
        val withBook = photos.copy(books = 2)
        assertEquals(MediaType.BOOK, Fresh.tidy(listOf(withBook), true).single().type)
        assertTrue(Fresh.tidy(listOf(withBook), false).isEmpty())
    }

    @Test fun 卡片上写几个() {
        assertNull(Fresh.label(emptyList()))
        assertEquals("新加 4 个", Fresh.label(listOf(movie, series)))
        assertEquals("新加 11 首", Fresh.label(listOf(album)))
        assertEquals("新加 2 本", Fresh.label(listOf(comic, book)))
        assertEquals("新加 12 个", Fresh.label(listOf(movie, album)))
    }

    @Test fun 小字() {
        fun note(g: FreshGroup, added: Long) = Fresh.note(g.copy(added = added), at(25), zone)
        assertEquals("今天 · 3 集", note(series, at(25, 0)))
        assertEquals("昨天 · 视频", note(movie, at(24, 23)))
        assertEquals("周三 · 11 首", note(album, at(23)))
        assertEquals("周六 · 42 页", note(comic, at(19)))
        assertEquals("12 月 18 日 · 小说", note(book, at(18)))
        assertEquals("今天 · 1 首", note(album.copy(songs = 1), at(26))) // 电脑的钟快一点
        assertEquals("今天 · 3 个视频", note(series.copy(episodes = false), at(25)))
        assertEquals("今天 · 2 本漫画", note(comic.copy(images = comic.images + comic.images), at(25)))
        assertEquals("今天 · 14 个", note(series.copy(songs = 11), at(25)))
    }

    @Test fun 画成卡片() {
        assertEquals("片", Fresh.card(root, movie).title)
        assertEquals("剧/剧.S01E07.mkv", Fresh.card(root, series).path)
        assertEquals("剧", Fresh.card(root, series).title)
        assertEquals("专辑", Fresh.card(root, album).path)
        assertEquals("漫画/001.jpg", Fresh.card(root, comic).cover)
        assertEquals("影视", Fresh.card(root, album.copy(path = "", name = "", first = "1.mp3")).title)
        assertEquals("片.2160p.WEB-DL.mkv", Fresh.fileOf(movie)); assertNull(Fresh.fileOf(series))
    }

    @Test fun 在追的剧只在继续里注明() {
        fun video(path: String, r: Root = root) = ShelfItem(r, path, path, MediaType.VIDEO, "", 0.5f)
        val going = listOf(video("片子/别的.mkv"), video("剧/剧.S01E06.mkv"))
        assertEquals("新加 3 集", Fresh.addedTo(going[1], listOf(movie, series), going))
        assertNull(Fresh.addedTo(going[0], listOf(movie, series), going))
        assertEquals(listOf(movie), Fresh.withoutChased(root, listOf(movie, series), going))
        // 点进这部剧，还是看得到新来的是哪几集
        val one = series.copy(path = series.first, folder = false, videos = 1, episodes = false)
        assertEquals(listOf(one), Fresh.withoutChased(root, listOf(one), going, "剧"))
        assertEquals("新加 1 集", Fresh.addedTo(going[1], listOf(one), going))
        // 别的库、别的文件夹、同一个文件夹里不是一部的，都不算
        assertNull(Fresh.chasing(Root("b", ""), series, going))
        assertNull(Fresh.chasing(root, series, listOf(video("剧2/剧.S01E06.mkv"))))
        assertNull(Fresh.chasing(root, series, listOf(video("剧/另一部.S01E06.mkv"))))
        assertNull(Fresh.chasing(root, series.copy(episodes = false), going))
    }

    @Test fun 画面先放新加的() {
        val usual = listOf(Pick(MediaType.VIDEO, "老.mkv", "老.mkv"), Pick(MediaType.VIDEO, movie.first, movie.name))
        assertEquals(listOf(series.first, movie.first, "老.mkv"), Fresh.picks(listOf(series, movie), usual).map { it.path })
        assertEquals(usual, Fresh.picks(emptyList(), usual))
        assertEquals(listOf("老.mkv"), Fresh.picks(listOf(book), usual.take(1)).map { it.path }) // 小说没有画面，有别的就不放
        assertEquals(listOf("书.txt"), Fresh.picks(listOf(book), emptyList()).map { it.path })
    }

    @Test fun 关掉记录就不报打开过() = runBlocking {
        val seen = java.util.concurrent.LinkedBlockingQueue<String>()
        val feed = FreshFeed(object : FreshSource {
            override suspend fun freshIn(roots: List<Root>) = FreshLibraries()
            override suspend fun freshIn(root: Root, path: String) = FreshItems()
            override suspend fun freshSeen(root: Root, path: String, all: Boolean, first: String) { seen += path }
        }, records = { it == MediaType.AUDIO }) { true }
        feed.opened(root, "a.mkv"); feed.opened(root, "b.txt"); feed.opened(root, "c.mp3")
        assertEquals("c.mp3", seen.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        assertNull(seen.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS))
        assertTrue("自己点的照样算", feed.clear(root, "剧"))
    }

    @Test fun 私密库不问也不报() = runBlocking {
        val asked = mutableListOf<String>()
        var fail = false
        val feed = FreshFeed(object : FreshSource {
            override suspend fun freshIn(roots: List<Root>): FreshLibraries { if (fail) throw java.io.IOException(); asked += roots.joinToString(",") { it.key }; return FreshLibraries(mapOf("a" to listOf(movie))) }
            override suspend fun freshIn(root: Root, path: String): FreshItems { if (fail) throw java.io.IOException(); asked += "in ${root.key}"; return FreshItems(listOf(movie)) }
            override suspend fun freshSeen(root: Root, path: String, all: Boolean, first: String) { if (fail) throw java.io.IOException(); asked += "seen ${root.key}:$path $all $first".trim() }
        }) { it.key != "p" }
        val private = Root("p", "私密")
        feed.refresh(listOf(root, private))
        assertTrue(feed.inFolder(private, "")!!.isEmpty()); assertFalse(feed.clear(private, "")); feed.opened(private, "x"); assertFalse(feed.dismiss(private, movie))
        assertEquals(listOf("a"), asked)
        fail = true
        feed.refresh(listOf(root))
        assertEquals("连不上时还用上次的", setOf("a"), feed.libs.value.keys)
        assertNull("没问到和没有要分得开", feed.inFolder(root, ""))
        assertFalse(feed.clear(root, "")); assertEquals(0, feed.changes.value)
        fail = false; asked.clear()
        assertTrue(feed.dismiss(root, series)); assertTrue(feed.dismiss(root, movie)); assertTrue(feed.clear(root, "剧"))
        assertEquals(listOf("seen a:剧 true ${series.first}", "seen a:${movie.path} false", "seen a:剧 true"), asked)
        assertEquals(3, feed.changes.value)
        feed.refresh(listOf(private)); assertTrue(feed.libs.value.isEmpty())
    }

    /** 卡住不回、也停不下来的网络请求 */
    private class Slow : FreshSource {
        override suspend fun freshIn(roots: List<Root>) = FreshLibraries()
        override suspend fun freshIn(root: Root, path: String): FreshItems { Thread.sleep(3000); return FreshItems() }
        override suspend fun freshSeen(root: Root, path: String, all: Boolean, first: String) {}
    }

    @Test fun 慢的时候不等() = runBlocking {
        val at = System.currentTimeMillis()
        assertNull(withTimeoutOrNull(100) { FreshFeed(Slow()) { true }.inFolder(root, "") })
        assertTrue(System.currentTimeMillis() - at < 1500)
    }
}
