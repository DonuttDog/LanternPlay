package app.remoteplayer.ui.novel

import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.remoteplayer.novel.CurlFrame
import app.remoteplayer.novel.CurlPoint
import app.remoteplayer.novel.PageCurl
import app.remoteplayer.novel.Paper
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 仿真翻页时手指捏着页角的哪里。翻到哪一页、翻了多少只听翻页器的，这里只决定折角偏在哪，
 * 所以怎么连点、半路抓住、拖回去都不会丢页。
 */
internal class CurlGrip(private val pager: PagerState) {
    /** 折角的偏移属于哪一页；别的页按自己翻的样子折 */
    private var page by mutableIntStateOf(-1)
    private var top by mutableStateOf(false)
    /** 松手后留下的偏移，收尾时归零 */
    private var lead by mutableFloatStateOf(0f)
    private var lift by mutableFloatStateOf(0f)
    private var from by mutableFloatStateOf(0.5f)
    /** 手指在哪；null 是没在拖 */
    private var finger by mutableStateOf<Offset?>(null)
    /** 折角有几成跟到手指上了，拖一小段后到 1 */
    private var hold by mutableFloatStateOf(0f)
    private var forward by mutableStateOf(true)
    /** 拖到过的最远处，往回走了就算反悔 */
    private var farthest = 0f
    private var back = false

    private val position get() = pager.currentPage + pager.currentPageOffsetFraction

    /** 第 [i] 页翻了多少：0 平放，1 翻完；没在翻时为 null */
    fun turned(i: Int): Float? = (position - i).takeIf { it > FLAT && it < 1 - FLAT }

    /** 第 [i] 页刚翻完、翻页器还差一点点没停稳：它还留在原地，但已经翻走了 */
    fun gone(i: Int) = position - i in 1 - FLAT..<1f

    /** 页角现在的位置，和拎的是不是上面那个角 */
    fun touch(i: Int, progress: Float, size: Size): Pair<CurlPoint, Boolean> {
        val base = PageCurl.baseX(progress, size.width)
        if (i != page) return PageCurl.touch(base, size.height * PageCurl.AUTO_LIFT * PageCurl.fade(progress, 0.5f), false, size.width, size.height) to false
        val fade = PageCurl.fade(progress, from)
        var x = base + lead * fade
        var up = lift * fade
        finger?.let { f ->
            val near = min(1f, min(progress, 1 - progress) / 0.06f)
            x += (aimX(f, base) * near - lead * fade) * hold
            up += (aimLift(f, size.height) * near - lift * fade) * hold
        }
        return PageCurl.touch(x, up, top, size.width, size.height) to top
    }

    /** 往后翻时页角跟到手指底下；往回翻时折痕跟着手指，页角自己走 */
    private fun aimX(f: Offset, base: Float) = if (forward) f.x - base else 0f
    private fun aimLift(f: Offset, height: Float) = if (forward) (if (top) f.y else height - f.y).coerceAtLeast(0f) else 0f

    fun start(at: Offset, forward: Boolean, height: Float) {
        val i = floor(position + FLAT).toInt().let { if (!forward && turned(it) == null) it - 1 else it }
        if (i != page || turned(i) == null) { page = i; top = forward && at.y < height / 2; lead = 0f; lift = 0f; from = 0.5f }
        this.forward = forward
        finger = at; hold = 0f; farthest = at.x; back = false
    }

    fun move(at: Offset, travel: Float, slack: Float) {
        finger = at
        hold = maxOf(hold, min(1f, travel))
        farthest = if (forward) min(farthest, at.x) else maxOf(farthest, at.x)
        back = abs(at.x - farthest) > slack
    }

    fun release(size: Size) {
        if (finger == null) return
        turned(page)?.let { p ->
            val (t, _) = touch(page, p, size)
            lead = t.x - PageCurl.baseX(p, size.width)
            lift = if (top) t.y else size.height - t.y
            from = p
        }
        finger = null
    }

    /** 点两侧、按键、听书时翻：从平放开始才换姿势，免得半路跳一下 */
    fun auto() { if (finger == null && turned(floor(position + FLAT).toInt()) == null) page = -1 }

    /** 松手时已经往回拖了一截，就算还没拖到头也退回去 */
    fun fling(inner: TargetedFlingBehavior, enough: Float) = object : TargetedFlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float, onRemainingDistanceUpdated: (Float) -> Unit): Float {
            val v = when {
                !back || abs(initialVelocity) >= enough -> initialVelocity
                forward -> -enough
                else -> enough
            }
            return with(inner) { performFling(v, onRemainingDistanceUpdated) }
        }
    }

    private companion object { const val FLAT = 0.002f }
}

/**
 * 翻页动画还没放完时点一下，翻页器会当成「按住别动」收走，点按那边收不到，连着点就少翻几页。
 * 在这里补上：[onTap] 的第二个参数是按下时正要翻到的页。要放在点按识别的里层。
 */
internal fun Modifier.tapWhileTurning(pager: PagerState, width: Int, onTap: (Offset, Int) -> Unit) = pointerInput(pager, width) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!pager.isScrollInProgress) return@awaitEachGesture
        val to = pager.targetPage
        val taken = awaitPointerEvent(PointerEventPass.Main).changes.any { it.id == down.id && it.isConsumed }
        if (!taken) return@awaitEachGesture
        while (true) {
            val c = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop || c.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) break
            if (!c.pressed) { onTap(c.position, to); break }
        }
    }
}

/** 只看手指在哪，不拦：翻页、点按都还是原来那套 */
internal fun Modifier.curlGrip(grip: CurlGrip) = pointerInput(grip) {
    val box = Size(size.width.toFloat(), size.height.toFloat())
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var start: Offset? = null
        try {
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                val at = c.position
                val d = at - down.position
                val s = start
                if (s != null) grip.move(at, abs(at.x - s.x) / 40.dp.toPx(), 16.dp.toPx())
                else if (abs(d.x) > viewConfiguration.touchSlop && abs(d.x) > abs(d.y)) { start = at; grip.start(at, d.x < 0, box.height) }
            }
        } finally { if (start != null) grip.release(box) }
    }
}

/**
 * 仿真翻页：正在翻的那页留在原地，自己折起来，底下露出的就是翻页器里的下一页。
 * 页的内容单独一层，翻的时候每帧只换裁剪和变换，不重画文字。
 */
internal fun Modifier.curl(pager: PagerState, grip: CurlGrip, i: Int, paper: Paper) = zIndex(-i.toFloat())
    .graphicsLayer {
        val away = (pager.currentPage - i) + pager.currentPageOffsetFraction
        if (away > -1 && away < 1) translationX = away * size.width
    }
    .drawWithCache {
        val layer = obtainGraphicsLayer()
        val paths = CurlPaths()
        val edge = 10.dp.toPx()
        onDrawWithContent {
            // 这时折不出样子，照平放画会把整页盖回来，翻完前闪一下
            if (grip.gone(i)) return@onDrawWithContent
            val frame = grip.turned(i)?.let { p -> grip.touch(i, p, size).let { (t, top) -> PageCurl.fold(t, top, size.width, size.height) } }
            if (frame == null) { drawContent(); return@onDrawWithContent }
            layer.record { this@onDrawWithContent.drawContent() }
            paths.update(frame, edge)
            clipRect {
                clipPath(paths.reveal, ClipOp.Difference) { drawLayer(layer) }
                clipPath(paths.reveal) { backShadow(frame) }
                clipPath(paths.front) {
                    clipPath(paths.back) {
                        drawRect(paper.background)
                        withTransform({ transform(paths.mirror); clipRect(0f, 0f, size.width, size.height) }) { drawLayer(layer) }
                        // 纸背：字透过来只剩淡淡的影子；深色纸往亮里调，不然和底下分不开
                        drawRect(paper.background, alpha = 0.78f)
                        drawRect(if (paper.dark) Color.White else Color.Black, alpha = if (paper.dark) 0.07f else 0.03f)
                        folderShadow(frame)
                    }
                }
                frontShadows(frame, paths, edge)
            }
        }
    }
    .graphicsLayer {}

// ---- 以下裁剪路径和三道阴影移植自 Legado with MD3 的 ReaderCanvasSurface（提交 4c55607，GPL-3.0） ----

private val BACK_SHADOW = Color(0x99111111)
private val FRONT_SHADOW = Color(0x4D111111)
private val FOLDER_SHADOW = Color(0x73333333)

/** 拎右上角时，渐变的方向和拎右下角时相反 */
private val CurlFrame.top get() = corner.y == 0f

private class CurlPaths {
    /** 离开原位的整块 */
    val front = Path()
    /** 露出下一页的那块 */
    val reveal = Path()
    /** 翻起来的纸背 */
    val back = Path()
    val shadow1 = Path()
    val shadow2 = Path()
    val mirror = Matrix()

    private fun Path.shape(vararg points: CurlPoint) {
        rewind()
        points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        close()
    }

    fun update(f: CurlFrame, edge: Float) {
        val angle = PI / 4 - atan2(((if (f.top) -1 else 1) * (f.touch.y - f.control1.y)).toDouble(), (f.touch.x - f.control1.x).toDouble())
        val out = CurlPoint(
            (f.touch.x + edge * sqrt(2f) * cos(angle)).toFloat(),
            (f.touch.y + (if (f.top) 1 else -1) * edge * sqrt(2f) * sin(angle)).toFloat(),
        )
        front.rewind()
        front.moveTo(f.start1.x, f.start1.y)
        front.quadraticTo(f.control1.x, f.control1.y, f.end1.x, f.end1.y)
        front.lineTo(f.touch.x, f.touch.y)
        front.lineTo(f.end2.x, f.end2.y)
        front.quadraticTo(f.control2.x, f.control2.y, f.start2.x, f.start2.y)
        front.lineTo(f.corner.x, f.corner.y)
        front.close()
        reveal.shape(f.start1, f.vertex1, f.vertex2, f.start2, f.corner)
        // 折痕两头弯起来的那一小条还是正面，不露出下一页
        reveal.op(reveal, front, PathOperation.Intersect)
        back.shape(f.vertex2, f.vertex1, f.end1, f.touch, f.end2)
        shadow1.shape(out, f.touch, f.control1, f.start1)
        shadow2.shape(out, f.touch, f.control2, f.start2)
        mirror.reset()
        mirror.values[Matrix.ScaleX] = f.mirror.scaleX
        mirror.values[Matrix.SkewX] = f.mirror.skewX
        mirror.values[Matrix.SkewY] = f.mirror.skewY
        mirror.values[Matrix.ScaleY] = f.mirror.scaleY
        mirror.values[Matrix.TranslateX] = f.mirror.translateX
        mirror.values[Matrix.TranslateY] = f.mirror.translateY
    }
}

/** 沿着折痕的一条横向渐变，[toRight] 为真时左边深 */
private fun DrawScope.crease(f: CurlFrame, left: Float, right: Float, color: Color, toRight: Boolean) {
    if (right <= left) return
    rotate(f.degrees, Offset(f.start1.x, f.start1.y)) {
        drawRect(
            Brush.horizontalGradient(if (toRight) listOf(color, Color.Transparent) else listOf(Color.Transparent, color), left, right),
            Offset(left, f.start1.y), Size(right - left, hypot(size.width, size.height) * 1.5f),
        )
    }
}

/** 翻起的页落在下一页上的影子 */
private fun DrawScope.backShadow(f: CurlFrame) {
    val w = f.distance / 4
    // 快翻完时淡掉，不然翻完那一下影子突然没了
    val color = BACK_SHADOW.copy(alpha = BACK_SHADOW.alpha * (f.control1.x / (size.width * 0.25f)).coerceIn(0f, 1f))
    if (f.top) crease(f, f.start1.x, f.start1.x + w, color, true) else crease(f, f.start1.x - w, f.start1.x, color, false)
}

/** 纸背靠近折痕的暗处 */
private fun DrawScope.folderShadow(f: CurlFrame) {
    val w = min(abs(f.start1.x - f.control1.x) / 2, abs(f.start2.y - f.control2.y) / 2).coerceAtLeast(1f)
    if (f.top) crease(f, f.start1.x - 1, f.start1.x + w + 1, FOLDER_SHADOW, false) else crease(f, f.start1.x - w - 1, f.start1.x + 1, FOLDER_SHADOW, true)
}

/** 纸边落在这一页上的影子，两条边各一道 */
private fun DrawScope.frontShadows(f: CurlFrame, paths: CurlPaths, edge: Float) = clipPath(paths.front, ClipOp.Difference) {
    val diagonal = hypot(size.width, size.height)
    val colors = if (f.top) listOf(FRONT_SHADOW, Color.Transparent) else listOf(Color.Transparent, FRONT_SHADOW)
    clipPath(paths.shadow1) {
        val c = f.control1
        val left = if (f.top) c.x else c.x - edge
        val right = if (f.top) c.x + edge else c.x + 1
        rotate((atan2(f.touch.x - c.x, c.y - f.touch.y) * 180 / PI).toFloat(), Offset(c.x, c.y)) {
            drawRect(Brush.horizontalGradient(colors, left, right), Offset(left, c.y - diagonal), Size(right - left, diagonal))
        }
    }
    clipPath(paths.shadow2) {
        val c = f.control2
        val top = if (f.top) c.y else c.y - edge
        val bottom = if (f.top) c.y + edge else c.y + 1
        // control2 可能远在屏幕外，影子从它一直画到折角
        val long = hypot(f.touch.x - c.x, f.touch.y - c.y) + diagonal
        rotate((atan2(c.y - f.touch.y, c.x - f.touch.x) * 180 / PI).toFloat(), Offset(c.x, c.y)) {
            drawRect(Brush.verticalGradient(colors, top, bottom), Offset(c.x - long, top), Size(long, bottom - top))
        }
    }
}
