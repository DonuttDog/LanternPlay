package app.remoteplayer

import app.remoteplayer.util.Lyrics
import app.remoteplayer.util.Shuffle
import app.remoteplayer.util.SpeedGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LrcTest {
    @Test
    fun parsesMultipleTagsOffsetAndTranslations() {
        val lrc = """
            [ti:测试]
            [offset:+500]
            [00:01.00]第一句
            [00:01.00]First line
            [00:05.5][00:20.123]重复句
            [01:02.03]最后
        """.trimIndent()
        val l = Lyrics.parse(lrc)
        assertTrue(l.synced)
        assertEquals(listOf(500L, 5000L, 19623L, 61530L), l.lines.map { it.timeMs })
        assertEquals("第一句\nFirst line", l.lines[0].text)
        assertEquals("重复句", l.lines[2].text)
        assertEquals(-1, l.indexAt(100))
        assertEquals(0, l.indexAt(600))
        assertEquals(1, l.indexAt(19000))
        assertEquals(3, l.indexAt(999_999))
    }

    @Test
    fun plainTextLyricsAreUnsynced() {
        val l = Lyrics.parse("没有时间轴\n第二行")
        assertFalse(l.synced)
        assertEquals(2, l.lines.size)
        assertEquals(-1, l.indexAt(1000))
    }
}

class ShuffleTest {
    @Test
    fun eachRoundIsAPermutation() {
        repeat(200) { seed ->
            val o = Shuffle.order(20, random = Random(seed))
            assertEquals((0 until 20).toSet(), o.toSet())
            assertEquals(20, o.size)
        }
    }

    @Test
    fun startsWithChosenTrack() {
        repeat(50) { seed -> assertEquals(7, Shuffle.order(10, first = 7, random = Random(seed))[0]) }
    }

    @Test
    fun newRoundNeverStartsWithLastTrack() {
        repeat(500) { seed ->
            val o = Shuffle.order(5, avoidFirst = 3, random = Random(seed))
            assertNotEquals(3, o[0])
            assertEquals((0 until 5).toSet(), o.toSet())
        }
        assertEquals(listOf(0), Shuffle.order(1, avoidFirst = 0))
    }
}

class SpeedGestureTest {
    private fun g() = SpeedGesture(stepPx = 100f, lockPx = 80f)

    @Test
    fun holdIsTwoXAndReleaseRestoresOne() {
        val s = g()
        assertEquals(2f, s.begin().speed)
        assertEquals(2f, s.move(40f, 0f).speed) // 不足一档
        assertEquals(1f, s.end())
        assertFalse(s.locked)
    }

    @Test
    fun horizontalStepsChangeSpeed() {
        val s = g()
        s.begin()
        assertEquals(1.5f, s.move(-120f, 0f).speed)
        assertEquals(1.5f, s.move(-900f, 0f).speed) // 左侧到底
        assertEquals(2.5f, s.move(110f, 0f).speed)
        assertEquals(3f, s.move(210f, 0f).speed)
        assertEquals(5f, s.move(320f, 0f).speed)
        assertEquals(10f, s.move(420f, 0f).speed)
        assertEquals(10f, s.move(2000f, 0f).speed)
        assertTrue(s.move(150f, 0f).changed)
    }

    @Test
    fun swipeUpLocksAndNextHoldStartsFromTwo() {
        val s = g()
        s.begin()
        s.move(210f, 0f)
        val armed = s.move(210f, -100f)
        assertTrue(armed.lockArmed)
        assertEquals(3f, s.end())
        assertTrue(s.locked)
        // 再次按住：从 2× 开始
        assertEquals(2f, s.begin().speed)
        // 不上滑直接松手：解除锁定
        assertEquals(1f, s.end())
        assertFalse(s.locked)
    }

    @Test
    fun movingBackDownDisarmsLock() {
        val s = g()
        s.begin()
        s.move(0f, -100f)
        assertFalse(s.move(0f, -10f).lockArmed)
        assertEquals(1f, s.end())
    }

    @Test
    fun labels() {
        assertEquals("2×", SpeedGesture.label(2f))
        assertEquals("1.5×", SpeedGesture.label(1.5f))
        assertEquals("10×", SpeedGesture.label(10f))
        assertEquals("1.25×", SpeedGesture.label(1.25f)) // 以前写成 1.3×
        assertEquals("0.75×", SpeedGesture.label(0.75f))
    }
}
