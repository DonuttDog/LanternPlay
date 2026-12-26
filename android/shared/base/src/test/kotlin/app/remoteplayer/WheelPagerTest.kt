package app.remoteplayer

import app.remoteplayer.util.WheelPager
import org.junit.Assert.assertEquals
import org.junit.Test

class WheelPagerTest {
    private val w = WheelPager()
    /** 每隔 [step] 毫秒滚一次，返回一共翻了几页 */
    private fun roll(from: Long, step: Long, vararg d: Float) = d.withIndex().sumOf { (i, v) -> w.scroll(v, from + i * step) }

    @Test fun oneNotchOnePage() {
        assertEquals(1, w.scroll(1f, 0))
        assertEquals(1, w.scroll(1f, 400))
        assertEquals(-1, w.scroll(-1f, 800))
    }

    @Test fun quickSpinTurnsOnce() {
        assertEquals("一下拨过五格", 1, roll(0, 40, 1f, 1f, 1f, 1f, 1f))
        assertEquals("系统把几格并成一次", 1, w.scroll(3f, 1000))
    }

    @Test fun keepRollingKeepsTurning() = assertEquals("连着拨两秒", 7, roll(0, 100, *FloatArray(20) { 1f }))

    @Test fun touchpadSwipeTurnsOnce() {
        // 划一下：手指带着走 0.2 秒，之后惯性越来越慢，再拖 1.2 秒
        val swipe = FloatArray(12) { 0.4f } + FloatArray(75) { 0.4f * (1 - it / 75f) }
        assertEquals(1, roll(0, 16, *swipe))
        assertEquals("停一下再划，又是一页", 1, roll(2000, 16, *swipe))
    }

    @Test fun reverseWorksAtOnce() {
        assertEquals(1, w.scroll(1f, 0))
        assertEquals("翻过头了马上往回拨", -1, w.scroll(-1f, 60))
    }

    @Test fun tinyMovesDoNothing() {
        assertEquals("手搭在触控板上蹭了一下", 0, roll(0, 16, 0.1f, 0.1f, 0.1f))
        assertEquals("隔了一会儿的不攒在一起", 0, roll(1000, 16, 0.4f, 0.4f))
        assertEquals("高精度滚轮拨一格", 1, roll(2000, 10, *FloatArray(8) { 0.125f }))
    }
}
