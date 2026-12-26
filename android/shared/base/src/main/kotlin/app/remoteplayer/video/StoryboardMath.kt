package app.remoteplayer.video

import kotlinx.serialization.Serializable

/** 电脑端 /api/storyboard 的描述：每 [interval] 秒一帧，按 [cols]×[rows] 拼成若干张图。 */
@Serializable
data class StoryboardInfo(
    val interval: Double,
    val cols: Int,
    val rows: Int,
    val tileW: Int,
    val tileH: Int,
    val count: Int,
    val images: Int,
)

/** 帧在拼图中的位置 */
data class Tile(val frame: Int, val image: Int, val col: Int, val row: Int)

object StoryboardMath {
    /** 时间（毫秒）对应的帧：帧序号 = 时间 / 间隔，限制在 [0, count-1]。 */
    fun locate(info: StoryboardInfo, ms: Long): Tile {
        val per = (info.cols * info.rows).coerceAtLeast(1)
        val last = (info.count - 1).coerceAtLeast(0)
        val frame = if (info.interval <= 0) 0 else (ms.coerceAtLeast(0) / (info.interval * 1000)).toInt().coerceIn(0, last)
        val inImage = frame % per
        return Tile(frame, frame / per, inImage % info.cols, inImage / info.cols)
    }
}
