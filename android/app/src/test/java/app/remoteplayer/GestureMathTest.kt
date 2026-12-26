package app.remoteplayer

import app.remoteplayer.ui.video.GestureMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureMathTest {
    @Test fun seek() {
        assertEquals(120_000L, GestureMath.seekSpanMs(0)) // 不知道时长：整屏 2 分钟
        assertEquals(90_000L, GestureMath.seekSpanMs(200_000)) // 短片至少 1.5 分钟
        assertEquals(360_000L, GestureMath.seekSpanMs(1_440_000)) // 24 分钟：整屏 6 分钟
        assertEquals(600_000L, GestureMath.seekSpanMs(7_200_000)) // 长片最多 10 分钟
        assertEquals(60_000L + 180_000L, GestureMath.seekTarget(60_000, 500f, 1000f, 1_440_000)) // 半屏 = 3 分钟
        assertEquals(0L, GestureMath.seekTarget(60_000, -1000f, 1000f, 1_440_000)) // 不拖到开头之前
        assertEquals(1_440_000L, GestureMath.seekTarget(1_400_000, 1000f, 1000f, 1_440_000)) // 不拖过结尾
    }

    @Test fun levelAndZoom() {
        assertEquals(1f, GestureMath.level(0.5f, -1000f, 1000f, 0f), 0f) // 往上滑到顶
        assertEquals(0.01f, GestureMath.level(0.5f, 1000f, 1000f, 0.01f), 0f) // 亮度不降到全黑
        assertEquals(0.75f, GestureMath.level(0.5f, -200f, 1000f, 0f), 1e-6f)
        assertEquals(0f, GestureMath.panLimit(1f, 1000f), 0f)
        assertEquals(500f, GestureMath.panLimit(2f, 1000f), 0f)
        assertEquals(4f, GestureMath.clampZoom(9f), 0f); assertEquals(1f, GestureMath.clampZoom(0.5f), 0f)
        assertTrue(GestureMath.snapBack(1.04f)); assertFalse(GestureMath.snapBack(1.2f))
    }

    @Test fun doubleTapSides() {
        assertEquals(-1, GestureMath.side(0f, 900f)); assertEquals(-1, GestureMath.side(299f, 900f))
        assertEquals(0, GestureMath.side(300f, 900f)); assertEquals(0, GestureMath.side(600f, 900f))
        assertEquals(1, GestureMath.side(601f, 900f)); assertEquals(1, GestureMath.side(900f, 900f))
    }
}
