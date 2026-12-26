package app.remoteplayer.storage

/** 视频字幕外观（设置里选，播放器里应用）。 */
object SubtitleStyle {
    /** 字号档位：占画面高度的比例；Media3 默认 0.0533 */
    val sizes = listOf(0.040f, 0.047f, 0.0533f, 0.062f, 0.072f)
    val sizeTitles = listOf("很小", "小", "标准", "大", "很大")

    enum class Color(val title: String, val argb: Int) { WHITE("白色", 0xFFFFFFFF.toInt()), YELLOW("黄色", 0xFFFFE066.toInt()) }

    enum class Back(val title: String) { OUTLINE("黑色描边"), BOX("半透明底"), SHADOW("仅阴影") }

    /** 离画面底部的距离（百分比）可选范围 */
    val bottomRange = 2f..30f
}
