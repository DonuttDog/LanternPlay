package app.remoteplayer

import app.remoteplayer.data.ShelfItem
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.MediaType
import app.remoteplayer.util.ReadMode
import app.remoteplayer.util.Reader
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTest {
    @Test fun sideTaps() {
        assertEquals(-1, Reader.zone(0.1f, 0.5f, ReadMode.LTR))
        assertEquals(1, Reader.zone(0.9f, 0.5f, ReadMode.LTR))
        assertEquals(0, Reader.zone(0.5f, 0.1f, ReadMode.LTR)) // 横向翻页时上下中间都是菜单
        assertEquals(1, Reader.zone(0.1f, 0.5f, ReadMode.RTL)) // 日漫：点左边是下一页
        assertEquals(-1, Reader.zone(0.9f, 0.5f, ReadMode.RTL))
    }

    @Test fun verticalIsLShaped() {
        assertEquals(-1, Reader.zone(0.5f, 0.1f, ReadMode.VERTICAL))
        assertEquals(1, Reader.zone(0.5f, 0.9f, ReadMode.VERTICAL))
        assertEquals(1, Reader.zone(0.9f, 0.5f, ReadMode.VERTICAL))
        assertEquals(0, Reader.zone(0.5f, 0.5f, ReadMode.VERTICAL))
    }

    @Test fun modeFallsBackToSiblings() {
        val m = mapOf("a:漫画/一部/第1话" to "VERTICAL", Reader.childrenKey("a:漫画/二部") to "RTL")
        assertEquals(ReadMode.VERTICAL, Reader.modeOf(m, "a:漫画/一部/第1话", "a:漫画/一部"))
        assertEquals(ReadMode.RTL, Reader.modeOf(m, "a:漫画/二部/第5话", "a:漫画/二部"))
        assertEquals(ReadMode.LTR, Reader.modeOf(m, "a:照片", "a:"))
        assertEquals(ReadMode.LTR, Reader.modeOf(mapOf("x" to "GONE"), "x", ""))
    }

    @Test fun trimKeepsNewest() {
        val m = (1..5).associate { "k$it" to it.toLong() }
        assertEquals(setOf("k5", "k4"), Reader.trim(m, 2) { it }.keys)
    }

    @Test fun comicOrPhotos() {
        for (p in listOf("某漫画/003.jpg", "某漫画/3.png", "某漫画/第03页.jpg", "某漫画/page_012.webp", "A Comic v01/A Comic v01 - 014.jpg", "某漫画/012-013.jpg"))
            assertEquals(p, true, Reader.isComic(p, 30))
        for (p in listOf("相册/IMG_0005.jpg", "相册/IMG_20240811_173402.jpg", "相册/DSC01234.jpg", "相册/微信图片_20240811.jpg", "2024 夏天/003.jpg", "2024-08/3.jpg", "壁纸/山.jpg", "壁纸/1920x1080.jpg", "壁纸/20240811.jpg"))
            assertEquals(p, false, Reader.isComic(p, 30))
        // 选过日漫、条漫的就是漫画
        assertEquals(true, Reader.isComic("某漫画/IMG_0231.jpg", 30, ReadMode.RTL))
    }

    @Test fun heroSkipsPhotos() {
        val r = app.remoteplayer.data.Root("lib", "库")
        fun item(p: String, t: MediaType) = ShelfItem(r, p, p, t, "", 0.5f)
        val photos = item("2024 夏天", MediaType.IMAGE); val comic = item("某漫画", MediaType.IMAGE); val film = item("片.mkv", MediaType.VIDEO)
        val reading = mapOf(photos.key to ReadSpot("2024 夏天/IMG_1.jpg", 0, 8, 9), comic.key to ReadSpot("某漫画/003.jpg", 2, 30, 8))
        assertEquals(comic, Shelf.hero(listOf(photos, comic, film), reading))
        assertEquals(film, Shelf.hero(listOf(photos, film), reading))
        assertEquals(null, Shelf.hero(listOf(photos), reading))
    }

    /** 误点一张缩略图后还回得去；连着误点几次，回到的仍是最早那张 */
    @Test fun placeBeforeStrayTap() {
        fun spot(i: Int, before: Int = -1) = ReadSpot("漫画/$i.jpg", i, 100, 1, before)
        assertEquals(-1, Reader.before(null, 3))
        assertEquals(57, Reader.before(spot(57), 3))
        assertEquals(57, Reader.before(spot(3, before = 57), 5))
        assertEquals(57, Reader.before(spot(0, before = 57), 5)) // 误点的是第一张
        assertEquals(-1, Reader.before(spot(57), 57)) // 就是接着看
        assertEquals(-1, Reader.before(spot(3, before = 57), 57))
        assertEquals(-1, Reader.before(spot(0), 9)) // 才看第一张
        assertEquals(-1, Reader.before(spot(99), 9)) // 已经看完了
    }
}
