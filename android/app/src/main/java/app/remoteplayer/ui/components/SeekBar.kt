package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.remoteplayer.ui.THIN_THUMB
import app.remoteplayer.ui.ThinSlider
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.util.Format

/**
 * 播放进度条（音乐、视频共用）：拖动时只预览，松手才跳转。
 * [onDrag] 报告拖动中的目标位置（松手后为 null），视频用它显示预览。
 * [inline] = true 时时间显示在进度条两侧（视频横屏），否则在下方两端（音乐）。
 */
@Composable
fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    overlay: Boolean = false,
    inline: Boolean = false,
    onDrag: (Long?) -> Unit = {},
    preview: (@Composable (Long) -> Unit)? = null,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = durationMs.coerceAtLeast(1)
    val shown = dragging?.let { (it * dur).toLong() } ?: positionMs
    val textColor = if (overlay) Overlay.content else MaterialTheme.colorScheme.onSurfaceVariant
    val slider = @Composable { m: Modifier ->
        Box(m) {
            ThinSlider(
                value = dragging ?: (positionMs.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { dragging = it; onDrag((it * dur).toLong()) },
                onValueChangeFinished = { dragging?.let { onSeek((it * dur).toLong()) }; dragging = null; onDrag(null) },
                // 时长还不知道（如转码时探测失败）就不能拖，否则会跳回开头；两侧不让系统返回手势抢走拖动
                enabled = durationMs > 0,
                modifier = Modifier.fillMaxWidth().systemGestureExclusion(),
                color = if (overlay) Overlay.accent else MaterialTheme.colorScheme.primary,
                rest = if (overlay) Overlay.contentFaint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                thumb = if (overlay) Overlay.content else MaterialTheme.colorScheme.primary,
            )
            val frac = dragging
            if (preview != null && frac != null) {
                // 预览浮在拇指正上方，左右不超出进度条
                Box(
                    Modifier.layout { m2, c ->
                        val p = m2.measure(Constraints())
                        val inset = (THIN_THUMB / 2).roundToPx()
                        val cx = inset + frac * (c.maxWidth - 2 * inset)
                        val x = (cx - p.width / 2f).toInt().coerceIn(0, (c.maxWidth - p.width).coerceAtLeast(0))
                        layout(0, 0) { p.place(x, -p.height - Dimens.xs.roundToPx()) }
                    },
                ) { preview((frac * dur).toLong()) }
            }
        }
    }
    val label = @Composable { t: Long -> Text(Format.time(t), color = textColor, style = MaterialTheme.typography.labelMedium) }
    if (inline) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            label(shown)
            slider(Modifier.weight(1f).padding(horizontal = Dimens.sm))
            label(durationMs)
        }
    } else {
        Column(modifier) {
            slider(Modifier)
            Row {
                label(shown); Spacer(Modifier.weight(1f)); label(durationMs)
            }
        }
    }
}

