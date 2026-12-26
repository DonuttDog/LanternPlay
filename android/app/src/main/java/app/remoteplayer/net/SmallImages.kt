package app.remoteplayer.net

import app.remoteplayer.util.MediaExts

/** 不在家时看图，哪些先要电脑压小的、压到多宽（纯函数，便于测试） */
object SmallImages {
    /** 电脑端认的几档宽度（media.ViewWidths） */
    val WIDTHS = listOf(1080, 1440, 2048)
    /** 小于这么大的直接取原图：省不了多少，放大还得再取一次 */
    private const val WORTH = 300_000L
    /** 可能会动的不压 */
    private val MOVING = setOf(".gif", ".webp")

    /** 不在家时要多宽；返回 null 表示直接取原图。屏幕比最大一档还宽也取原图 */
    fun width(path: String, size: Long, screenPx: Int): Int? =
        if (size < WORTH || MediaExts.ext(path) in MOVING) null else WIDTHS.firstOrNull { it >= screenPx }

    /** 现在要不要换成原图：放大了，或者横屏、旋转后显示得比取到的宽不少。[got] 比 [asked] 窄说明没缩小过，不放大就不用换 */
    fun wantFull(zoomed: Boolean, shownPx: Float, got: Float, asked: Int): Boolean =
        zoomed || (got >= asked && shownPx > got * 1.3f)
}
