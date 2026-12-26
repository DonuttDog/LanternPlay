package app.remoteplayer

import app.remoteplayer.ui.components.FastScrollMath
import app.remoteplayer.ui.components.ScrollSpot
import app.remoteplayer.ui.components.nameOfKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastScrollTest {
    private fun spot(total: Int, first: Int, visible: Int = 10, frac: Float = 0f) = ScrollSpot(total, first, frac, visible, null)

    @Test fun onlyLongListsGetAThumb() {
        assertFalse(FastScrollMath.worth(spot(30, 0))) // 三屏以内用手指滑就够了
        assertTrue(FastScrollMath.worth(spot(31, 0)))
        assertFalse(FastScrollMath.worth(spot(100, 0, visible = 0))) // 还没排版出来
    }

    @Test fun thumbPositionAndJumpTargetAgree() {
        assertEquals(0f, FastScrollMath.fraction(spot(110, 0)), 0f)
        assertEquals(1f, FastScrollMath.fraction(spot(110, 100)), 0f) // 最后一屏
        assertEquals(0.5f, FastScrollMath.fraction(spot(110, 50)), 0.001f)
        assertEquals(50, FastScrollMath.target(spot(110, 0), 0.5f))
        assertEquals(100, FastScrollMath.target(spot(110, 0), 1f))
        assertEquals(0, FastScrollMath.target(spot(110, 0), -0.3f))
    }

    @Test fun bubbleShowsTheFileName() {
        assertEquals("第12集", nameOfKey("f:剧集/第12集.mkv"))
        assertEquals("合集 A", nameOfKey("d:视频/合集 A"))
        assertEquals("001", nameOfKey("i:漫画/001.jpg"))
        assertEquals(".hidden", nameOfKey("f:a/.hidden")) // 只有扩展名的文件名不切掉
        assertNull(nameOfKey("h:VIDEO")) // 小标题、最近列表没有名字
        assertNull(nameOfKey(42L))
    }
}
