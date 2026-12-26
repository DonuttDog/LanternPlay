package app.remoteplayer.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 圆点的大小：圆心离两端至少是它的一半 */
val THIN_THUMB = 12.dp

/** 滑块在 [at]（0~1）处的值；[steps] 是两端之间还有几档，0 表示不分档 */
fun sliderValue(at: Float, range: ClosedFloatingPointRange<Float>, steps: Int): Float {
    val f = at.coerceIn(0f, 1f).let { if (steps > 0) (it * (steps + 1)).roundToInt() / (steps + 1f) else it }
    return range.start + (range.endInclusive - range.start) * f
}

/**
 * 细滑块：4dp 的线加一个小圆点，按住时变粗。和首页图片下面的进度线是同一种样子；
 * 播放进度、音量、排版和设置里的滑块都用它。
 * 没有直接用 Material 的：新样式是粗条加竖线，要换样子的接口手机和电脑两边的版本又不一样。
 */
@Composable
fun ThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    rest: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
    thumb: Color = color,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    var held by remember { mutableStateOf(false) }
    val line by animateDpAsState(if (held) 7.dp else if (hovered && enabled) 5.dp else 4.dp, tween(120), label = "line")
    val dot by animateDpAsState(if (held) 18.dp else if (focused) 15.dp else THIN_THUMB, tween(120), label = "dot")
    val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    val offDot = off.compositeOver(MaterialTheme.colorScheme.surface)
    val change by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onValueChangeFinished)
    val now by rememberUpdatedState(value)
    val span = valueRange.endInclusive - valueRange.start
    // 高度要写死。Canvas 自己的高度是 0，用 heightIn 只是把它放进 44dp 高的框里：看着一样，接点击的还是 0 高那一层。
    // 外面给了高度时以外面的为准
    Canvas(
        modifier.fillMaxWidth().height(44.dp)
            .semantics {
                if (!enabled) disabled()
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange, steps)
                setProgress { to ->
                    if (!enabled) return@setProgress false
                    val v = sliderValue(if (span > 0f) (to - valueRange.start) / span else 0f, valueRange, steps)
                    if (v == now) false else { change(v); finish?.invoke(); true }
                }
            }
            .hoverable(source, enabled).focusable(enabled, source)
            .onKeyEvent { e ->
                val dir = when (e.key) { Key.DirectionRight -> 1; Key.DirectionLeft -> -1; else -> 0 }
                if (!enabled || dir == 0) return@onKeyEvent false
                if (e.type == KeyEventType.KeyDown) {
                    change((now + dir * span / if (steps > 0) steps + 1f else 50f).coerceIn(valueRange))
                    finish?.invoke()
                }
                true
            }
            .pointerInput(enabled, valueRange, steps) {
                if (!enabled) return@pointerInput
                val pad = THIN_THUMB.toPx() / 2
                var moved = false
                fun go(x: Float) {
                    moved = true
                    change(sliderValue((x - pad) / (size.width - 2 * pad).coerceAtLeast(1f), valueRange, steps))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    try {
                        // 鼠标按下就跟过去；手指要先分清是横拖还是在上下翻页
                        val mouse = down.type == PointerType.Mouse
                        held = true
                        if (mouse) { down.consume(); go(down.position.x) }
                        val drag = if (mouse) down else awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume(); go(c.position.x) }
                        if (drag != null) horizontalDrag(drag.id) { c -> go(c.position.x); c.consume() }
                        else {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && !up.pressed && !up.isConsumed) { up.consume(); go(up.position.x) }
                        }
                    } finally {
                        held = false
                        // 拖到一半被打断（来电话、页面收起）也要收尾，否则进度会停在手指最后的位置
                        if (moved) { moved = false; finish?.invoke() }
                    }
                }
            },
    ) {
        val pad = THIN_THUMB.toPx() / 2
        val wide = size.width - 2 * pad
        val at = if (span <= 0f) 0f else ((value - valueRange.start) / span).coerceIn(0f, 1f)
        val h = line.toPx()
        // 线画满整个宽度，和上下的文字对齐；圆点走到头时正好贴边
        val top = Offset(0f, (size.height - h) / 2)
        drawRoundRect(rest, top, Size(size.width, h), CornerRadius(h / 2))
        if (at > 0f) drawRoundRect(if (enabled) color else off, top, Size(pad + wide * at, h), CornerRadius(h / 2))
        drawCircle(if (enabled) thumb else offDot, dot.toPx() / 2, Offset(pad + wide * at, size.height / 2))
    }
}
