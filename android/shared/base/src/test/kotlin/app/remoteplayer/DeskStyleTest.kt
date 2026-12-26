package app.remoteplayer

import app.remoteplayer.music.lyricbar.ColorMath
import app.remoteplayer.music.lyricbar.DeskStyle
import app.remoteplayer.music.lyricbar.Presets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskStyleTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun presetsAreReadable() {
        for (p in Presets.all) {
            val c = if (p.strokeDp > 0) ColorMath.contrast(p.fill, p.stroke) else ColorMath.contrast(p.fill, black)
            assertTrue("${p.title} 对比度 $c 不足 4.5", c >= 4.5)
            val s = DeskStyle(fill = p.fill, stroke = p.stroke, strokeDp = p.strokeDp, bgAlpha = p.bgAlpha)
            assertFalse("${p.title} 不应被判为看不清", ColorMath.mayBeHardToRead(s))
        }
    }

    @Test
    fun contrastExtremes() {
        assertEquals(21.0, ColorMath.contrast(white, black), 0.01)
        assertEquals(1.0, ColorMath.contrast(white, white), 0.01)
    }

    @Test
    fun autoStrokePicksOpposite() {
        assertEquals(black, ColorMath.autoStroke(white))
        assertEquals(black, ColorMath.autoStroke(0xFFFFE066.toInt()))
        assertEquals(white, ColorMath.autoStroke(0xFF111111.toInt()))
        assertEquals(white, ColorMath.autoStroke(0xFF1A1F4D.toInt()))
    }

    @Test
    fun warnsOnLowContrast() {
        // 白字 + 浅灰轮廓
        assertTrue(ColorMath.mayBeHardToRead(DeskStyle(fill = white, stroke = 0xFFDDDDDD.toInt(), strokeDp = 2)))
        // 无轮廓也无底板
        assertTrue(ColorMath.mayBeHardToRead(DeskStyle(fill = white, strokeDp = 0, bgAlpha = 0)))
    }
}
