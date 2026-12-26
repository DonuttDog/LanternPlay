package app.remoteplayer.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.remoteplayer.playback.Storyboard
import app.remoteplayer.video.StoryboardMath

/** 画出 [ms] 处的预览帧；没有预览图时什么都不画（返回 false 让调用方决定是否只显示时间）。 */
@Composable
fun StoryboardFrame(sb: Storyboard?, ms: Long, modifier: Modifier = Modifier): Boolean {
    sb ?: return false
    val info by sb.info.collectAsState()
    val inf = info ?: return false
    val t = StoryboardMath.locate(inf, ms)
    val bmp by produceState(sb.cached(t.image), sb, t.image) { value = sb.image(t.image) }
    val b = bmp ?: return false
    Canvas(modifier.aspectRatio(inf.tileW.toFloat() / inf.tileH.coerceAtLeast(1))) {
        drawImage(
            b,
            srcOffset = IntOffset(t.col * inf.tileW, t.row * inf.tileH),
            srcSize = IntSize(inf.tileW, inf.tileH),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
    }
    return true
}
