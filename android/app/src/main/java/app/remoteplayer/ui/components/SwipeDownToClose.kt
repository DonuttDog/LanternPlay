package app.remoteplayer.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlin.math.abs

/**
 * 整页往下拖就收起（播放页）。走的是和侧滑返回同一套动画：页面跟着手指往下落，下面的页面露出来，松手不够就回去。
 * 页面里能滚动的部分用 [scrollable] 报告按下时能不能往下拉，能滚的时候归它滚，不会误收。
 */
class SwipeDownState internal constructor() {
    internal enum class Down { OUTSIDE, AT_TOP, SCROLLS }
    internal var down = Down.OUTSIDE
    internal val input = DirectNavigationEventInput()
    /** 整页现在的位置 */
    internal var page: LayoutCoordinates? = null

    /** 加在能滚动的部分上。[atTop]：按下这一刻已经在最上面，再往下拉没有内容可滚 */
    fun scrollable(atTop: () -> Boolean): Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            down = if (atTop()) Down.AT_TOP else Down.SCROLLS
        }
    }
}

/** 拖了多远、松手多快才收起，单位 dp 和 dp/秒 */
internal object SwipeDownRules {
    fun closes(dy: Float, height: Float, velocity: Float): Boolean = when {
        velocity < -200f -> false // 又往上推回去了
        velocity > 600f && dy > 24f -> true
        else -> dy > minOf(height / 4, 160f)
    }
}

@Composable
fun rememberSwipeDownState(): SwipeDownState {
    val state = remember { SwipeDownState() }
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    DisposableEffect(dispatcher) {
        dispatcher?.addInput(state.input)
        onDispose { dispatcher?.removeInput(state.input) }
    }
    return state
}

@Composable
fun Modifier.swipeDownToClose(state: SwipeDownState): Modifier {
    val haptic = LocalHapticFeedback.current
    return onPlaced { state.page = it }.pointerInput(state) { detect(state, haptic) }
}

private suspend fun PointerInputScope.detect(state: SwipeDownState, haptic: HapticFeedback) = awaitEachGesture {
    val first = awaitFirstDown(requireUnconsumed = false)
    // 里面的先收到这次按下，已经报过了
    val from = state.down
    state.down = SwipeDownState.Down.OUTSIDE
    if (from == SwipeDownState.Down.SCROLLS) return@awaitEachGesture
    // 列表已经在最上面时要抢在它前面接手，不然它照样把往下拖吃掉；别的地方让里面的（进度条、左右换歌）先
    val pass = if (from == SwipeDownState.Down.AT_TOP) PointerEventPass.Initial else PointerEventPass.Main
    val slop = viewConfiguration.touchSlop
    while (true) {
        val ev = awaitPointerEvent(pass)
        val c = ev.changes.firstOrNull { it.id == first.id } ?: return@awaitEachGesture
        if (!c.pressed || c.isConsumed || ev.changes.count { it.pressed } > 1) return@awaitEachGesture
        val d = c.position - first.position
        if (d.y < -slop || abs(d.x) > slop && abs(d.x) >= abs(d.y)) return@awaitEachGesture
        if (d.y > slop) { c.consume(); break }
    }
    val tracker = VelocityTracker()
    // 页面一边拖一边在往下走，相对页面的坐标会跟着变小：都换成在窗口里的位置再算
    fun inWindow(p: Offset) = state.page?.takeIf { it.isAttached }?.localToWindow(p) ?: p
    val startY = inWindow(first.position).y + slop
    val height = size.height.toFloat().coerceAtLeast(1f)
    var dy = 0f
    var open = true
    fun event() = NavigationEvent(NavigationEvent.EDGE_NONE, (dy / height).coerceIn(0f, 1f))
    state.input.backStarted(event())
    try {
        while (true) {
            val c = awaitPointerEvent(pass).changes.firstOrNull { it.id == first.id } ?: break
            if (!c.pressed) {
                // 被系统收走的（下拉通知栏、返回手势）不算松手
                if (!c.isConsumed && SwipeDownRules.closes(dy / density, height / density, tracker.calculateVelocity().y / density)) {
                    open = false
                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    state.input.backCompleted()
                }
                break
            }
            val at = inWindow(c.position)
            tracker.addPosition(c.uptimeMillis, at)
            dy = (at.y - startY).coerceAtLeast(0f)
            c.consume()
            state.input.backProgressed(event())
        }
    } finally {
        // 拖到一半页面换掉了，这时已经取下来，再报会出错
        if (open) runCatching { state.input.backCancelled() }
    }
}
