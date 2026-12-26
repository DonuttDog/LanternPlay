package app.remoteplayer.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.SortBy
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.grouped
import app.remoteplayer.data.only
import app.remoteplayer.data.types
import app.remoteplayer.desktop.net.isExternal
import app.remoteplayer.desktop.ui.components.CONTINUE_HEIGHT
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.EmptyState
import app.remoteplayer.desktop.ui.components.ErrorState
import app.remoteplayer.desktop.ui.components.IconLabel
import app.remoteplayer.desktop.ui.components.ItemCard
import app.remoteplayer.desktop.ui.components.Loading
import app.remoteplayer.desktop.ui.components.PickItem
import app.remoteplayer.desktop.ui.components.PictureProgress
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.RandomBelow
import app.remoteplayer.desktop.ui.components.RemoteImage
import app.remoteplayer.desktop.ui.components.SearchField
import app.remoteplayer.desktop.ui.components.SectionTitle
import app.remoteplayer.desktop.ui.components.Tip
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.components.TopBar
import app.remoteplayer.desktop.ui.components.entryMenu
import app.remoteplayer.desktop.ui.components.widthAt
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.novel.NovelRecord
import app.remoteplayer.novel.percent
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.util.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun BrowserScreen(app: AppState, root: Root, path: String) {
    var listing by remember(root, path) { mutableStateOf<Listing?>(null) }
    var error by remember(root, path) { mutableStateOf<String?>(null) }
    var news by remember(root, path) { mutableStateOf<List<FreshGroup>>(emptyList()) }
    var attempt by remember { mutableIntStateOf(0) }
    val data by app.store.data.collectAsState()
    val sort = data.sortOf(root)
    LaunchedEffect(root, path, attempt, sort) {
        coroutineScope {
            // 和列表一起显示：晚一步插进来，会把正要点的往下推。慢了就不等
            val fresh = async { withTimeoutOrNull(500) { app.fresh.inFolder(root, path) } }
            runCatching { app.folders.list(root, path) }
                .onSuccess { val f = fresh.await().orEmpty(); news = f; listing = it; error = null }
                .onFailure { error = it.message ?: "读取文件夹失败" }
        }
    }
    val title = listing?.name?.takeIf { path.isNotEmpty() } ?: root.title
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = app.nav::back, subtitle = listing?.let { Format.counts(it.items.count { f -> f.isVideo }, it.items.count { f -> f.isAudio }, it.items.count { f -> f.isImage }, it.folders.size, it.items.count { f -> f.isBook }) }) {
            SortMenu(sort) { app.store.setSort(root, it) }
            TipButton(Icons.Rounded.Refresh, "刷新") { attempt++ }
            if (!root.isExternal) TipButton(Icons.Rounded.Search, "搜索（Ctrl+F）") { app.nav.open(Screen.Search(root)) }
        }
        val l = listing
        when {
            error != null && l == null -> ErrorState(error!!) { attempt++ }
            l == null -> Loading()
            l.isEmpty && l.notes.isEmpty() -> EmptyState("这个文件夹是空的")
            else -> ListingGrid(app, root, l.folders, l.items, if (path.isEmpty()) root.title else l.name, l.notes, data.history.reading[root.itemKey(path)],
                fresh = freshRow(app, root, path, news) { app.fresh.inFolder(root, path)?.let { news = it } },
            ) { RandomBelow(app, root, path, title, l) }
        }
    }
}

/** 「新加的」一排，和首页的「继续」一个样子；没有时返回 null。[reload] 在去掉了一些以后重新读 */
@Composable
private fun freshRow(app: AppState, root: Root, path: String, news: List<FreshGroup>, reload: suspend () -> Unit): (@Composable () -> Unit)? {
    if (news.isEmpty()) return null
    val data by app.store.data.collectAsState()
    val novels by app.store.novels.data.collectAsState()
    val priv by app.privacy.state.collectAsState()
    val scope = rememberCoroutineScope()
    val items = remember(news, data, novels, priv) { Fresh.withoutChased(root, Fresh.tidy(news, books = true), homeShelf(priv, data, novels).going, path) }
    var confirm by remember { mutableStateOf(false) }
    fun forget(f: suspend () -> Boolean) { scope.launch { if (f()) reload() else app.toast("连不上本机服务，没有去掉") } }
    fun open(g: FreshGroup) { Fresh.fileOf(g)?.let { scope.launch { app.openIn(root, it) } } ?: app.nav.open(Screen.Browse(root, g.path)) }
    if (confirm) Confirm("都当作看过？", "只是不再列在「新加的」里，文件不动，看到哪也不变。", "全部看过", { confirm = false }) { forget { app.fresh.clear(root, path) } }
    if (items.isEmpty()) return null
    return {
        Column(Modifier.padding(bottom = Dimens.lg)) {
            SectionTitle("新加的", "全部看过") { confirm = true }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Dimens.lg)) {
                items(items, key = { it.first }) { g ->
                    val card = Fresh.card(root, g)
                    ItemCard(app, card, Fresh.note(g), true, Modifier.width(widthAt(CONTINUE_HEIGHT, g.type)), { open(g) }) {
                        entryMenu(app, root, card.path, g.type, "从「新加的」去掉", { open(g) }) { forget { app.fresh.dismiss(root, g) } }
                            .filterNot { it.label == "打开所在文件夹" && (if (g.folder) g.path else Format.parentOf(g.first)) == path }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortMenu(sort: SortOrder, onChange: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Tip("排序") {
            QuietText({ open = true }) { IconLabel(if (sort.desc) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, sort.by.title) }
        }
        DropdownMenu(open, { open = false }) {
            SortBy.entries.forEach { s ->
                PickItem(s.title, s == sort.by) { onChange(sort.pick(s)); open = false }
            }
            androidx.compose.material3.HorizontalDivider()
            listOf(sort.by.descFirst, !sort.by.descFirst).forEach { d ->
                PickItem(sort.by.direction(d), d == sort.desc) { onChange(sort.copy(desc = d)); open = false }
            }
        }
    }
}

/** 文件夹 → 视频 → 音乐 → 图片 → 小说，最下面是折叠起来的说明类文本 [notes]。[spot] 是这个文件夹的图片上次看到哪张，[below] 是子文件夹前面的一行（连同子文件夹随机），[fresh] 是最上面「新加的」一排。有两类以上内容时可以筛选，「顺序」「随机」作用于筛选后的内容 */
@Composable
fun ListingGrid(app: AppState, root: Root, folders: List<FolderEntry>, items: List<FileEntry>, folderName: String, notes: List<FileEntry> = emptyList(), spot: ReadSpot? = null, fresh: (@Composable () -> Unit)? = null, below: (@Composable () -> Unit)? = null) {
    val data by app.store.data.collectAsState()
    val playing by app.playback.ui.collectAsState()
    val types = remember(items) { items.types() }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    val novels by app.store.novels.data.collectAsState()
    var picked by rememberSaveable { mutableStateOf<MediaType?>(null) }
    val filter = picked?.takeIf { it in types && types.size > 1 }
    val shown = remember(items, filter) { items.grouped().only(filter) }
    val playable = remember(shown) { shown.filter { it.playable } }
    val titles = remember(items) { Format.videoTitles(items.only(MediaType.VIDEO).map { it.title }) }
    val shape = remember(folders, types) { folderShape(folders, MediaType.VIDEO in types) }
    val min = when { types == listOf(MediaType.IMAGE) || filter == MediaType.IMAGE -> 170.dp; MediaType.VIDEO in types || shape == null || shape > 1f -> 220.dp; else -> 180.dp }
    fun start(f: FileEntry) {
        // 点正在放的那个：不重新开始，回到播放页
        val c = app.playback.current
        if (c != null && c.root.key == root.key && c.file.path == f.path) {
            if (!app.playback.isPlaying) app.playback.resume()
            app.nav.open(Screen.Player)
        } else app.play(root, playable, f, folderName)
    }
    // 各集在同一个文件夹里才算（搜索结果不算）
    val resume = remember(playable, data.history.positions, data.history.nextUp) {
        val eps = playable.filter { it.isVideo }.map { it.path }
        val folder = eps.map(Format::parentOf).distinct().singleOrNull() ?: return@remember null
        data.history.resume(root, folder, eps)
    }
    LazyVerticalGrid(
        GridCells.Adaptive(min),
        Modifier.fillMaxSize(),
        state = rememberLazyGridState(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(Dimens.lg),
        horizontalArrangement = Arrangement.spacedBy(Dimens.md),
    ) {
        val at = spot?.takeIf { it.index > 0 || it.before > 0 }?.let { s -> shown.only(MediaType.IMAGE).indexOfFirst { it.path == s.path } } ?: -1
        val bar = types.size > 1 || playable.size > 1 || at >= 0
        if (fresh != null && filter == null) item(key = "fresh", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                fresh()
                if (!bar) Text("全部", Modifier.padding(bottom = Dimens.md), style = MaterialTheme.typography.titleMedium) // 有按钮那一行时，它就把下面隔开了
            }
        }
        if (bar) item(key = "bar", span = { GridItemSpan(maxLineSpan) }) {
            // 只有一个主要的按钮：看过图的是「接着看」，其他是「顺序播放」
            Row(Modifier.fillMaxWidth().padding(bottom = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md), verticalAlignment = Alignment.CenterVertically) {
                if (types.size > 1) Row(Modifier.padding(end = Dimens.sm), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    FilterChip(filter == null, { picked = null }, label = { Text("全部") })
                    types.forEach { t -> FilterChip(filter == t, { picked = t }, label = { Text("${t.title} ${items.count { it.type == t }}") }) }
                }
                val images = shown.only(MediaType.IMAGE)
                if (at >= 0) {
                    val done = at == images.lastIndex
                    Button({ app.nav.open(Screen.Image(root, images, if (done) 0 else at)) }) { IconLabel(Icons.Rounded.Image, if (done) "从头看" else "接着看第 ${at + 1} 张") }
                    // 刚才点开了别的图：原来看到的那张还回得去
                    spot?.before?.takeIf { it in images.indices }?.let { b -> QuietButton({ app.nav.open(Screen.Image(root, images, b)) }) { IconLabel(Icons.AutoMirrored.Rounded.Undo, "回到第 ${b + 1} 张") } }
                }
                if (playable.isNotEmpty()) {
                    val inOrder: () -> Unit = { app.play(root, playable, null, folderName, shuffle = false) }
                    if (resume != null) {
                        // 放连续剧的文件夹：主按钮接着看那一集，不从第 1 集重来
                        val goOn = { start(playable.first { it.path == resume.first }) }
                        if (at >= 0) QuietButton(goOn) { IconLabel(Icons.Rounded.PlayArrow, "继续看${resume.second}") } else Button(goOn) { IconLabel(Icons.Rounded.PlayArrow, "继续看${resume.second}") }
                        QuietButton(inOrder) { IconLabel(Icons.Rounded.Replay, "从头播放") }
                    } else if (at >= 0) QuietButton(inOrder) { IconLabel(Icons.Rounded.PlayArrow, "顺序播放") } else Button(inOrder) { IconLabel(Icons.Rounded.PlayArrow, "顺序播放") }
                    QuietButton({ app.play(root, playable, null, folderName, shuffle = true) }) { IconLabel(Icons.Rounded.Shuffle, "随机播放") }
                    QuietButton({ app.playback.enqueue(root, playable, next = false) }) { IconLabel(Icons.AutoMirrored.Rounded.PlaylistAdd, "全部加入队列") }
                }
            }
        }
        if (below != null) item(key = "below", span = { GridItemSpan(maxLineSpan) }) { below() }
        items(folders, key = { "d:" + it.path }) { f -> FolderCard(app, root, f, shape) }
        types.filter { filter == null || it == filter }.forEach { t ->
            val files = shown.only(t)
            // 和上面的内容隔开，从新的一行开始
            if ((filter == null && types.size > 1) || folders.isNotEmpty()) item(key = "h:$t", span = { GridItemSpan(maxLineSpan) }) {
                Text(if (types.size == 1) t.title else "${t.title} ${files.size}", Modifier.padding(top = Dimens.md, bottom = Dimens.md), style = MaterialTheme.typography.titleMedium)
            }
            when (t) {
                MediaType.VIDEO -> items(files, key = { "f:" + it.path }) { f ->
                    VideoCard(
                        app, root, f, titles[f.title] ?: f.title, data.history.progressOf(root, f.path),
                        data.history.leftOf(root, f.path), app.store.key(root, f.path) in data.history.watched,
                    ) { start(f) }
                }
                MediaType.AUDIO -> items(files, key = { "f:" + it.path }, span = { GridItemSpan(maxLineSpan) }) { f ->
                    SongRow(app, root, f, playing = playing.current?.let { it.root.key == root.key && it.file.path == f.path } == true) { start(f) }
                }
                MediaType.IMAGE -> itemsIndexed(files, key = { _, it -> "f:" + it.path }) { i, f -> ImageCard(app, root, f) { app.nav.open(Screen.Image(root, files, i)) } }
                MediaType.BOOK -> items(files, key = { "f:" + it.path }, span = { GridItemSpan(maxLineSpan) }) { f -> BookRow(app, root, f, novels[root.itemKey(f.path)]) }
            }
        }
        if (notes.isNotEmpty() && (filter == null || filter == MediaType.BOOK)) {
            item(key = "nh", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(top = Dimens.md)) {
                    QuietText({ showNotes = !showNotes }) { IconLabel(if (showNotes) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, "${notes.size} 个说明类文本") }
                }
            }
            if (showNotes) items(notes, key = { "n:" + it.path }, span = { GridItemSpan(maxLineSpan) }) { f -> BookRow(app, root, f, null) }
        }
    }
}

/**
 * 这一页的文件夹画成多宽的图：漫画、照片是竖的，专辑是方的，视频是横的。同一页都一样，排得齐。
 * 一个有图的都没有时返回 null，画成一行一行的图标，免得满屏灰块
 */
internal fun folderShape(folders: List<FolderEntry>, withVideos: Boolean): Float? = when {
    folders.none { it.hasCover || it.preview.isNotEmpty() } -> null
    withVideos || folders.any { it.videos > 0 } -> 16f / 9f
    folders.count { it.images > 0 } * 2 > folders.size -> 0.8f
    else -> 1f
}

/** 文件夹的图：封面，或者里面第一个视频、图片的画面 */
private fun pictureOf(app: AppState, root: Root, f: FolderEntry) = when {
    f.hasCover -> app.api.folderCoverUrl(root, f.path)
    f.preview.isNotEmpty() -> app.api.thumbUrl(root, f.preview)
    else -> null
}

/** 一个文件夹。[shape] 是图的宽高比（见 [folderShape]），图的上面露出一条边，看得出是一叠 */
@Composable
private fun FolderCard(app: AppState, root: Root, f: FolderEntry, shape: Float?) = ContextMenuArea({
    listOfNotNull(ContextMenuItem("打开") { app.nav.open(Screen.Browse(root, f.path)) }, favoriteItem(app, root, f.path, f.name, folder = true), if (f.images > 0) shelfItem(app, root, f.path, f.name, MediaType.IMAGE) else null)
}) {
    val data by app.store.data.collectAsState()
    val read = data.history.reading[root.itemKey(f.path)]
    val note = listOfNotNull(Format.counts(f, books = true).ifEmpty { null }, read?.let { "看到 ${it.index + 1}/${it.count}" }).joinToString(" · ")
    val picture = pictureOf(app, root, f)
    @Composable
    fun words(modifier: Modifier) = Column(modifier) {
        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(note, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (shape == null) Row(
        Modifier.padding(bottom = Dimens.md).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { app.nav.open(Screen.Browse(root, f.path)) }.padding(horizontal = Dimens.lg, vertical = Dimens.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        words(Modifier.padding(start = Dimens.md).weight(1f))
    }
    else Column(Modifier.padding(bottom = Dimens.md).clip(MaterialTheme.shapes.medium).clickable { app.nav.open(Screen.Browse(root, f.path)) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(0.86f).height(4.dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
        Spacer(Modifier.height(2.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(shape).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
            RemoteImage(app.api, picture, Modifier.fillMaxSize(), alignment = if (shape < 1f) Alignment.TopCenter else Alignment.Center)
            if (read != null && read.count > 0) PictureProgress((read.index + 1f) / read.count, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(Dimens.sm))
        }
        words(Modifier.fillMaxWidth().padding(horizontal = Dimens.xs, vertical = Dimens.sm))
    }
}

/** 右键菜单里的「收藏」：收藏的在首页（私密库的在私密库专页）。不在库里的文件没有 */
private fun favoriteItem(app: AppState, root: Root, path: String, name: String, folder: Boolean = false): ContextMenuItem? {
    if (root.isExternal) return null
    val on = app.store.records.isFavorite(root, path)
    return ContextMenuItem(if (on) "取消收藏" else "收藏") {
        app.store.records.toggleFavorite(root, path, name, folder)
        app.toast(if (on) "已取消收藏" else if (app.privacy.isPrivate(root.key)) "已收藏到私密库页面" else "已收藏到首页")
    }
}

/** 右键菜单里的「加入书架」：只有私密库有，书架在私密库专页里。看过的自动在书架上，没看过的可以在这里加 */
private fun shelfItem(app: AppState, root: Root, path: String, name: String, type: MediaType): ContextMenuItem? {
    if (!app.privacy.isPrivate(root.key)) return null
    val roots = setOf(root.key)
    val key = root.itemKey(path)
    val on = Shelf.shelf(roots::contains, Shelf.read(roots::contains, app.store.history.reading, app.store.novels.data.value), app.store.shelf.data.value).any { it.key == key }
    return ContextMenuItem(if (on) "从书架移除" else "加入书架") {
        if (on) app.store.shelf.removeFromShelf(key) else app.store.shelf.addToShelf(root, path, name, type)
        app.toast(if (on) "已从书架移除" else "已加入私密库页面的书架")
    }
}

/** 一本小说；[record] 是看到哪，说明类文本不记 */
@Composable
private fun BookRow(app: AppState, root: Root, f: FileEntry, record: NovelRecord?) = ContextMenuArea({
    listOfNotNull(
        ContextMenuItem("看") { app.openBook(root, f.path, f.isNote) },
        favoriteItem(app, root, f.path, f.name),
        if (f.isNote) null else shelfItem(app, root, f.path, f.name, MediaType.BOOK),
        ContextMenuItem("在文件夹中显示") { app.reveal(root, f.path) },
    )
}) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { app.openBook(root, f.path, f.isNote) }.padding(horizontal = Dimens.md, vertical = Dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookTile(f.title)
        val read = record?.takeIf { it.updated > 0 }
        Column(Modifier.padding(start = Dimens.md).weight(1f)) {
            Text(f.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(Format.ext(f.name).uppercase(), Format.size(f.size), read?.let { if (it.progress >= 0.999f) "看完了" else "看到 ${percent(it.progress)}" }, read?.chapter?.ifEmpty { null }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 列表里的小封面：和书架上同一种颜色和题签 */
@Composable
internal fun BookTile(title: String) = BookCover(title, Modifier.width(38.dp))

@Composable
private fun ImageCard(app: AppState, root: Root, f: FileEntry, onClick: () -> Unit) = ContextMenuArea({
    listOfNotNull(ContextMenuItem("查看", onClick), favoriteItem(app, root, f.path, f.name), ContextMenuItem("在文件夹中显示") { app.reveal(root, f.path) })
}) {
    Column(Modifier.padding(bottom = Dimens.md).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
            RemoteImage(app.api, app.api.thumbUrl(root, f.path), Modifier.fillMaxSize())
        }
        Text(f.name, Modifier.padding(horizontal = Dimens.xs, vertical = Dimens.sm), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VideoCard(app: AppState, root: Root, f: FileEntry, title: String, progress: Float?, left: String?, watched: Boolean, onClick: () -> Unit) = ContextMenuArea({
    listOfNotNull(
        ContextMenuItem("播放", onClick),
        ContextMenuItem("下一个播放") { app.playback.enqueue(root, listOf(f), next = true) },
        ContextMenuItem("加入队列") { app.playback.enqueue(root, listOf(f), next = false) },
        favoriteItem(app, root, f.path, f.name),
        if (!app.store.rules.keepsProgress(root, f.path)) null else ContextMenuItem(if (watched) "标为没看过" else "标为看过") { app.store.records.setWatched(root, f.path, !watched) },
        ContextMenuItem("在文件夹中显示") { app.reveal(root, f.path) },
    )
}) {
    Column(Modifier.padding(bottom = Dimens.md).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            RemoteImage(app.api, app.api.thumbUrl(root, f.path), Modifier.fillMaxSize())
            if (progress != null) {
                PictureProgress(progress, Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(Dimens.sm))
            } else if (watched) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(Dimens.sm).clip(CircleShape).background(Color(0xB0000000)).padding(start = 6.dp, end = Dimens.sm, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = Color.White)
                    Text("看过", Modifier.padding(start = 2.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(title, Modifier.padding(start = Dimens.xs, end = Dimens.xs, top = Dimens.sm, bottom = 2.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Text(
            listOfNotNull(left, Format.size(f.size), "字幕".takeIf { f.subs.isNotEmpty() }).joinToString(" · "),
            Modifier.padding(start = Dimens.xs, bottom = Dimens.sm), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SongRow(app: AppState, root: Root, f: FileEntry, playing: Boolean, onClick: () -> Unit) = ContextMenuArea({
    listOfNotNull(
        ContextMenuItem("播放", onClick),
        ContextMenuItem("下一个播放") { app.playback.enqueue(root, listOf(f), next = true) },
        ContextMenuItem("加入队列") { app.playback.enqueue(root, listOf(f), next = false) },
        favoriteItem(app, root, f.path, f.name),
        ContextMenuItem("在文件夹中显示") { app.reveal(root, f.path) },
    )
}) {
    var hover by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(MaterialTheme.shapes.medium)
            .onPointerEvent(PointerEventType.Enter) { hover = true }.onPointerEvent(PointerEventType.Exit) { hover = false }
            .clickable(onClick = onClick).padding(horizontal = Dimens.md, vertical = Dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            SongSleeve(f.title, Modifier.fillMaxSize())
            RemoteImage(app.api, app.api.coverUrl(root, f.path), Modifier.fillMaxSize())
        }
        Column(Modifier.padding(start = Dimens.md).weight(1f)) {
            Text(f.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(
                listOfNotNull(Format.ext(f.name).uppercase(), Format.size(f.size), "歌词".takeIf { f.lyrics != null }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (playing) Icon(Icons.Rounded.GraphicEq, "正在播放", Modifier.padding(horizontal = Dimens.md), tint = MaterialTheme.colorScheme.primary)
        // 鼠标移到这一行才出现，右键菜单里也有
        if (hover) {
            TipButton(Icons.AutoMirrored.Rounded.PlaylistPlay, "下一个播放", Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) { app.playback.enqueue(root, listOf(f), next = true) }
            TipButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "加入队列", Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) { app.playback.enqueue(root, listOf(f), next = false) }
        }
    }
}

/** 找文件；[root] 为 null 时找首页上的所有库（私密库的不找，也不提），有好几个库都找到时在上面切换 */
@Composable
fun SearchScreen(app: AppState, root: Root?) {
    var q by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<List<Pair<Root, SearchResult>>?>(null) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(q, attempt) {
        result = null; searchError = null
        if (q.isBlank()) return@LaunchedEffect
        delay(250)
        runCatching {
            val roots = root?.let(::listOf) ?: app.api.info().roots.map(Root::of).filterNot { app.privacy.isPrivate(it.key) }
            // 有的库出错（比如硬盘没接上）时跳过它，都出错才算失败
            val all = coroutineScope { roots.map { r -> async { runCatching { r to app.api.search(r, q.trim()) }.onFailure { if (it is CancellationException) throw it } } }.awaitAll() }
            all.mapNotNull { it.getOrNull() }.ifEmpty { all.firstOrNull()?.getOrThrow(); emptyList() }
        }
            .onSuccess { found -> result = found.filterNot { it.second.isEmpty } }
            .onFailure { if (it is CancellationException) throw it else searchError = it.message ?: "搜索失败" }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (root == null) "搜索所有媒体库" else "搜索「${root.title}」", onBack = app.nav::back)
        SearchField(q, { q = it }, "文件或文件夹名", Modifier.padding(horizontal = Dimens.lg).widthIn(max = 720.dp).fillMaxWidth().focusRequester(focus))
        val r = result
        when {
            q.isBlank() -> EmptyState("找文件和文件夹", Icons.Rounded.Search, "输入名字里的几个字就行")
            searchError != null -> ErrorState(searchError!!) { attempt++ }
            r == null -> Loading()
            r.isEmpty() -> EmptyState("没有找到「${q.trim()}」", Icons.Rounded.SearchOff, "换个短一点的词试试")
            else -> {
                val (at, found) = r.firstOrNull { it.first.key == picked } ?: r.first()
                if (r.size > 1) Row(Modifier.padding(start = Dimens.lg, top = Dimens.sm, end = Dimens.lg).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    r.forEach { (lib, x) -> FilterChip(lib.key == at.key, { picked = lib.key }, label = { Text("${lib.title} ${x.folders.size + x.items.size}") }) }
                }
                key(at.key) { ListingGrid(app, at, found.folders, found.items, "搜索结果") }
            }
        }
    }
}
