package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.util.Format

/**
 * 统一的媒体列表行：左侧区域（图标/封面/缩略图）+ 标题 + 副标题 + 右侧标记。
 * 所有列表（文件夹、视频、音乐、首页、搜索、队列）都用它，保证行高与间距一致。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    titleMaxLines: Int = 1,
    subtitleEnd: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = Dimens.lg, vertical = Dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.widthIn(min = Dimens.leading), contentAlignment = Alignment.CenterStart) { leading() }
        Column(Modifier.padding(start = Dimens.md).weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.bodyLarge, maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (highlighted) FontWeight.SemiBold else null,
            )
            if (!subtitle.isNullOrEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.xs)) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                subtitleEnd()
            }
        }
        trailing()
    }
    }
}

/** 收藏标记（琥珀色星标，统一尺寸） */
@Composable
fun FavoriteMark() = Icon(Icons.Rounded.Star, tr(MR.strings.favorite), Modifier.padding(start = Dimens.sm).size(Dimens.iconMd), tint = MaterialTheme.colorScheme.tertiary)

@Composable
fun FolderRow(root: Root, f: FolderEntry, favorite: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, note: String? = null, books: Boolean = false) {
    MediaRow(
        f.name, listOfNotNull(Format.counts(f, books), note).joinToString(" · "), leading = { FolderTile(root, f) }, onClick = onClick, onLongClick = onLongClick, titleMaxLines = 2,
        trailing = { if (favorite) FavoriteMark() },
    )
}

/** [title]：列表里去掉片源信息的名字；[left]：看到一半的还剩多久、或者「看过」，有它就不写日期 */
@Composable
fun VideoRow(root: Root, f: FileEntry, progress: Float?, favorite: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, playing: Boolean = false, title: String = Format.videoTitle(f.title), left: String? = null, mark: @Composable () -> Unit = {}) {
    MediaRow(
        title, listOf(left ?: Format.date(f.mtime), Format.size(f.size)).joinToString(" · "),
        leading = { VideoThumb(root, f.path, progress) }, onClick = onClick, onLongClick = onLongClick, titleMaxLines = 2, highlighted = playing,
        subtitleEnd = { if (f.subs.isNotEmpty()) Icon(Icons.Rounded.Subtitles, tr(MR.strings.has_subtitles), Modifier.size(Dimens.iconSm), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailing = { mark(); if (favorite) FavoriteMark() },
    )
}

@Composable
fun MusicRow(f: FileEntry, playing: Boolean, favorite: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, cover: Any? = null, mark: @Composable () -> Unit = {}) {
    val title = f.title
    val tags = buildList {
        add(Format.ext(f.name).uppercase())
        add(Format.size(f.size))
        if (f.lyrics != null) add(tr(MR.strings.lyrics))
    }
    MediaRow(
        title, tags.joinToString(" · "),
        leading = { PlayingCover(title, cover, playing) },
        onClick = onClick, onLongClick = onLongClick, highlighted = playing,
        trailing = { mark(); if (favorite) FavoriteMark() },
    )
}

/** 列表里的小封面：和书架上同一种颜色和题签，认得出是哪本 */
@Composable
fun BookTile(title: String) = Box(Modifier.width(Dimens.leading), contentAlignment = Alignment.CenterStart) { BookCover(title, Modifier.width(46.dp)) }

/** 小说；[progress] 是看到哪了（0~1），没看过为 null */
@Composable
fun BookRow(f: FileEntry, progress: Float?, favorite: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, mark: @Composable () -> Unit = {}) {
    MediaRow(
        f.title, listOfNotNull(Format.size(f.size), progress?.let { tr(MR.strings.watched_2, "%.1f".format(it * 100)) }).joinToString(" · "),
        leading = { BookTile(f.title) },
        onClick = onClick, onLongClick = onLongClick, titleMaxLines = 2,
        trailing = { mark(); if (favorite) FavoriteMark() },
    )
}

/** 封面；正在播放时叠一层半透明遮罩和跳动标记 */
@Composable
fun PlayingCover(title: String, cover: Any?, playing: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        CoverArt(title, cover, 48.dp)
        if (playing) {
            Box(Modifier.size(48.dp).background(Overlay.scrimMedium, MaterialTheme.shapes.small))
            Icon(Icons.Rounded.GraphicEq, tr(MR.strings.now_playing), tint = Overlay.content)
        }
    }
}
