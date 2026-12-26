package app.remoteplayer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleTest {
    @Test fun mixEnds() {
        assertEquals(0xFF000000, Palette.mix(0xFF000000, 0xFFFFFFFF, 0.0))
        assertEquals(0xFFFFFFFF, Palette.mix(0xFF000000, 0xFFFFFFFF, 1.0))
        assertEquals(0xFF7F7F7F, Palette.mix(0xFF000000, 0xFFFFFFFF, 0.5))
    }

    @Test fun hslRoundTrip() {
        for (c in listOf(0xFFE8A15A, 0xFF24457A, 0xFFB9A8FF, 0xFF4A5CF5, 0xFF808080)) {
            val (h, s, l) = Palette.hsl(c)
            assertEquals(c, Palette.fromHsl(h, s, l))
        }
    }

    @Test fun dominantPicksSaturatedHue() {
        // 大片灰 + 一块橙色：应该挑出橙色
        val px = IntArray(400) { if (it < 300) 0xFF777777.toInt() else 0xFFE07020.toInt() }
        val d = assertNotNullAndGet(Palette.dominant(px))
        val (h, _, _) = Palette.hsl(d)
        assertTrue("hue $h", h in 0.04..0.1)
    }

    @Test fun greyCoverHasNoAccent() {
        assertNull(Palette.dominant(IntArray(100) { 0xFF777777.toInt() }))
        assertNull(Palette.accentFrom(0xFF808080, true))
    }

    @Test fun accentReadableOnBothThemes() {
        val (_, _, ld) = Palette.hsl(Palette.accentFrom(0xFF203080, true)!!)
        val (_, _, ll) = Palette.hsl(Palette.accentFrom(0xFF203080, false)!!)
        assertTrue(ld > 0.6 && ll < 0.45)
    }

    /** 正文对底色和各层卡片、强调色按钮上的字，都要够 WCAG AA 的 4.5 */
    @Test fun textIsReadableOnEveryLayer() {
        for (dark in listOf(true, false)) {
            val p = Palette(Style.seeds(dark), dark)
            for (layer in listOf(p.background, p.containerLow, p.container, p.containerHigh)) {
                assertContrast(p.onBackground, layer)
                assertContrast(p.onSurfaceVariant, layer)
            }
            for (layer in listOf(p.background, p.container)) assertContrast(p.primary, layer)
            assertContrast(p.onPrimary, p.primary)
            assertContrast(p.onPrimaryContainer, p.primaryContainer)
            assertContrast(p.onSecondaryContainer, p.secondaryContainer)
        }
    }

    private fun assertContrast(a: Long, b: Long) {
        fun lum(c: Long): Double {
            fun ch(s: Int): Double = (((c shr s) and 0xFF) / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
        }
        val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
        val r = (hi + 0.05) / (lo + 0.05)
        assertTrue("%06X / %06X = %.2f".format(a and 0xFFFFFF, b and 0xFFFFFF, r), r >= 4.5)
    }

    private fun assertNotNullAndGet(v: Long?): Long { assertNotNull(v); return v!! }
}
