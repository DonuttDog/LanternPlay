package app.remoteplayer.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.Root
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.data.showTitle
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.StoreData
import app.remoteplayer.ui.MenuRow
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.ui.theme.pressScale
import app.remoteplayer.util.Format

/** 「继续」一排封面的高度；几类东西一样高，宽度按各自的样子 */
val CONTINUE_HEIGHT = 124.dp

/** 各类封面的宽高比：视频横的，漫画和小说像书，音乐是方的 */
private fun ratioOf(t: MediaType) = when (t) { MediaType.VIDEO -> 16f / 9f; MediaType.AUDIO -> 1f; else -> 0.71f }

/** 一排同高的卡片里，这一张多宽 */
fun widthAt(height: Dp, t: MediaType): Dp = height * ratioOf(t)

/**
 * 看过的一样东西：封面（进度条压在封面底部里面）、名字、看到哪。首页「继续」、私密页的「继续」和书架共用。
 * 漫画的封面是看到的那张；[thumbs] 关掉时不显示画面。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemCard(i: ShelfItem, note: String, modifier: Modifier, thumbs: Boolean = true, onClick: () -> Unit, onLongClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Column(modifier.pressScale(src).combinedClickable(src, null, onClick = onClick, onLongClick = onLongClick)) {
        val shape = if (i.type == MediaType.BOOK) MaterialTheme.shapes.small else MaterialTheme.shapes.medium
        // 按下的涟漪只画在封面上：整张卡片裁圆角会切掉下面的字
        Box(Modifier.fillMaxWidth().aspectRatio(ratioOf(i.type))) {
            when (i.type) {
                MediaType.BOOK -> BookCover(i.title, Modifier.fillMaxSize())
                MediaType.VIDEO -> VideoThumb(i.root, i.path, null, Modifier.fillMaxSize(), shape = shape, show = thumbs)
                MediaType.AUDIO -> CoverArt(i.title, if (thumbs) App.get().repo.folderCoverModel(i.root, i.path) else null, CONTINUE_HEIGHT, shape = shape)
                MediaType.IMAGE -> VideoThumb(i.root, i.cover ?: "", null, Modifier.fillMaxSize(), shape = shape, show = thumbs && i.cover != null, ratio = ratioOf(i.type), icon = Icons.Rounded.Image)
            }
            Box(Modifier.fillMaxSize().clip(shape).indication(src, ripple()))
            i.progress?.let { p ->
                PictureProgress(p, Modifier.align(Alignment.BottomCenter).padding(Dimens.sm).fillMaxWidth())
            }
        }
        Text(i.showTitle(), Modifier.padding(top = Dimens.sm), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 「最近」和收藏里一项在哪：库名和文件夹。听歌听的是整个库时名字就是库名，不重复写 */
fun whereIs(root: Root, path: String): String = if (path.isEmpty()) tr(MR.strings.whole_library) else "${root.title}/${Format.parentOf(path)}".trimEnd('/')

/** 列表里左边的小图都占这么宽，几类东西混在一起时文字才对得齐 */
private val LEADING = 72.dp

@Composable
fun MixedLeading(content: @Composable () -> Unit) = Box(Modifier.width(LEADING), contentAlignment = Alignment.Center) { content() }

/** 「最近」里的一行 */
@Composable
fun RecentRow(
    r: RecentEntry, store: StoreData, subtitle: String, modifier: Modifier = Modifier, thumbs: Boolean = true, onClick: () -> Unit, onLongClick: () -> Unit,
) {
    val root = r.rootRef
    val name = r.name.ifEmpty { root.title }
    val page = store.history.reading[r.key]?.path
    MediaRow(
        when (r.type) { MediaType.VIDEO -> Format.videoTitle(Format.stripExt(name)); MediaType.BOOK -> Format.stripExt(name); else -> name }, subtitle,
        leading = {
            MixedLeading {
                when (r.type) {
                    MediaType.AUDIO -> CoverArt(name, if (thumbs) App.get().repo.folderCoverModel(root, r.path) else null, 48.dp)
                    MediaType.BOOK -> BookCover(Format.stripExt(name), Modifier.width(40.dp))
                    MediaType.IMAGE -> VideoThumb(root, page ?: "", null, Modifier.width(40.dp), show = thumbs && page != null, ratio = ratioOf(r.type), icon = Icons.Rounded.Image)
                    MediaType.VIDEO -> VideoThumb(root, r.path, if (thumbs) store.history.progressOf(root, r.path) else null, Modifier.fillMaxWidth(), show = thumbs, icon = Icons.Rounded.Movie)
                }
            }
        },
        onClick = onClick, onLongClick = onLongClick, modifier = modifier,
    )
}

/** 长按一项出来的菜单：打开所在文件夹、从这个列表移除 */
class ItemActions(val title: String, val root: Root, path: String, type: MediaType, val removeLabel: String, val onRemove: () -> Unit) {
    val folder = if (type == MediaType.IMAGE || type == MediaType.AUDIO) path else Format.parentOf(path)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemActionsSheet(m: ItemActions, onOpenFolder: (() -> Unit)?, onDismiss: () -> Unit) = ModalBottomSheet(onDismissRequest = onDismiss) {
    Text(m.title, Modifier.padding(horizontal = Dimens.xl).padding(bottom = Dimens.sm), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (onOpenFolder != null) MenuRow(Icons.Rounded.FolderOpen, tr(MR.strings.open_containing_folder)) { onDismiss(); onOpenFolder() }
    MenuRow(Icons.Rounded.Close, m.removeLabel) { onDismiss(); m.onRemove() }
}
