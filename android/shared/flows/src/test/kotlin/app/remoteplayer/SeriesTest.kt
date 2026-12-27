package app.remoteplayer

import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextUp
import app.remoteplayer.data.Root
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.Watching
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.Repeat
import app.remoteplayer.util.Series
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {
    init { ChineseTexts.use() }

    private fun next(cur: String, vararg names: String) = Series.of(names.map { "剧/$it" })?.next("剧/$cur")?.removePrefix("剧/")

    @Test fun 各种写法都找得到下一集() {
        assertEquals("Show.S01E10.mkv", next("Show.S01E09.mkv", "Show.S01E10.mkv", "Show.S01E09.mkv", "Show.S01E01.mkv"))
        assertEquals("Show.S02E01.1080p.mkv", next("Show.S01E02.1080p.mkv", "Show.S01E01.1080p.mkv", "Show.S01E02.1080p.mkv", "Show.S02E01.1080p.mkv"))
        assertEquals("山海 第十一集.mp4", next("山海 第十集.mp4", "山海 第九集.mp4", "山海 第十集.mp4", "山海 第十一集.mp4"))
        assertEquals("山海 第二季第1集.mp4", next("山海 第一季第2集.mp4", "山海 第一季第1集.mp4", "山海 第一季第2集.mp4", "山海 第二季第1集.mp4"))
        assertEquals("[组][某片][02][1080P].mkv", next("[组][某片][01][1080P].mkv", "[组][某片][01][1080P].mkv", "[组][某片][02][1080P].mkv"))
        assertEquals("EP03.mp4", next("EP02.mp4", "EP01.mp4", "EP02.mp4", "EP03.mp4"))
        assertEquals("10.mp4", next("9.mp4", "1.mp4", "10.mp4", "8.mp4", "9.mp4", "2.mp4", "3.mp4", "4.mp4"))
        assertEquals("[组] 某片 - 03 [WebRip 1080p].mkv", next("[组] 某片 - 02 [WebRip 1080p].mkv", "[组] 某片 - 01 [WebRip 1080p].mkv", "[组] 某片 - 02 [WebRip 1080p].mkv", "[组] 某片 - 03 [WebRip 1080p].mkv"))
    }

    @Test fun 最后一集没有下一集_另一部剧不算() {
        assertNull(next("甲 第2集.mp4", "甲 第1集.mp4", "甲 第2集.mp4", "乙 第1集.mp4", "乙 第3集.mp4"))
        assertEquals("乙 第3集.mp4", next("乙 第1集.mp4", "甲 第1集.mp4", "甲 第2集.mp4", "乙 第1集.mp4", "乙 第3集.mp4"))
    }

    @Test fun 放电影的文件夹不是连续剧() {
        assertNull(Series.of(listOf("星际穿越.mkv", "盗梦空间.2010.1080p.mkv", "八佰.mkv")))
        assertNull(Series.of(listOf("速度与激情7.mkv", "速度与激情8.mkv")))
        assertNull(Series.of(listOf("某侠 1 (2001).mkv", "某侠 2 (2004).mkv", "某侠 3 (2007).mkv")))
        assertNull(Series.of(listOf("VID_20240101_101010.mp4", "VID_20240102_101010.mp4", "VID_20240103_101010.mp4")))
        assertNull(Series.of(listOf("300.mkv", "12.mkv", "28.mkv")))
    }

    @Test fun 按钮接着最近看的那一集() {
        val eps = (1..5).map { "剧/第${it}集.mp4" }
        assertNull(Series.resume(eps, emptyMap(), null))
        assertEquals("剧/第3集.mp4" to "第 3 集", Series.resume(eps, mapOf(eps[1] to 5L, eps[2] to 9L), null))
        assertEquals("剧/第4集.mp4" to "第 4 集", Series.resume(eps, mapOf(eps[0] to 5L), NextUp(eps[3], 8)))
        assertEquals("剧/第1集.mp4" to "第 1 集", Series.resume(eps, mapOf(eps[0] to 10L), NextUp(eps[3], 8)))
        assertNull(Series.resume(listOf("甲.mkv", "乙.mkv"), mapOf("甲.mkv" to 5L), null))
    }

    private val root = Root.of("a")
    private fun going(w: List<Watching>, next: Map<String, NextUp>, off: Map<String, Long> = emptyMap(), hidden: Set<String> = emptySet()) =
        Shelf.home(hidden::contains, w, emptyMap(), emptyMap(), emptyList(), off, 0, next).going

    @Test fun 看完一集首页列下一集() {
        val old = Watching(root, "剧/第1集.mp4", 300, 1000, 5)
        val next = mapOf(root.itemKey("剧") to NextUp("剧/第4集.mp4", 9))
        val g = going(listOf(old), next)
        assertEquals("剧/第4集.mp4", g.first().path)
        assertEquals(MediaType.VIDEO, g.first().type)
        assertEquals(Shelf.NEXT, g.first().note)
        assertNull(g.first().progress)
        // 之后又看了别的一集：不再提下一集
        assertEquals(listOf("剧/第1集.mp4"), going(listOf(old.copy(updated = 12)), next).map { it.path })
        // 下一集已经看了一半：只列一次，用它自己的进度
        val half = going(listOf(old, Watching(root, "剧/第4集.mp4", 500, 1000, 2)), next)
        assertEquals(listOf("剧/第4集.mp4", "剧/第1集.mp4"), half.map { it.path })
        assertEquals(0.5f, half.first().progress)
        // 离线看完、还不知道下一集：先不列
        assertTrue(going(emptyList(), mapOf(root.itemKey("剧") to NextUp("", 9, "剧/第3集.mp4"))).isEmpty())
        // 移除过、私密库的不出现
        assertTrue(going(emptyList(), next, off = mapOf(root.itemKey("剧/第4集.mp4") to 10L)).isEmpty())
        assertTrue(going(emptyList(), next, hidden = setOf("a")).isEmpty())
    }

    @Test fun 自己排过的队列才记成改过() {
        val q = PlayQueue.of(listOf(1, 2, 3), 0, false, Repeat.OFF)
        assertFalse(q.edited)
        assertFalse(q.next().withShuffle(true).copy(repeat = Repeat.ALL).filter { it != 2 }.edited)
        assertTrue(q.add(listOf(9), next = true).edited)
        assertTrue(q.remove(1).edited)
        assertTrue(q.move(0, 2).next().edited)
        assertTrue(PlayQueue<Int>().add(listOf(1), next = false).edited)
        assertFalse(PlayQueue.of(listOf(4), 0, false, Repeat.OFF).edited)
    }
}
