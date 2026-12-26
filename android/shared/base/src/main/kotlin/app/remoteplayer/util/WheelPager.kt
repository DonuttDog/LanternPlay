package app.remoteplayer.util

import kotlin.math.abs

/**
 * 电脑看漫画时滚轮翻页：拨一下、在触控板上划一下，只翻一页。
 *
 * 鼠标滚轮一格是 1，拨快了一下有好几格；触控板和高精度滚轮一次只来一点点，手离开后还有惯性，要拖上一秒多。
 * 所以攒够一格才翻，翻过以后等它停下来（[QUIET_MS] 没有动静）才算下一次。
 * 一格一格地一直拨鼠标滚轮时不用停，每 [REPEAT_MS] 翻一页。
 */
class WheelPager {
    private var sum = 0f
    private var lastAt = Long.MIN_VALUE / 2
    private var turnedAt = Long.MIN_VALUE / 2
    /** 这一下已经翻过了；0 表示还没有，否则是往哪边翻的 */
    private var turned = 0

    /** 滚了 [delta]（往下为正）。返回 1 下一页、-1 上一页、0 不翻 */
    fun scroll(delta: Float, now: Long): Int {
        if (delta == 0f) return 0
        val dir = if (delta > 0) 1 else -1
        // 停过了，或者换了方向：算新的一下
        if (now - lastAt >= QUIET_MS || turned == -dir) { sum = 0f; turned = 0 }
        lastAt = now
        if (sum * delta < 0) sum = 0f
        if (turned != 0) {
            if (abs(delta) < NOTCH || now - turnedAt < REPEAT_MS) return 0
            sum = 0f
        }
        sum += delta
        if (abs(sum) < NOTCH) return 0
        sum = 0f; turned = dir; turnedAt = now
        return dir
    }

    companion object {
        /** 触控板的惯性每十几毫秒来一次，停这么久就是真的停了 */
        const val QUIET_MS = 160L
        const val REPEAT_MS = 300L
        /** 差一点点也算一格：小数加起来到不了整的 1 */
        private const val NOTCH = 0.99f
    }
}
