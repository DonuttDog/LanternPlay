package app.remoteplayer

import app.remoteplayer.ui.video.pipAspect
import app.remoteplayer.ui.video.pipSourceRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PipTest {
    @Test fun aspectFollowsVideoWithinSystemLimits() {
        assertEquals(1920 to 1080, pipAspect(1920, 1080))
        assertEquals(1080 to 1920, pipAspect(1080, 1920)) // 竖屏视频
        // 不知道画面大小（还没解码出第一帧）
        assertEquals(16 to 9, pipAspect(0, 0))
        // 超宽、超高的画面卡在系统允许的 2.39:1 和 1:2.39
        assertEquals(239 to 100, pipAspect(3000, 1000))
        assertEquals(100 to 239, pipAspect(1000, 3000))
        // 变形视频按像素宽高比算显示宽度：720×576 的 16:9 PAL
        assertEquals(1024 to 576, pipAspect(720, 576, pixelRatio = 1.4222f))
    }

    @Test fun sourceRectIsTheLetterboxedPicture() {
        // 竖着拿手机放横屏视频：上下留黑边
        assertArrayEquals(intArrayOf(0, 690, 1080, 1297), pipSourceRect(0, 0, 1080, 1988, 16 to 9))
        // 横屏放 4:3：左右留黑边
        assertArrayEquals(intArrayOf(274, 0, 1714, 1080), pipSourceRect(0, 0, 1988, 1080, 4 to 3))
    }
}
