package app.remoteplayer.ui.components

import android.app.Activity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.remoteplayer.App
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.data.goOn
import app.remoteplayer.data.showTitle
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.StoreData
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.ui.art.backdropColor
import app.remoteplayer.ui.freshState
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalDark
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale

/**
 * 首页最上面：刚才在看的那样东西，画面铺满整个宽度，一直到状态栏下面，[header] 压在上面。
 * 视频用停下来那一刻的画面；书、漫画和歌没有合适的画面，用封面加它自己的颜色。[playing]：现在正放着它。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Hero(i: ShelfItem, note: String, store: StoreData, height: Dp, playing: Boolean, onOpen: () -> Unit, onLongClick: () -> Unit, header: @Composable () -> Unit) {
    val repo = App.get().repo
    val bg = MaterialTheme.colorScheme.background
    val cover = when (i.type) {
        MediaType.AUDIO -> repo.folderCoverModel(i.root, i.path)
        MediaType.IMAGE -> freshState(i.cover?.let { repo.thumbModel(i.root, it) }, i.root, i.cover) { if (value == null) value = i.cover?.let { repo.localThumb(i.root, it) } }.value
        else -> null
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(height).clipToBounds().background(backdropColor(i.title))
            .combinedClickable(null, null, onLongClickLabel = tr(MR.strings.more_actions), onLongClick = onLongClick, onClickLabel = goOn(i.type), onClick = onOpen),
    ) {
        val wide = maxWidth >= 600.dp
        if (i.type == MediaType.VIDEO) {
            // 每 10 秒算一张：进度稍微动一点不用重新截图。停在首页时不跟着后台播放换，免得一闪一闪
            val sec = remember(i.key) { (store.history.positions[i.key]?.positionMs ?: 0) / 10_000 * 10 }
            val still by freshState<Any?>(null, i.key, sec) { value = if (sec > 0) repo.stillModel(i.root, i.path, sec) else null }
            // 先放已经有的小图，大图来了盖上去
            VideoThumb(i.root, i.path, null, Modifier.fillMaxSize(), shape = MaterialTheme.shapes.extraSmall, ratio = maxWidth / height)
            if (still != null) AsyncImage(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (cover != null) {
            // 封面缩到十来个像素再放大，就是一片模糊的颜色：不用系统的模糊效果，它费显卡，老系统也没有
            val ctx = LocalContext.current
            val blurred = remember(cover) { ImageRequest.Builder(ctx).data(cover).size(8).precision(Precision.EXACT).scale(Scale.FILL).build() }
            AsyncImage(blurred, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
            // 封面很亮时压暗一层，上面的白字才看得清
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.3f to Color.Transparent)))
        // 深色主题里画面慢慢沉进底色；浅色主题沉下去会发灰，只压暗下边，边缘是齐的
        val bottom = if (LocalDark.current) bg else Color.Black.copy(alpha = 0.72f)
        Box(Modifier.fillMaxSize().shade(bottom, Brush.verticalGradient(0.4f to bottom.copy(alpha = 0f), 0.78f to bottom.copy(alpha = bottom.alpha * 0.72f), 1f to bottom)))
        // 图铺满屏幕，封面、字和按钮跟下面的内容对齐
        Box(Modifier.align(Alignment.Center).widthIn(max = Dimens.maxContentWidth).fillMaxSize()) {
            if (i.type != MediaType.VIDEO) Box(
                if (wide) Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = Dimens.xl).height(height * 0.6f)
                else Modifier.align(Alignment.Center).padding(bottom = 40.dp).height(height * 0.4f),
            ) {
                val shape = MaterialTheme.shapes.small
                when (i.type) {
                    MediaType.BOOK -> BookCover(i.title, Modifier.shadow(20.dp, shape))
                    MediaType.AUDIO -> Box(Modifier.aspectRatio(1f).shadow(20.dp, shape).clip(shape)) {
                        if (cover == null) SongSleeve(i.title, Modifier.fillMaxSize())
                        else SubcomposeAsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, error = { SongSleeve(i.title, Modifier.fillMaxSize()) }, loading = { SongSleeve(i.title, Modifier.fillMaxSize()) })
                    }
                    else -> AsyncImage(cover, null, Modifier.aspectRatio(0.71f).shadow(20.dp, shape).clip(shape), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = Dimens.lg, end = Dimens.lg, bottom = Dimens.lg).widthIn(max = 480.dp)) {
                Text(i.showTitle(), Modifier.fadeUnderStatusBar(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(note, Modifier.padding(top = 2.dp).fadeUnderStatusBar(), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = Dimens.md).fadeUnderStatusBar(), horizontalArrangement = Arrangement.spacedBy(Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onOpen, Modifier.height(44.dp).tag("hero-go"), contentPadding = PaddingValues(start = 16.dp, end = 22.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(Style.LAMP), contentColor = Color(Style.dark.onAccent)),
                    ) { Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(Dimens.xs)); Text(if (playing) tr(MR.strings.now_playing) else goOn(i.type), style = MaterialTheme.typography.titleMedium) }
                    i.progress?.let { PictureProgress(it, Modifier.weight(1f)) }
                }
            }
        }
        header()
    }
}

/** 画一层渐变到 [end]。最底下一行渐变盖不满，会漏出没压暗的图，像一条细亮线，再用纯色补上 */
private fun Modifier.shade(end: Color, brush: Brush) = drawBehind {
    drawRect(brush)
    drawRect(end, Offset(0f, size.height - 2f), Size(size.width, 2f))
}

/** 大图上的字和按钮滚到状态栏下面时淡出，不和时间、电量叠在一起 */
@Composable
internal fun Modifier.fadeUnderStatusBar(): Modifier {
    val density = LocalDensity.current
    val edge = WindowInsets.statusBars.getTop(density)
    val range = with(density) { 8.dp.toPx() }
    var top by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    return onGloballyPositioned { top = it.positionInWindow().y }.graphicsLayer { alpha = ((top - edge) / range).coerceIn(0f, 1f) }
}

/** 状态栏下面是大图时用浅色图标；大图滚走或离开首页时按主题恢复 */
@Composable
fun StatusBarOnPicture(onPicture: Boolean) {
    val view = LocalView.current
    val dark = LocalDark.current
    LifecycleResumeEffect(onPicture, dark) {
        val c = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        c?.isAppearanceLightStatusBars = !dark && !onPicture
        onPauseOrDispose { c?.isAppearanceLightStatusBars = !dark }
    }
}
