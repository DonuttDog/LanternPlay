package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.data.History
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Overlay
import coil3.compose.SubcomposeAsyncImage

/** 视频缩略图：16:9，带观看进度条和可选时长角标。图片也能用（[ratio]、[icon] 另给）；[show] = false 时只画图标，不去取图 */
@Composable
fun VideoThumb(
    root: Root, path: String, progress: Float?, modifier: Modifier = Modifier.width(Dimens.thumbWidth), badge: String? = null, shape: Shape = MaterialTheme.shapes.small,
    show: Boolean = true, ratio: Float = 16f / 9f, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Rounded.Movie,
) {
    val repo = App.get().repo
    val model: Any? = if (!show) null else if (root.isLocal) {
        app.remoteplayer.ui.freshState<Any?>(repo.thumbModel(root, path), root, path) { if (value == null) value = repo.localThumb(root, path) }.value
    } else repo.thumbModel(root, path)
    Box(modifier.aspectRatio(ratio).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (!show) Placeholder(icon)
        else SubcomposeAsyncImage(
            model = model, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            error = { Placeholder(icon) },
            loading = { Placeholder(icon) },
        )
        if (badge != null) {
            Text(
                badge, color = Overlay.content, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomEnd).padding(Dimens.xs)
                    .clip(MaterialTheme.shapes.extraSmall).background(Overlay.scrimMedium).padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (progress != null) {
            PictureProgress(progress, Modifier.fillMaxWidth().align(Alignment.BottomStart))
        }
    }
}

@Composable
private fun Placeholder(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
    }
}

/** 压在图片上的进度条：深浅色主题都用灯的颜色，浅色主题的强调色压在图上看不清 */
@Composable
fun PictureProgress(p: Float, modifier: Modifier) = LinearProgressIndicator(
    { p.coerceIn(0f, 1f) }, modifier.height(3.dp), color = Color(Style.LAMP), trackColor = Color.White.copy(alpha = 0.35f), drawStopIndicator = {}, gapSize = 0.dp,
)

/** 音乐封面：有图片显示图片，没有就画一张唱片。 */
@Composable
fun CoverArt(title: String, model: Any?, size: Dp, modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small) {
    Box(modifier.size(size).clip(shape)) {
        val fallback = @Composable { SongSleeve(title, Modifier.fillMaxSize()) }
        if (model == null) fallback()
        else SubcomposeAsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), error = { fallback() }, loading = { fallback() })
    }
}

/** 文件夹的图：封面，或者里面第一个视频、图片的画面，上面露出一条边，看得出是一叠；都没有就画文件夹图标 */
@Composable
fun FolderTile(root: Root, f: app.remoteplayer.data.FolderEntry, size: Dp = Dimens.leading) {
    val repo = App.get().repo
    val model: Any? = when {
        f.hasCover -> repo.folderCoverModel(root, f.path)
        f.preview.isEmpty() -> null
        root.isLocal -> app.remoteplayer.ui.freshState<Any?>(repo.thumbModel(root, f.preview), root, f.preview) { if (value == null) value = repo.localThumb(root, f.preview) }.value
        else -> repo.thumbModel(root, f.preview)
    }
    FolderPicture(model, size)
}

/** 一叠东西的样子：图片上面露出一条边 */
@Composable
fun FolderPicture(model: Any?, size: Dp = Dimens.leading) {
    if (model == null) return FolderTile(size)
    Column(Modifier.width(size), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.width(size * 0.78f).height(3.dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)))
        SubcomposeAsyncImage(
            model, null, Modifier.size(size).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop,
            loading = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)) }, error = { FolderTile(size) },
        )
    }
}

/** 文件夹图标块 */
@Composable
fun FolderTile(size: Dp = 48.dp) {
    Box(
        Modifier.size(size).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Folder, null, Modifier.size(size * 0.55f), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** 视频列表里日期的位置：看到一半写还剩多久，看完了写「看过」，没看过返回 null */
fun History.videoNote(root: Root, path: String): String? = leftOf(root, path) ?: tr(MR.strings.watched).takeIf { root.itemKey(path) in watched }

/** 列表左边的图标块，和封面一样大 */
@Composable
fun IconTile(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Dp = Dimens.leading) = Box(
    Modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center,
) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
