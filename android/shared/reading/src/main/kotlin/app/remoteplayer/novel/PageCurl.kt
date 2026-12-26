package app.remoteplayer.novel

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 仿真翻页的几何。CurlPoint、CurlMirror、CurlFrame、PageCurl.fold 移植自 Legado with MD3 的 PageCurlGeometry
// （https://github.com/HapeLee/legado-with-MD3，提交 4c55607，GPL-3.0），那份又来自 Legado 的 SimulationPageDelegate。
// 去掉了把折角收回页内的那段修正：它在折角离开页面的那一帧会跳一下，这里由 PageCurl.touch 先保证不会撕离左边。

data class CurlPoint(val x: Float, val y: Float) {
    val isFinite: Boolean get() = x.isFinite() && y.isFinite()
}

/** 以折线为轴的镜像，画翻起来的纸背用 */
data class CurlMirror(val scaleX: Float, val skewX: Float, val skewY: Float, val scaleY: Float, val translateX: Float, val translateY: Float)

/** 折成某个样子时的各个点：[touch] 是被拎起来的页角现在的位置，[corner] 是它原来的位置，1 在上下边上，2 在右边上 */
data class CurlFrame(
    val touch: CurlPoint, val corner: CurlPoint,
    val control1: CurlPoint, val control2: CurlPoint,
    val start1: CurlPoint, val start2: CurlPoint,
    val end1: CurlPoint, val end2: CurlPoint,
    val vertex1: CurlPoint, val vertex2: CurlPoint,
    val degrees: Float, val distance: Float, val mirror: CurlMirror,
)

object PageCurl {
    /** 折角离上下边至少这么远（占页高）。贴着边时折线是竖直的，和右边的交点会跑到无穷远 */
    private const val MIN_LIFT = 0.005f

    /** 自己翻（点两侧、音量键、听书）时折角抬起多高 */
    const val AUTO_LIFT = 0.12f

    /** 翻了 [progress]（0 平放，1 翻完）时页角的横坐标。这样折线正好和手指走得一样快 */
    fun baseX(progress: Float, width: Float) = width - 2 * width * progress

    /** 松手时折角偏了多少，翻完和退回时都要归零。[from] 是松手时翻了多少 */
    fun fade(progress: Float, from: Float): Float {
        val f = from.coerceIn(0.01f, 0.99f)
        return sin(PI.toFloat() / 2 * min(progress / f, (1 - progress) / (1 - f)).coerceIn(0f, 1f))
    }

    /** 页角该在哪：[x] 随便给，[lift] 是离上下边多远，抬太高会把页从左边撕下来，在这里压住 */
    fun touch(x: Float, lift: Float, top: Boolean, width: Float, height: Float): CurlPoint {
        val a = width - x
        val most = sqrt((a * (width * 4 / 3 - a)).coerceAtLeast(0f))
        val up = lift.coerceIn(0f, most).coerceIn(height * MIN_LIFT, height * (1 - MIN_LIFT))
        return CurlPoint(x, if (top) up else height - up)
    }

    /** 折起来的样子；[top] 为真时拎的是右上角，否则右下角。折不出来（刚好平放）时为 null */
    fun fold(touch: CurlPoint, top: Boolean, width: Float, height: Float): CurlFrame? {
        if (width <= 0f || height <= 0f) return null
        val corner = CurlPoint(width, if (top) 0f else height)
        val mx = (touch.x + corner.x) / 2
        val my = (touch.y + corner.y) / 2
        val dx = corner.x - mx
        val dy = corner.y - my
        if (abs(dx) < 0.1f || abs(dy) < 0.1f) return null
        val control1 = CurlPoint(mx - dy * dy / dx, corner.y)
        val control2 = CurlPoint(corner.x, my - dx * dx / dy)
        val start1 = CurlPoint(control1.x - (corner.x - control1.x) / 2, corner.y)
        val start2 = CurlPoint(corner.x, control2.y - (corner.y - control2.y) / 2)
        val end1 = cross(touch, control1, start1, start2) ?: return null
        val end2 = cross(touch, control2, start1, start2) ?: return null
        val vertex1 = CurlPoint((start1.x + 2 * control1.x + end1.x) / 4, (2 * control1.y + start1.y + end1.y) / 4)
        val vertex2 = CurlPoint((start2.x + 2 * control2.x + end2.x) / 4, (2 * control2.y + start2.y + end2.y) / 4)
        if (!listOf(control1, control2, start1, start2, end1, end2, vertex1, vertex2).all { it.isFinite }) return null
        return CurlFrame(
            touch, corner, control1, control2, start1, start2, end1, end2, vertex1, vertex2,
            degrees = (atan2(control1.x - corner.x, control2.y - corner.y) * 180 / PI).toFloat(),
            distance = hypot(touch.x - corner.x, touch.y - corner.y), mirror = mirror(corner, control1, control2),
        )
    }

    private fun cross(p1: CurlPoint, p2: CurlPoint, p3: CurlPoint, p4: CurlPoint): CurlPoint? {
        val dx1 = p2.x - p1.x
        val dx2 = p4.x - p3.x
        if (abs(dx1) < .0001f || abs(dx2) < .0001f) return null
        val a1 = (p2.y - p1.y) / dx1
        val a2 = (p4.y - p3.y) / dx2
        if (abs(a1 - a2) < .0001f) return null
        // 从 p1 算起，截距可能大得把小数吃掉
        val x = p1.x + (p3.y - p1.y + a2 * (p1.x - p3.x)) / (a1 - a2)
        return CurlPoint(x, p1.y + a1 * (x - p1.x))
    }

    private fun mirror(corner: CurlPoint, c1: CurlPoint, c2: CurlPoint): CurlMirror {
        val d = hypot(corner.x - c1.x, c2.y - corner.y).coerceAtLeast(.0001f)
        val f8 = (corner.x - c1.x) / d
        val f9 = (c2.y - corner.y) / d
        val sx = 1 - 2 * f9 * f9
        val skew = 2 * f8 * f9
        val sy = 1 - 2 * f8 * f8
        return CurlMirror(sx, skew, skew, sy, c1.x - (sx * c1.x + skew * c1.y), c1.y - (skew * c1.x + sy * c1.y))
    }
}
