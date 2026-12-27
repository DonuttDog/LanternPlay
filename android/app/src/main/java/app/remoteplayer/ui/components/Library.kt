package app.remoteplayer.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.data.Counted
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.LibraryPreview
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.art.BookShelf
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.ui.freshState
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.ui.theme.pressScale
import app.remoteplayer.util.Format
import coil3.compose.SubcomposeAsyncImage

internal fun iconOf(c: Counted?): ImageVector = if (c == null) Icons.Rounded.Folder else when (c.kind) {
    MediaType.VIDEO -> Icons.Rounded.VideoLibrary
    MediaType.AUDIO -> Icons.Rounded.LibraryMusic
    MediaType.IMAGE -> Icons.Rounded.PhotoLibrary
    MediaType.BOOK -> Icons.AutoMirrored.Rounded.MenuBook
    null -> Icons.Rounded.PermMedia
}

/** 私密库不去取里面的东西。连不上电脑时先空着，连上后再挑 */
@Composable
private fun previewOf(r: Root, stats: Counted?, private: Boolean): List<LibraryPreview.Pick> {
    val app = App.get()
    val link by app.api.connection.link.collectAsState()
    return freshState(if (private) emptyList() else LibraryPreview.last(r), r.key, private, stats?.let(LibraryPreview::countsOf), r.isLocal || link != null) {
        if (!private && stats != null) value = LibraryPreview.of(r, stats) { app.repo.list(r, it) }
    }.value
}

/**
 * 一个媒体库：上面是库里的真实画面（一大两小；小说是一格书架），下面直接写名字和数量，不另外套卡片。
 * 有新加的（[fresh]）时画面先放它们，下面写上新加了几个。私密的只画一把锁。手机上的文件夹带手机小标记
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryTile(
    modifier: Modifier, r: Root, stats: Counted?, private: Boolean,
    onClick: () -> Unit, onLongClick: (() -> Unit)?, showMenu: Boolean = r.isLocal, fresh: List<FreshGroup> = emptyList(),
) {
    val hiddenBooks by App.get().settings.novelHiddenRoots.state.collectAsState()
    val src = remember { MutableInteractionSource() }
    val usual = previewOf(r, stats, private)
    val picks = remember(fresh, usual) { Fresh.picks(fresh, usual) }
    val sub = when {
        stats != null -> (if (private) tr(MR.strings.private_) + " · " else "") + Format.brief(stats, books = r.key !in hiddenBooks)
        r.isLocal -> tr(MR.strings.folder_on_this_phone)
        else -> " "
    }
    Column(modifier.pressScale(src).combinedClickable(src, null, onClick = onClick, onLongClick = onLongClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).indication(src, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            when {
                picks.isEmpty() -> Icon(if (private) Icons.Rounded.Lock else iconOf(stats), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                picks.first().type == MediaType.BOOK -> BookShelf(picks.map { Format.stripExt(it.name) })
                picks.size < 3 -> Picture(r, picks.first(), Modifier.fillMaxSize())
                else -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Picture(r, picks[0], Modifier.weight(2f).fillMaxSize())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Picture(r, picks[1], Modifier.weight(1f).fillMaxSize())
                        Picture(r, picks[2], Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
            if (showMenu && onLongClick != null) IconButton(
                onLongClick, Modifier.align(Alignment.TopEnd).padding(Dimens.xs).size(32.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = Overlay.scrimLight, contentColor = Overlay.content),
            ) { Icon(Icons.Rounded.MoreVert, tr(MR.strings.manage_2), Modifier.size(Dimens.iconMd)) }
        }
        Row(Modifier.padding(top = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(r.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.isLocal) Icon(Icons.Rounded.PhoneAndroid, tr(MR.strings.on_this_phone), Modifier.padding(start = Dimens.xs).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // 放不下时省略前面的总数，新加了几个一直看得到
        Row {
            Text(sub, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Fresh.label(fresh)?.let {
                val dot = SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant)
                Text(buildAnnotatedString { withStyle(dot) { append(" · ") }; append(it) }, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Picture(r: Root, p: LibraryPreview.Pick, modifier: Modifier) {
    val repo = App.get().repo
    val song = p.type == MediaType.AUDIO
    val model = if (song) repo.coverModel(r, p.path) else freshState(repo.thumbModel(r, p.path), r, p.path) { if (value == null) value = repo.localThumb(r, p.path) }.value
    val sleeve = @Composable { if (song) SongSleeve(Format.nameOf(Format.parentOf(p.path)).ifEmpty { p.name }, Modifier.fillMaxSize()) }
    Box(modifier) {
        if (model == null) sleeve()
        else SubcomposeAsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, error = { sleeve() }, loading = { sleeve() })
    }
}
