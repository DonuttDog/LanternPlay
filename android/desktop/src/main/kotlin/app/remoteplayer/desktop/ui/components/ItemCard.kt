package app.remoteplayer.desktop.ui.components

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.Favorite
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.Root
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.data.showTitle
import app.remoteplayer.desktop.net.isExternal
import app.remoteplayer.desktop.storage.DesktopData
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.BookTile
import app.remoteplayer.desktop.ui.Screen
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.hoverScale
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.util.Format
import kotlinx.coroutines.launch

// 首页和私密库专页共用的几样：小标题、一张看过的卡片、「最近」和收藏的一行

/** 「继续」一排封面的高度；几类东西一样高，宽度按各自的样子（和手机一样） */
internal val CONTINUE_HEIGHT = 140.dp

/** 各类封面的宽高比：视频横的，漫画和小说像书，音乐是方的 */
private fun ratioOf(t: MediaType) = when (t) { MediaType.VIDEO -> 16f / 9f; MediaType.AUDIO -> 1f; else -> 0.71f }

internal fun widthAt(height: Dp, t: MediaType): Dp = height * ratioOf(t)

/** 一段的标题；右边的「清空」「添加」用次要文字的颜色，强调色留给播放和选中 */
@Composable
internal fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = Dimens.lg).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (action != null) QuietText(onAction) { Text(action) }
    }
}

/** 列表只露出前几条时，下面的「全部 N 条」 */
@Composable
internal fun MoreButton(open: Boolean, more: String, onClick: () -> Unit) = Row { QuietText(onClick) { Text(if (open) tr(MR.strings.collapse) else more) } }

/** 画面：[path] 为 null 或 [show] 关掉时只画图标。音乐的 [path] 是文件夹 */
@Composable
private fun Thumb(app: AppState, root: Root, path: String?, type: MediaType, show: Boolean, modifier: Modifier, shape: Shape = MaterialTheme.shapes.small) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (type == MediaType.AUDIO) SongSleeve(path?.ifEmpty { root.title } ?: root.title, Modifier.fillMaxSize())
        else Icon(if (type == MediaType.VIDEO) Icons.Rounded.Movie else Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (show && path != null) RemoteImage(app.api, if (type == MediaType.AUDIO) app.api.songCover(root, path) else app.api.thumbUrl(root, path), Modifier.fillMaxSize())
    }
}

/**
 * 看过的一样东西：封面（进度条压在封面底部里面）、名字、看到哪。
 * 漫画的封面是看到的那张；[thumbs] 关掉时不显示画面。
 */
@Composable
internal fun ItemCard(app: AppState, i: ShelfItem, note: String, thumbs: Boolean, modifier: Modifier, onClick: () -> Unit, menu: () -> List<ContextMenuItem>) = ContextMenuArea(menu) {
    val src = remember { MutableInteractionSource() }
    Column(modifier.hoverScale(src).clickable(src, null, onClick = onClick)) {
        val shape = if (i.type == MediaType.BOOK) MaterialTheme.shapes.small else MaterialTheme.shapes.medium
        Box(Modifier.fillMaxWidth().aspectRatio(ratioOf(i.type))) {
            if (i.type == MediaType.BOOK) BookCover(i.title, Modifier.fillMaxSize())
            else Thumb(app, i.root, i.cover, i.type, thumbs, Modifier.fillMaxSize(), shape)
            // 按下的涟漪只画在封面上：整张卡片裁圆角会切掉下面的字
            Box(Modifier.fillMaxSize().clip(shape).indication(src, ripple()))
            i.progress?.let { PictureProgress(it, Modifier.align(Alignment.BottomCenter).padding(Dimens.sm).fillMaxWidth()) }
        }
        Text(i.showTitle(), Modifier.padding(top = Dimens.sm), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 「最近」和收藏里一项在哪：库名和文件夹。听歌听的是整个库时名字就是库名，不重复写 */
internal fun whereIs(root: Root, path: String): String = when {
    path.isEmpty() -> tr(MR.strings.whole_library)
    root.isExternal -> Format.parentOf(path)
    else -> "${root.title}/${Format.parentOf(path)}".trimEnd('/')
}

/** 打开「继续」「最近」里的一项：漫画回到看到的那张，音乐打开那个文件夹（不在库里的歌直接放） */
internal suspend fun openEntry(app: AppState, root: Root, path: String, type: MediaType) = when (type) {
    MediaType.IMAGE -> app.openComic(root, path)
    MediaType.AUDIO -> if (root.isExternal) app.openIn(root, path) else app.nav.open(Screen.Browse(root, path))
    MediaType.BOOK -> app.openBook(root, path)
    MediaType.VIDEO -> app.openIn(root, path)
}

/** 接着看「继续」里的一项：音乐接着放。文件已经不在的从「继续」里拿掉，不然一直占着首页；它的进度留着 */
internal suspend fun continueEntry(app: AppState, i: ShelfItem) {
    val file = if (i.type == MediaType.IMAGE) i.cover ?: i.path else i.path
    when {
        i.type == MediaType.AUDIO && !i.root.isExternal -> app.continueMusic(i.root, i.path)
        !app.isGone(i.root, file) -> openEntry(app, i.root, i.path, i.type)
        // 只少了看到的那张，别的还在
        i.type == MediaType.IMAGE && !app.isFolderGone(i.root, i.path) -> app.nav.open(Screen.Browse(i.root, i.path))
        else -> { app.store.records.removeContinue(i.key); app.toast(tr(MR.strings.this_file_no_longer_exists_so_it_was)) }
    }
}

/** 一项的右键菜单。已经在那个文件夹里时 [goFolder] 为 false，不列「打开所在文件夹」 */
internal fun entryMenu(app: AppState, root: Root, path: String, type: MediaType, remove: String, onOpen: () -> Unit, goFolder: Boolean = true, onRemove: () -> Unit): List<ContextMenuItem> = listOfNotNull(
    ContextMenuItem(tr(MR.strings.open), onOpen),
    if (root.isExternal) ContextMenuItem(tr(MR.strings.show_in_folder)) { app.reveal(root, path) }
    else if (!goFolder) null
    else ContextMenuItem(tr(MR.strings.open_containing_folder)) { app.nav.open(Screen.Browse(root, if (type == MediaType.IMAGE || type == MediaType.AUDIO) path else Format.parentOf(path))) },
    ContextMenuItem(remove, onRemove),
)

@Composable
private fun Line(leading: @Composable () -> Unit, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(80.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.padding(start = Dimens.md)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 列表行左边的小图：视频、漫画、小说、音乐各按自己的样子，都占一样宽，文字才对得齐 */
@Composable
private fun SmallCover(app: AppState, root: Root, path: String, title: String, type: MediaType, store: DesktopData, thumbs: Boolean) = when (type) {
    MediaType.BOOK -> BookTile(title)
    MediaType.IMAGE -> Thumb(app, root, path, type, thumbs, Modifier.width(36.dp).aspectRatio(0.71f))
    MediaType.AUDIO -> Thumb(app, root, path, type, thumbs, Modifier.width(45.dp).aspectRatio(1f))
    MediaType.VIDEO -> Box {
        Thumb(app, root, path, type, thumbs, Modifier.width(80.dp).aspectRatio(16f / 9f))
        store.history.progressOf(root, path)?.let { p ->
            PictureProgress(p, Modifier.align(Alignment.BottomCenter).padding(Dimens.xs).width(72.dp))
        }
    }
}

/** 「最近」里的一行 */
@Composable
internal fun RecentRow(app: AppState, r: RecentEntry, subtitle: String, store: DesktopData, thumbs: Boolean, onClick: () -> Unit, menu: () -> List<ContextMenuItem>) = ContextMenuArea(menu) {
    val name = r.name.ifEmpty { r.rootRef.title }
    val file = r.type == MediaType.VIDEO || r.type == MediaType.BOOK || r.rootRef.isExternal
    val title = if (r.type == MediaType.VIDEO) Format.videoTitle(Format.stripExt(name)) else if (file) Format.stripExt(name) else name
    // 漫画的小图是看到的那张
    val cover = if (r.type == MediaType.IMAGE) store.history.reading[r.key]?.path.orEmpty() else r.path
    Line({ SmallCover(app, r.rootRef, cover, title, r.type, store, thumbs && !(r.type == MediaType.IMAGE && cover.isEmpty())) }, title, subtitle, onClick)
}

/** 收藏，两个一行 */
@Composable
internal fun FavoriteRows(app: AppState, list: List<Favorite>, store: DesktopData, thumbs: Boolean = true, columns: Int = 2) {
    val scope = rememberCoroutineScope()
    TwoColumns(list, columns) { f ->
        val root = f.rootRef
        val open: () -> Unit = { if (f.folder) app.nav.open(Screen.Browse(root, f.path)) else scope.launch { app.openIn(root, f.path) } }
        ContextMenuArea({ listOf(ContextMenuItem(tr(MR.strings.open), open), ContextMenuItem(tr(MR.strings.remove_from_favorites)) { app.store.records.toggleFavorite(root, f.path, f.name, f.folder) }) }) {
            val title = if (f.folder) f.name else Format.stripExt(f.name)
            Line({
                when (val t = f.type) {
                    null -> Box(Modifier.width(45.dp).aspectRatio(1f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MediaType.AUDIO -> Thumb(app, root, Format.parentOf(f.path), t, thumbs, Modifier.width(45.dp).aspectRatio(1f))
                    else -> SmallCover(app, root, f.path, title, t, store, thumbs)
                }
            }, title, whereIs(root, f.path), open)
        }
    }
}

/** 窗口宽时列表两个一行 */
@Composable
internal fun <T> TwoColumns(items: List<T>, columns: Int = 2, row: @Composable (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
    items.chunked(columns).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.lg)) {
            pair.forEach { Box(Modifier.weight(1f)) { row(it) } }
            if (pair.size < columns) Spacer(Modifier.weight(1f))
        }
    }
}
