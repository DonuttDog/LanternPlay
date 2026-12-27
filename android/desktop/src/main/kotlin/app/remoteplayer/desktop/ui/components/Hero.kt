package app.remoteplayer.desktop.ui.components

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.data.goOn
import app.remoteplayer.data.showTitle
import app.remoteplayer.desktop.storage.DesktopData
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.LocalDark
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.ui.art.backdropColor

/** 压在图片上的进度条：深浅色主题都用灯的颜色，浅色主题的强调色压在图上看不清 */
@Composable
internal fun PictureProgress(p: Float, modifier: Modifier) = LinearProgressIndicator(
    { p.coerceIn(0f, 1f) }, modifier.height(3.dp), color = Color(Style.LAMP), trackColor = Color.White.copy(alpha = 0.35f), drawStopIndicator = {}, gapSize = 0.dp,
)

/**
 * 首页最上面：刚才在看的那样东西，画面铺满整个宽度，[header] 压在上面。[playing]：现在正放着它。
 * 视频用停下来那一刻的画面；书、漫画和歌没有横的画面，用封面加它自己的颜色。
 */
@Composable
internal fun Hero(app: AppState, i: ShelfItem, note: String, data: DesktopData, height: Dp, playing: Boolean, menu: () -> List<ContextMenuItem>, onOpen: () -> Unit, header: @Composable BoxScope.() -> Unit) = ContextMenuArea(menu) {
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(height).clipToBounds().background(backdropColor(i.title))) {
        when (i.type) {
            MediaType.VIDEO -> {
                // 每 10 秒算一张：进度稍微动一点不用重新截图。停在首页时不跟着后台播放换，免得一闪一闪
                val sec = remember(i.key) { (data.history.positions[i.key]?.positionMs ?: 0) / 10_000 * 10 }
                val top = BiasAlignment(0f, -0.3f)
                // 大图来之前、截不出来时，先放小图
                RemoteImage(app.api, if (sec > 0) app.api.stillUrl(i.root, i.path, sec) else null, Modifier.fillMaxSize(), alignment = top) {
                    RemoteImage(app.api, app.api.thumbUrl(i.root, i.path), Modifier.fillMaxSize(), alignment = top)
                }
            }
            MediaType.IMAGE, MediaType.AUDIO -> RemoteImage(app.api, coverOf(app, i), Modifier.fillMaxSize().blur(60.dp))
            MediaType.BOOK -> {}
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.3f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.6f to Color.Transparent)))
        // 深色主题里画面慢慢沉进底色；浅色主题沉下去会发灰，只压暗下边，边缘是齐的
        val bottom = if (LocalDark.current) bg else Color.Black.copy(alpha = 0.55f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to bottom.copy(alpha = 0f), 1f to bottom)))
        if (i.type != MediaType.VIDEO) Box(Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 40.dp).height(height * 0.62f)) {
            val shape = MaterialTheme.shapes.small
            when (i.type) {
                MediaType.BOOK -> BookCover(i.title, Modifier.shadow(24.dp, shape))
                MediaType.AUDIO -> Box(Modifier.aspectRatio(1f).shadow(24.dp, shape).clip(shape)) {
                    SongSleeve(i.title, Modifier.fillMaxSize())
                    RemoteImage(app.api, coverOf(app, i), Modifier.fillMaxSize())
                }
                else -> RemoteImage(app.api, coverOf(app, i), Modifier.aspectRatio(0.71f).shadow(24.dp, shape).clip(shape))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = Dimens.xl, vertical = Dimens.xl).widthIn(max = 560.dp)) {
            Text(i.showTitle(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onOpen, contentPadding = PaddingValues(start = 18.dp, end = 24.dp), modifier = Modifier.height(44.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(Style.LAMP), contentColor = Color(Style.dark.onAccent)),
                ) { Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(Dimens.xs)); Text(if (playing) tr(MR.strings.now_playing) else goOn(i.type), style = MaterialTheme.typography.titleMedium) }
                i.progress?.let { PictureProgress(it, Modifier.width(200.dp)) }
            }
        }
        header()
    }
}

private fun coverOf(app: AppState, i: ShelfItem) = if (i.type == MediaType.AUDIO) app.api.songCover(i.root, i.path) else i.cover?.let { app.api.thumbUrl(i.root, it) }
