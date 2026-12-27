package app.remoteplayer

import app.remoteplayer.util.Format
import app.remoteplayer.util.ZoomPan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomPanTest {
    init { ChineseTexts.use() }

    @Test fun fitKeepsRatioAndDoesNotEnlarge() {
        assertEquals(1000f to 500f, ZoomPan.fit(4000, 2000, 1000f, 800f))
        assertEquals(100f to 50f, ZoomPan.fit(100, 50, 1000f, 800f))
        assertEquals(0f to 0f, ZoomPan.fit(0, 50, 1000f, 800f))
    }

    @Test fun zoomKeepsPointUnderCursor() {
        val z = ZoomPan().zoom(2f, 100f, 50f, 1000f, 800f, 1000f, 800f, 8f)
        assertEquals(2f, z.scale, 0.001f)
        // 光标下的图片点：(p - offset) / scale 缩放前后不变
        assertEquals(100f, (100f - z.x) / z.scale, 0.01f)
        assertEquals(50f, (50f - z.y) / z.scale, 0.01f)
    }

    @Test fun clampKeepsImageInside() {
        val z = ZoomPan(2f).pan(9999f, 9999f, 1000f, 300f, 1000f, 800f)
        assertEquals(500f, z.x, 0.01f)
        assertEquals(0f, z.y, 0.01f) // 放大后仍比窗口矮：保持居中
        assertFalse(z.zoom(0.1f, 0f, 0f, 1000f, 300f, 1000f, 800f, 8f).zoomed)
    }

    @Test fun edgeHandsOverToPager() {
        // 放大两倍：图片宽 2000，窗口 1000，最多能左右移 500
        val mid = ZoomPan(2f, 0f, 0f)
        assertFalse(mid.atEdge(10f, 1000f, 1000f))
        assertFalse(mid.atEdge(-10f, 1000f, 1000f))
        val left = ZoomPan(2f, 500f, 0f) // 看到了图片左边
        assertTrue(left.atEdge(10f, 1000f, 1000f)) // 再往右拖 → 上一页
        assertFalse(left.atEdge(-10f, 1000f, 1000f))
        val right = ZoomPan(2f, -500f, 0f)
        assertTrue(right.atEdge(-10f, 1000f, 1000f)) // 再往左拖 → 下一页
        // 横向放得下（竖长图放大一点）：两边都算到头
        assertTrue(ZoomPan(1.5f).atEdge(-10f, 400f, 1000f))
    }

    @Test fun quickScaleIsExponential() {
        assertEquals(2f, ZoomPan.quickScale(1f, 300f, 300f, 8f), 0.001f)
        assertEquals(4f, ZoomPan.quickScale(1f, 600f, 300f, 8f), 0.001f)
        assertEquals(1f, ZoomPan.quickScale(2f, -300f, 300f, 8f), 0.001f)
        assertEquals(1f, ZoomPan.quickScale(1f, -900f, 300f, 8f), 0.001f) // 不小于适应屏幕
        assertEquals(8f, ZoomPan.quickScale(1f, 9000f, 300f, 8f), 0.001f)
    }

    @Test fun counts() {
        assertEquals("3 个视频 · 2 个文件夹", Format.counts(3, 0, 0, 2))
        assertEquals("1 首歌 · 12 张图片", Format.counts(0, 1, 12, 0))
        assertEquals("空文件夹", Format.counts(0, 0, 0, 0))
        val books = app.remoteplayer.data.FolderEntry("书", "书", books = 3)
        assertEquals("3 本小说（没有显示）", Format.counts(books))
        assertEquals("3 本小说", Format.counts(books, books = true))
        assertEquals("1 个视频", Format.counts(books.copy(videos = 1)))
        assertEquals("2 个说明类文本", Format.counts(books.copy(books = 0, notes = 2), books = true))
        assertEquals("3 本小说", Format.counts(books.copy(notes = 2), books = true))
    }
}
