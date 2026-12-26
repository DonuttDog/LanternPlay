package app.remoteplayer.util

/**
 * 看图时的缩放和平移（纯计算，两端共用）。
 * [scale]=1 表示适应窗口；[x]、[y] 是图片中心相对窗口中心的偏移，单位像素。
 */
data class ZoomPan(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    val zoomed: Boolean get() = scale > 1.01f

    /** 以 ([px], [py])（相对窗口中心）为定点缩放 [factor] 倍。fit* 是适应窗口时的图片尺寸 */
    fun zoom(factor: Float, px: Float, py: Float, fitW: Float, fitH: Float, boxW: Float, boxH: Float, max: Float): ZoomPan {
        val s = (scale * factor).coerceIn(1f, max.coerceAtLeast(1f))
        val k = s / scale
        return ZoomPan(s, px - (px - x) * k, py - (py - y) * k).clamp(fitW, fitH, boxW, boxH)
    }

    fun pan(dx: Float, dy: Float, fitW: Float, fitH: Float, boxW: Float, boxH: Float) =
        copy(x = x + dx, y = y + dy).clamp(fitW, fitH, boxW, boxH)

    /**
     * 横向往 [dx] 方向拖时图片已经到头（放大后看到了这一侧的边，或者横向本来就放得下）。
     * 这时的横向滑动交给翻页。
     */
    fun atEdge(dx: Float, fitW: Float, boxW: Float): Boolean {
        val mx = ((fitW * scale - boxW) / 2).coerceAtLeast(0f)
        return if (dx > 0) x >= mx - 0.5f else x <= -mx + 0.5f
    }

    /** 图片比窗口小的方向居中，大的方向不让边缘离开窗口边 */
    fun clamp(fitW: Float, fitH: Float, boxW: Float, boxH: Float): ZoomPan {
        val mx = ((fitW * scale - boxW) / 2).coerceAtLeast(0f)
        val my = ((fitH * scale - boxH) / 2).coerceAtLeast(0f)
        return copy(x = x.coerceIn(-mx, mx), y = y.coerceIn(-my, my))
    }

    companion object {
        /**
         * 单指缩放（双击后不松手上下拖）：从 [start] 倍开始，往下拖放大、往上拖缩小，
         * 每拖 [perDouble] 像素变为两倍（指数变化，和 Google 地图、相册的手感一致）。
         */
        fun quickScale(start: Float, dy: Float, perDouble: Float, max: Float): Float =
            (start * Math.pow(2.0, (dy / perDouble).toDouble()).toFloat()).coerceIn(1f, max.coerceAtLeast(1f))

        /** 把 w×h 的图放进窗口的尺寸；[enlarge]=false 时小图不放大 */
        fun fit(w: Int, h: Int, boxW: Float, boxH: Float, enlarge: Boolean = false): Pair<Float, Float> {
            if (w <= 0 || h <= 0 || boxW <= 0 || boxH <= 0) return 0f to 0f
            val k = minOf(boxW / w, boxH / h, if (enlarge) Float.MAX_VALUE else 1f)
            return w * k to h * k
        }
    }
}
