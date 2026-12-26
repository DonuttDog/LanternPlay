package app.remoteplayer.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 快速滚动条要知道的：一共几项、第一项是第几个、滚过了它的几成、一屏能看到几项 */
internal data class ScrollSpot(val total: Int, val first: Int, val firstFrac: Float, val visible: Int, val firstKey: Any?)

/**
 * 滑块在轨道上的位置（0~1）和拖到某处时该跳到第几项。纯函数，便于测试。
 * 列表要超过三屏才显示滑块：短列表用手指滑就够了。
 */
internal object FastScrollMath {
    fun worth(s: ScrollSpot) = s.visible > 0 && s.total > s.visible * 3
    fun fraction(s: ScrollSpot): Float {
        val maxFirst = (s.total - s.visible).coerceAtLeast(1)
        return ((s.first + s.firstFrac) / maxFirst).coerceIn(0f, 1f)
    }
    fun target(s: ScrollSpot, fraction: Float): Int =
        (fraction.coerceIn(0f, 1f) * (s.total - s.visible).coerceAtLeast(0)).roundToInt().coerceIn(0, (s.total - 1).coerceAtLeast(0))
}

/**
 * 长列表右侧的快速滚动条：滚动时出现，停下 1.5 秒后淡出；按住滑块拖动直接跳到对应位置，
 * 拖动时左边的小气泡显示 [label] 给的提示（文件名、第几张）。
 * 只有滑块本身接收触摸、隐藏时不接收，不会挡住行尾的按钮。放在列表外面那层 Box 里。
 */
@Composable
fun BoxScope.FastScrollbar(state: LazyListState, label: ((index: Int, key: Any?) -> String?)? = null) {
    val spot by remember(state) {
        derivedStateOf {
            val li = state.layoutInfo
            val f = li.visibleItemsInfo.firstOrNull()
            ScrollSpot(li.totalItemsCount, state.firstVisibleItemIndex, if (f != null && f.size > 0) state.firstVisibleItemScrollOffset.toFloat() / f.size else 0f, li.visibleItemsInfo.size, f?.key)
        }
    }
    val scrolling by remember(state) { derivedStateOf { state.isScrollInProgress } }
    Scrollbar(spot, scrolling, { state.scrollToItem(it) }, label)
}

@Composable
fun BoxScope.FastScrollbar(state: LazyGridState, label: ((index: Int, key: Any?) -> String?)? = null) {
    val spot by remember(state) {
        derivedStateOf {
            val li = state.layoutInfo
            val f = li.visibleItemsInfo.firstOrNull()
            ScrollSpot(li.totalItemsCount, state.firstVisibleItemIndex, if (f != null && f.size.height > 0) state.firstVisibleItemScrollOffset.toFloat() / f.size.height else 0f, li.visibleItemsInfo.size, f?.key)
        }
    }
    val scrolling by remember(state) { derivedStateOf { state.isScrollInProgress } }
    Scrollbar(spot, scrolling, { state.scrollToItem(it) }, label)
}

@Composable
private fun BoxScope.Scrollbar(spot: ScrollSpot, scrolling: Boolean, scrollTo: suspend (Int) -> Unit, label: ((Int, Any?) -> String?)?) {
    if (!FastScrollMath.worth(spot)) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thumbH = 52.dp
    val hitW = 40.dp
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) shown = true else { delay(1500); shown = false }
    }
    val frac = if (dragging) dragFrac else FastScrollMath.fraction(spot)
    val latest by rememberUpdatedState(spot)
    val latestFrac by rememberUpdatedState(frac)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val trackPx = (constraints.maxHeight - with(density) { thumbH.toPx() }).coerceAtLeast(1f)
        val y = (frac * trackPx).roundToInt()
        AnimatedVisibility(shown, Modifier.align(Alignment.TopEnd).offset { IntOffset(0, y) }, enter = fadeIn(), exit = fadeOut()) {
            var job: Job? = null
            Box(
                Modifier.size(hitW, thumbH).pointerInput(trackPx) {
                    detectVerticalDragGestures(
                        onDragStart = { dragFrac = latestFrac; dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, dy ->
                        change.consume()
                        dragFrac = (dragFrac + dy / trackPx).coerceIn(0f, 1f)
                        val to = FastScrollMath.target(latest, dragFrac)
                        job?.cancel()
                        job = scope.launch { scrollTo(to) }
                    }
                },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    Modifier.padding(end = 3.dp).width(if (dragging) 8.dp else 5.dp).fillMaxHeight().clip(CircleShape)
                        .background(if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)),
                )
            }
        }
        if (dragging && label != null) label(spot.first, spot.firstKey)?.let { text ->
            Surface(
                Modifier.align(Alignment.TopEnd).offset { IntOffset(-(hitW + 6.dp).roundToPx(), y + (thumbH / 2 - 20.dp).roundToPx()) }.widthIn(max = 240.dp),
                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, shadowElevation = 3.dp,
            ) {
                Text(
                    text, Modifier.padding(horizontal = 14.dp, vertical = 9.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

/** 浏览页里各项的 key（"f:路径"、"d:路径"、"i:第一张的路径"）→ 拖动滚动条时显示的名字（去掉扩展名） */
fun nameOfKey(key: Any?): String? {
    val k = key as? String ?: return null
    if (k.length < 3 || k[1] != ':' || k[0] !in "fdi") return null
    val name = k.substring(2).substringAfterLast('/')
    return if (k[0] == 'd') name else name.substringBeforeLast('.').ifEmpty { name }
}
