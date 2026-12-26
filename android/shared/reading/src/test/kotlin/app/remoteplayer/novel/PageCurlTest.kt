package app.remoteplayer.novel

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCurlTest {
    private val w = 1080f
    private val h = 2300f

    private fun at(progress: Float, lift: Float, top: Boolean = false) =
        PageCurl.fold(PageCurl.touch(PageCurl.baseX(progress, w), lift, top, w, h), top, w, h)

    @Test fun `整个翻页过程都折得出来，页不会从左边撕下来`() {
        for (top in listOf(true, false)) for (lift in listOf(0f, 50f, 300f, 1000f, h)) for (i in 1..199) {
            val p = i / 200f
            val f = at(p, lift, top)
            assertNotNull("翻了 $p 抬起 $lift", f)
            // 页角还没过左边三分之一时，左边总有一截贴着
            if (p < 0.6f) assertTrue("翻了 $p 抬起 $lift：${f!!.start1}", f.start1.x >= -1f)
        }
    }

    @Test fun `一点点翻时折痕连着走，不跳`() {
        for (lift in listOf(0f, 200f, 900f)) {
            var last = at(0.05f, lift)!!
            for (i in 51..990) {
                val f = at(i / 1000f, lift)!!
                assertTrue("第 $i 步跳了：${last.control1.x} → ${f.control1.x}", abs(f.control1.x - last.control1.x) < w * 0.03f)
                last = f
            }
        }
    }

    @Test fun `镜像把原来的页角送到折角现在的位置`() {
        val f = at(0.3f, 400f)!!
        val m = f.mirror
        assertEquals(-1f, m.scaleX * m.scaleY - m.skewX * m.skewY, 0.001f)
        val x = m.scaleX * f.corner.x + m.skewX * f.corner.y + m.translateX
        val y = m.skewY * f.corner.x + m.scaleY * f.corner.y + m.translateY
        assertTrue("$x,$y / ${f.touch}", hypot(x - f.touch.x, y - f.touch.y) < 1f)
    }

    @Test fun `翻完时整页都离开了`() {
        val f = at(0.999f, 0f)!!
        assertTrue("${f.control1}", f.control1.x < w * 0.02f && f.start1.x < 0f)
    }

    @Test fun `松手后偏移从现在的样子收到零`() {
        assertEquals(1f, PageCurl.fade(0.3f, 0.3f), 0.001f)
        assertEquals(0f, PageCurl.fade(0f, 0.3f), 0.001f)
        assertEquals(0f, PageCurl.fade(1f, 0.3f), 0.001f)
    }

    @Test fun `横着拿也折得出来`() {
        for (lift in listOf(0f, 120f, 1000f)) for (i in 1..199) assertNotNull(PageCurl.fold(PageCurl.touch(PageCurl.baseX(i / 200f, 2300f), lift, false, 2300f, 1000f), false, 2300f, 1000f))
    }

    @Test fun `平放和没有大小时不折`() {
        assertNull(at(0f, 0f))
        assertNull(PageCurl.fold(CurlPoint(1f, 1f), true, 0f, 0f))
    }
}
