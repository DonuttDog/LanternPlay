package app.remoteplayer.novel

import app.remoteplayer.text.*
import app.remoteplayer.ui.Palette
import app.remoteplayer.ui.Seeds

/** 一种纸：底色、字色和强调色。菜单和面板的颜色都由它混出来，和正文是同一张纸 */
data class Paper(val id: String, private val name: Say, val seeds: Seeds, val dark: Boolean) {
    val title get() = say(name)
    /** 页眉页脚：比正文淡，但在纯黑底上也看得清 */
    val faintInk: Long get() = Palette.mix(seeds.fg, seeds.bg, if (dark) 0.35 else 0.42)
}

object Papers {
    const val CUSTOM = "custom"

    private fun of(id: String, name: Say, bg: Long, fg: Long, accent: Long, dark: Boolean) =
        Paper(
            id, name,
            Seeds(
                bg, fg, accent, if (dark) 0xFF2A1A0A else 0xFFFFFFFF, card = Palette.mix(bg, fg, if (dark) 0.06 else 0.045),
                high = Palette.mix(bg, fg, if (dark) 0.09 else 0.07), dim = Palette.mix(fg, bg, if (dark) 0.3 else 0.34),
            ),
            dark,
        )

    val day = listOf(
        of("paper", Say.PAPER, 0xFFF4ECDC, 0xFF33291C, 0xFF9A5A1C, false),
        of("white", Say.WHITE, 0xFFFBFAF8, 0xFF232323, 0xFF3D5A80, false),
        of("green", Say.SOFT_GREEN, 0xFFDBE7D3, 0xFF26331F, 0xFF3F6B35, false),
        of("grey", Say.GRAY, 0xFFD9D8D4, 0xFF2A2A29, 0xFF5A5148, false),
    )
    val night = listOf(
        of("night", Say.NIGHT, 0xFF15161A, 0xFFB3B0AA, 0xFFFFC04D, true),
        of("black", Say.BLACK, 0xFF000000, 0xFF96938D, 0xFFC98A4C, true),
        of("brown", Say.DARK_BROWN, 0xFF1F1914, 0xFFB9A68C, 0xFFD9A066, true),
    )

    /** 自定义：强调色取字色和底色之间偏字色的一档，任何搭配都看得清 */
    fun custom(bg: Long, fg: Long): Paper {
        val dark = luminance(bg) < 0.35
        val accent = Palette.accentFrom(fg, dark) ?: if (dark) 0xFFFFC04D else 0xFF9A5A1C
        return of(CUSTOM, Say.CUSTOM, bg, fg, accent, dark)
    }

    fun find(id: String, customBg: Long, customFg: Long, night: Boolean): Paper =
        if (id == CUSTOM) custom(customBg, customFg)
        else (this.day + this.night).firstOrNull { it.id == id } ?: if (night) this.night[0] else day[0]

    /** 相对亮度，0 到 1 */
    fun luminance(argb: Long): Double {
        fun ch(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    /** 对比度，1 到 21；正文低于 4.5 就吃力 */
    fun contrast(a: Long, b: Long): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }
}

/** 存成 Int 的颜色变回 0xAARRGGBB */
fun Int.argb(): Long = toLong() and 0xFFFFFFFFL

/** 页眉页脚能放的东西。名字会存盘，不要改 */
enum class PageInfo(private val say: Say) {
    NONE(Say.NOTHING), CHAPTER(Say.CHAPTER_TITLE), TITLE(Say.BOOK_TITLE), PAGE(Say.PAGE_IN_CHAPTER), PROGRESS(Say.PROGRESS_IN_BOOK), CLOCK(Say.TIME_AND_BATTERY);

    val title get() = say(say)

    companion object {
        val HEADER = CHAPTER to CLOCK
        val FOOTER = PAGE to PROGRESS

        fun parse(saved: String, default: Pair<PageInfo, PageInfo>): Pair<PageInfo, PageInfo> {
            val p = saved.split(',').map { n -> entries.firstOrNull { it.name == n } }
            return if (p.size == 2 && p[0] != null && p[1] != null) p[0]!! to p[1]!! else default
        }
    }
}
