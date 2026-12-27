package app.remoteplayer.storage

import app.remoteplayer.i18n.*
import dev.icerock.moko.resources.StringResource

/** 视频字幕外观（设置里选，播放器里应用）。 */
object SubtitleStyle {
    /** 字号档位：占画面高度的比例；Media3 默认 0.0533 */
    val sizes = listOf(0.040f, 0.047f, 0.0533f, 0.062f, 0.072f)
    val sizeTitles get() = listOf(tr(MR.strings.very_small), tr(MR.strings.small), tr(MR.strings.standard), tr(MR.strings.large), tr(MR.strings.very_large))
    /** 播放器面板里五格挤一行，英文用短的 */
    val sizeMarks get() = listOf(tr(MR.strings.size_xs), tr(MR.strings.size_s), tr(MR.strings.size_m), tr(MR.strings.size_l), tr(MR.strings.size_xl))

    enum class Color(private val titleText: StringResource, val argb: Int) {
        WHITE(MR.strings.white_2, 0xFFFFFFFF.toInt()), YELLOW(MR.strings.yellow, 0xFFFFE066.toInt());

        val title get() = tr(titleText)
    }

    enum class Back(private val titleText: StringResource) {
        OUTLINE(MR.strings.black_outline), BOX(MR.strings.translucent_box), SHADOW(MR.strings.shadow_only);

        val title get() = tr(titleText)
    }

    /** 离画面底部的距离（百分比）可选范围 */
    val bottomRange = 2f..30f
}
