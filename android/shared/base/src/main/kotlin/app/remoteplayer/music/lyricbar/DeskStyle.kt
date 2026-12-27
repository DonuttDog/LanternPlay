package app.remoteplayer.music.lyricbar

import app.remoteplayer.text.*
import kotlin.math.pow

/** 桌面歌词的完整样式（颜色为 ARGB Int） */
data class DeskStyle(
    val fill: Int = Presets.CLASSIC.fill,
    val stroke: Int = Presets.CLASSIC.stroke,
    val strokeDp: Int = Presets.CLASSIC.strokeDp,
    /** 文字不透明度 30..100 */
    val textAlpha: Int = 100,
    /** 底板不透明度 0..70 */
    val bgAlpha: Int = Presets.CLASSIC.bgAlpha,
    val sizeSp: Int = 20,
    val twoLines: Boolean = false,
    val alignStart: Boolean = false,
)

/** 预设：每一套的文字与轮廓（或底板）对比度都 ≥ 4.5，保证在亮、暗背景上都看得清 */
data class DeskPreset(val id: String, private val name: Say, val fill: Int, val stroke: Int, val strokeDp: Int, val bgAlpha: Int) {
    val title get() = say(name)
}

object Presets {
    val CLASSIC = DeskPreset("classic", Say.CLASSIC_WHITE, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 2, 0)
    val all = listOf(
        CLASSIC,
        DeskPreset("amber", Say.WARM_YELLOW, 0xFFFFE066.toInt(), 0xFF3A2A00.toInt(), 2, 0),
        DeskPreset("indigo", Say.INDIGO, 0xFFC9D1FF.toInt(), 0xFF1A1F4D.toInt(), 2, 0),
        DeskPreset("mint", Say.MINT, 0xFF8CF5CB.toInt(), 0xFF0B3D2E.toInt(), 2, 0),
        DeskPreset("coral", Say.CORAL, 0xFFFF8A80.toInt(), 0xFF3B0A0A.toInt(), 2, 0),
        DeskPreset("ink", Say.BLACK_ON_WHITE, 0xFF111111.toInt(), 0xFFFFFFFF.toInt(), 2, 0),
        DeskPreset("panel", Say.BACKDROP, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0, 50),
    )
    const val CUSTOM = "custom"

    /** 可选的文字颜色 */
    val fills = listOf(
        0xFFFFFFFF, 0xFFFFE066, 0xFFFFB74D, 0xFFFF8A80, 0xFFF8BBD0, 0xFFC9D1FF,
        0xFF81D4FA, 0xFF8CF5CB, 0xFFAED581, 0xFFB0BEC5, 0xFF111111, 0xFF1A1F4D,
    ).map { it.toInt() }

    /** 可选的轮廓颜色（另有「自动」和「无」） */
    val strokes = listOf(
        0xFF000000, 0xFFFFFFFF, 0xFF3A2A00, 0xFF1A1F4D, 0xFF0B3D2E, 0xFF3B0A0A, 0xFF424242,
    ).map { it.toInt() }
}

object ColorMath {
    /** WCAG 相对亮度 */
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    /** WCAG 对比度 1..21 */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** 按文字颜色自动选黑或白轮廓（选对比度更高的那个） */
    fun autoStroke(fill: Int): Int {
        val black = 0xFF000000.toInt(); val white = 0xFFFFFFFF.toInt()
        return if (contrast(fill, black) >= contrast(fill, white)) black else white
    }

    /** 这个样式是否可能看不清：有轮廓看轮廓对比度，没轮廓看有没有足够的底板 */
    fun mayBeHardToRead(s: DeskStyle): Boolean = when {
        s.strokeDp > 0 -> contrast(s.fill, s.stroke) < 3.0
        else -> s.bgAlpha < 35 || contrast(s.fill, 0xFF000000.toInt()) < 4.5
    }
}
