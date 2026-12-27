package app.remoteplayer.ui

import app.remoteplayer.download.DlWait
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.Routes
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.SortBy
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.grouped
import app.remoteplayer.data.only
import app.remoteplayer.data.types
import app.remoteplayer.download.DlState
import app.remoteplayer.download.Offline
import app.remoteplayer.i18n.*
import app.remoteplayer.openFolder
import app.remoteplayer.openImage
import app.remoteplayer.openPlayer
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.BookRow
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.DownloadDialog
import app.remoteplayer.ui.components.DownloadMark
import app.remoteplayer.ui.components.EmptyState
import app.remoteplayer.ui.components.ErrorState
import app.remoteplayer.ui.components.FastScrollbar
import app.remoteplayer.ui.components.FavoriteMark
import app.remoteplayer.ui.components.FolderRow
import app.remoteplayer.ui.components.FreshRow
import app.remoteplayer.ui.components.ItemActions
import app.remoteplayer.ui.components.ItemActionsSheet
import app.remoteplayer.ui.components.LevelActions
import app.remoteplayer.ui.components.LoadingState
import app.remoteplayer.ui.components.MiniPlayer
import app.remoteplayer.ui.components.MusicRow
import app.remoteplayer.ui.components.QuietButton
import app.remoteplayer.ui.components.RandomBelow
import app.remoteplayer.ui.components.RemoveDownloadsDialog
import app.remoteplayer.ui.components.SectionHeader
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.components.VideoRow
import app.remoteplayer.ui.components.VideoThumb
import app.remoteplayer.ui.components.nameOfKey
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.components.videoNote
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.pressScale
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Errors
import app.remoteplayer.util.Format
import app.remoteplayer.util.Notice
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 打开文件夹时最多等「新加的」这么久 */
private const val FRESH_WAIT = 800L

/** [saved]：从「已下载」进来的，先只列下载到手机上的 */
class BrowseVM(val root: Root, val path: String, saved: Boolean = false) : ViewModel() {
    data class UiState(val loading: Boolean = true, val listing: Listing? = null, val error: String? = null, val fresh: List<FreshGroup> = emptyList())

    private val app = App.get()
    /** 只看哪一类；null 是全部 */
    var filter by mutableStateOf<MediaType?>(null)
    /** 现在只列下载到手机上的 */
    var saved by mutableStateOf(saved)
        private set
    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()
    private var loading: Job? = null

    init {
        load()
        watchFresh()
        // 「显示小说」是整个库的：在子文件夹里改了之后，返回来的上一层也要重新读
        viewModelScope.launch { app.settings.novelHiddenRoots.state.map { root.key in it }.distinctUntilChanged().drop(1).collect { load() } }
        // 只列已下载的时候，下完一个、删掉一个都要跟着变
        viewModelScope.launch {
            app.downloads.items.map { m -> m.values.filter { it.root == root.key && it.complete }.map { it.path } }.distinctUntilChanged().drop(1).collect { if (this@BrowseVM.saved) load() }
        }
    }

    fun showAll() { saved = false; _ui.value = UiState(); load() }

    /** 打开过一样东西（在播放页、看图页里报的）：趁这一页还没显示出来，把它从「新加的」里去掉 */
    private fun watchFresh() = viewModelScope.launch { app.fresh.changes.drop(1).collect { if (visible) stale = true else refreshFresh() } }

    /** 点了「重试」：先重新找电脑，它可能刚开机、换了地址 */
    fun retry() {
        if (!root.isLocal) app.api.connection.invalidate()
        load()
    }

    private suspend fun listing(): Listing {
        if (!saved) return app.repo.list(root, path)
        return app.repo.listDownloaded(root, path) ?: Listing(root.key, path, Format.nameOf(path))
    }

    fun load() {
        loading?.cancel() // 先发的后到会盖掉新的，例如刚从只列已下载换成显示全部
        loading = viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = true, error = null)
            _ui.value = try {
                // 和列表一起显示：晚一步插进来，会把正要点的往下推。慢了就不等，下次进来再列
                val fresh = async { withTimeoutOrNull(FRESH_WAIT) { app.fresh.inFolder(root, path) } }
                val l = listing().let { it.copy(items = it.items.grouped()) }
                UiState(false, l, fresh = if (l.offline || saved) { fresh.cancel(); emptyList() } else fresh.await().orEmpty())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // 已经有旧列表时页面不会显示错误，提示一下刷新没成功
                if (_ui.value.listing != null) AppMessages.show(tr(MR.strings.couldnt_refresh, Errors.friendly(e, tr(MR.strings.cant_connect))))
                UiState(false, _ui.value.listing, Errors.friendly(e, tr(MR.strings.couldnt_load)), _ui.value.fresh)
            }
        }
    }

    /** 这一页正显示着。显示着时不自己去掉打开过的：下面的内容会往上跳，正要点的就点错了 */
    var visible = false
        set(on) { field = on; if (!on && stale) refreshFresh() }
    private var stale = false

    /** 重新读「新加的」；没读到就还用原来的 */
    fun refreshFresh() {
        stale = false
        if (_ui.value.fresh.isEmpty()) return
        viewModelScope.launch { app.fresh.inFolder(root, path)?.let { f -> _ui.update { it.copy(fresh = f) } } }
    }
}

/**
 * 播放一份列表。视频打开播放页，歌曲留在原来的页面、由底部播放条控制。
 * 点的就是正在放的那个时，不重头来，直接打开播放页。
 */
fun NavHostController.playFiles(root: Root, path: String, files: List<FileEntry>, start: FileEntry?, shuffle: Boolean? = null) {
    val playback = App.get().playback
    val cur = playback.current
    if (start != null && cur != null && cur.root.key == root.key && cur.file.path == start.path) {
        if (cur.isVideo) App.get().events.watched(root, cur.file.path, cur.file.name) // 接着放也算刚看过
        openPlayer()
        if (!playback.ui.value.isPlaying) playback.play()
        return
    }
    playback.play(root, files, start, Format.nameOf(path).ifEmpty { root.title }, shuffle)
    if (playback.current?.isVideo == true) openPlayer()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(nav: NavHostController, root: Root, path: String, saved: Boolean = false) {
    val app = App.get()
    val vm: BrowseVM = viewModel(key = "${root.key}:$path") { BrowseVM(root, path, saved) }
    val ui by vm.ui.collectAsState()
    val store by app.store.data.collectAsState()
    val playing by app.playback.ui.collectAsState()
    var sortMenu by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<MenuTarget?>(null) }
    val sort = store.sorts[root.key] ?: SortOrder()
    val gridPref by app.settings.videoGrid.state.collectAsState()
    var loadedSort by remember { mutableStateOf(sort) }
    DisposableEffect(vm) { vm.visible = true; onDispose { vm.visible = false } }
    LaunchedEffect(sort) { if (sort != loadedSort) { loadedSort = sort; vm.load() } }
    val types = ui.listing?.items.orEmpty().types()
    val filter = vm.filter.takeIf { it in types && types.size > 1 }
    val grid = gridPref && MediaType.VIDEO in types

    val title = if (path.isEmpty()) root.title else Format.nameOf(path)
    val favs = store.history.favorites.filter { it.root == root.key }.map { it.path }.toSet()
    val dls by app.downloads.items.collectAsState()
    /** 要下载的文件夹（打开下载对话框） */
    var dlFolder by remember { mutableStateOf<String?>(null) }
    val noBooks by app.settings.novelHiddenRoots.state.collectAsState()
    val showBooks = root.key !in noBooks
    fun showBooks(on: Boolean) = app.settings.novelHiddenRoots.set(if (on) noBooks - root.key else noBooks + root.key)
    /** 说明之类的小文本展开了没有 */
    var showNotes by rememberSaveable { mutableStateOf(false) }
    val novels by app.novels.data.collectAsState()
    val priv = privateNow()
    val fresh = remember(ui.fresh, showBooks, store, novels, priv) {
        if (ui.fresh.isEmpty()) emptyList()
        else Fresh.withoutChased(root, Fresh.tidy(ui.fresh, showBooks) { app.store.readMode(root, it) }, shelfHome(priv, store, novels).going, path)
    }
    var freshMenu by remember { mutableStateOf<FreshGroup?>(null) }
    var confirmFresh by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    /** 从「新加的」里去掉；没连上电脑时说一声 */
    fun forget(f: suspend () -> Boolean) { scope.launch { if (f()) vm.refreshFresh() else AppMessages.show(tr(MR.strings.cant_reach_the_pc_so_nothing_was)) } }
    fun dlOf(f: FileEntry) = dls[Offline.key(root.key, f.path)]

    val gridState = rememberLazyGridState()
    val l0 = ui.listing
    val hasList = l0 != null && !(l0.isEmpty && l0.hiddenBooks == 0 && l0.notes.isEmpty())
    /** 大标题滚出去以后，顶栏接着显示名字和播放按钮 */
    val collapsed by remember { derivedStateOf { gridState.firstVisibleItemIndex > 0 } }
    val shown = l0?.items.orEmpty().only(filter)
    val queue = shown.filter { it.playable }
    fun playAll(shuffle: Boolean) = nav.playFiles(root, path, queue, null, shuffle)
    // 放连续剧的文件夹：主按钮接着看那一集，不从第 1 集重来
    val resume = remember(queue, store.history.positions, store.history.nextUp) {
        store.history.resume(root, path, queue.filter { it.isVideo }.map { it.path })
    }
    fun goOn() = nav.playFiles(root, path, queue, queue.first { it.path == resume!!.first })

    Scaffold(
        topBar = {
            AppTopBar(if (collapsed || !hasList) title else "", onBack = { nav.popBackStack() }, actions = {
                val small = collapsed && hasList
                if (small && queue.isNotEmpty()) {
                    IconButton(onClick = { if (resume != null) goOn() else playAll(false) }) { Icon(Icons.Rounded.PlayArrow, resume?.let { tr(MR.strings.continue__2, it.second) } ?: tr(MR.strings.play_in_order), tint = MaterialTheme.colorScheme.primary) }
                    IconButton(onClick = { playAll(true) }) { Icon(Icons.Rounded.Shuffle, tr(MR.strings.shuffle)) }
                }
                IconButton(onClick = { nav.navigate(Routes.search(root, path)) }) { Icon(Icons.Rounded.Search, tr(MR.strings.search_2)) }
                if (path.isNotEmpty() && !small) {
                    val fav = path in favs
                    IconButton(onClick = { app.store.records.toggleFavorite(root, path, title, folder = true) }) {
                        Icon(
                            if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (fav) tr(MR.strings.remove_from_favorites) else tr(MR.strings.add_folder_to_favorites),
                            tint = if (fav) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!root.isLocal && ui.listing?.offline == false && !(small && queue.isNotEmpty())) IconButton(onClick = { dlFolder = path }, Modifier.tag("folder-download")) {
                    Icon(Icons.Rounded.Download, tr(MR.strings.download_to_this_phone))
                }
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, tr(MR.strings.sort_and_view)) }
            })
        },
        bottomBar = { MiniPlayer(onOpen = { nav.openPlayer() }) },
    ) { pad ->
        PullToRefreshBox(isRefreshing = ui.loading && ui.listing != null, onRefresh = { if (ui.listing?.offline == true) vm.retry() else vm.load() }, modifier = Modifier.padding(pad).fillMaxSize().tag("folder")) {
            val l = ui.listing
            // 加载中 / 出错 / 空 / 内容之间、换筛选时：快速交叉淡化，不移动
            val phase = when { l == null && ui.loading -> "loading"; l == null -> "error"; l.isEmpty && l.hiddenBooks == 0 && l.notes.isEmpty() -> "empty"; else -> "list:" + filter }
            val qt = LocalTiming.current
            androidx.compose.animation.Crossfade(phase, animationSpec = tween(qt.quick + 60), label = "browse") { ph ->
            if (ph != phase) return@Crossfade Box(Modifier.fillMaxSize()) // 旧状态的数据已经换掉，淡出时只留空白
            when {
                l == null && ui.loading -> LoadingState()
                l == null -> ErrorState(ui.error ?: tr(MR.strings.couldnt_load), title = tr(MR.strings.couldnt_load)) { vm.retry() }
                vm.saved && l.isEmpty && l.hiddenBooks == 0 && l.notes.isEmpty() -> EmptyState(
                    Icons.Rounded.Download, tr(MR.strings.nothing_has_finished_downloading_here), tr(MR.strings.finished_downloads_show_up_here), actionLabel = tr(MR.strings.show_all_3), onAction = { vm.showAll() },
                )
                l.isEmpty && l.hiddenBooks == 0 && l.notes.isEmpty() -> EmptyState(
                    Icons.Rounded.FolderOpen, tr(MR.strings.this_folder_is_empty),
                    if (root.isLocal) tr(MR.strings.put_videos_songs_pictures_or_books_in) else tr(MR.strings.put_videos_songs_pictures_or_books_in_2),
                )
                else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val cols = imageColumns(LocalConfiguration.current.screenWidthDp.coerceAtMost(1400).dp)
                    val images = shown.only(MediaType.IMAGE)
                    if (vm.saved) SavedBanner(Modifier.widthIn(max = Dimens.maxContentWidth)) { vm.showAll() }
                    if (l.offline) {
                        OfflineBanner(Modifier.widthIn(max = Dimens.maxContentWidth)) { vm.retry() }
                        // 后台重新找到电脑后换回完整列表
                        val link by App.get().api.connection.link.collectAsState()
                        LaunchedEffect(link) { if (link != null) vm.load() }
                    }
                    // 关掉了「显示小说」、文件夹里又只有小说：说一声，免得以为是空的
                    if (l.hiddenBooks > 0 && l.isEmpty) HiddenBooks(l.hiddenBooks, Modifier.widthIn(max = Dimens.maxContentWidth)) { showBooks(true) }
                    // 只列已下载的时候不把这份列表交给看图页，让它自己取整个文件夹的：看到第几张、看完没有都按整本算
                    fun openPic(f: FileEntry) = if (vm.saved) nav.openImage(root, f.path) else nav.openImage(root, path, images, f)
                    // 上次在这个文件夹看到哪张图
                    val spot = store.history.reading[root.itemKey(path)]?.takeIf { it.index > 0 || it.before > 0 }
                    val spotFile = spot?.let { s -> images.firstOrNull { it.path == s.path } }
                    val reading = spotFile != null && filter.let { it == null || it == MediaType.IMAGE }
                    val titles = remember(l) { Format.videoTitles(l.items.only(MediaType.VIDEO).map { it.title }) }
                    // 视频网格一行几个，自己分行：和标题、文件夹行的左右边对得齐
                    val vcols = (LocalConfiguration.current.screenWidthDp.coerceAtMost(1400) / 190).coerceAtLeast(2)
                    // 长文件夹右边有快速滚动条，拖动时显示滑到的文件名
                    Box(Modifier.widthIn(max = if (grid || images.isNotEmpty()) 1400.dp else Dimens.maxContentWidth).fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(1),
                        modifier = Modifier.fillMaxSize(),
                        state = gridState,
                        contentPadding = PaddingValues(bottom = Dimens.lg),
                    ) {
                        item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                FolderHead(root, path, title, l, showBooks) { target -> nav.goToFolder(root, path, target, vm.saved) }
                                if (queue.isNotEmpty()) LevelActions(resume?.second, onResume = ::goOn, onPlayAll = { playAll(false) }, onShuffle = { playAll(true) })
                                RandomBelow(root, path, title, l, vm.saved) { r ->
                                    if (r.type == MediaType.IMAGE && vm.saved) nav.openImage(root, r.start!!.path) else if (r.type == MediaType.IMAGE) nav.openImage(root, r.folder, r.files, r.start!!) else nav.playFiles(root, r.folder, r.files, r.start, shuffle = r.start == null)
                                }
                                // 只列已下载的时候，第几张、共几张照记录里的说：它们是按整个文件夹数的
                                if (reading && vm.saved) ContinueReading(spot!!.index, spot.count, null) { openPic(if (it == null) spotFile!! else images.first()) }
                                else if (reading) ContinueReading(images.indexOf(spotFile), images.size, spot!!.before.takeIf { it in images.indices }) { openPic(it?.let(images::get) ?: spotFile!!) }
                                Spacer(Modifier.height(Dimens.xs))
                            }
                        }
                        if (fresh.isNotEmpty() && filter == null) item(key = "fresh", span = { GridItemSpan(maxLineSpan) }) {
                            Column { FreshRow(root, fresh, onClear = { confirmFresh = true }, onOpen = { g ->
                                Fresh.fileOf(g)?.let { scope.launch { openFileInFolder(nav, root, it) } } ?: nav.openFolder(root, g.path)
                            }) { freshMenu = it }
                            if (types.size < 2) SectionHeader(tr(MR.strings.all)) else Spacer(Modifier.height(Dimens.md)) } // 有筛选时，筛选那一行就把下面隔开了
                        }
                        // 筛选停在顶栏下面，滚动时一直点得到
                        if (types.size > 1) stickyHeader(key = "types") { TypeFilter(l.items, types, filter) { vm.filter = it } }
                        val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                        // 筛选只筛文件，子文件夹一直在，免得要先切回「全部」才能进去
                        items(l.folders, key = { "d:" + it.path }, span = { full() }) { f ->
                            FolderRow(
                                root, f, f.path in favs, onClick = { nav.openFolder(root, f.path, vm.saved) }, onLongClick = { menuFor = MenuTarget(f.path, f.name, comic = f.images > 0, episodes = f.videos > 1) }, books = showBooks,
                                note = listOfNotNull(
                                    store.history.reading[root.itemKey(f.path)]?.let { tr(MR.strings.at, it.index + 1, it.count) },
                                    Offline.doneIn(dls.values, root.key, f.path).takeIf { it > 0 && !l.offline }?.let { tr(MR.strings.downloaded_2, it) }.takeIf { !vm.saved },
                                ).joinToString(" · ").ifEmpty { null },
                            )
                        }
                        // 有两类以上时各类前面加一行小标题
                        fun header(t: MediaType, count: String) {
                            if (filter == null && types.size > 1) item(key = "h:$t", span = full) { SectionHeader("${t.title} · $count") }
                        }
                        fun current(f: FileEntry) = playing.current?.let { it.root.key == root.key && it.file.path == f.path } == true
                        val videos = shown.only(MediaType.VIDEO)
                        if (videos.isNotEmpty()) {
                            header(MediaType.VIDEO, trn(MR.plurals.items, videos.size, videos.size))
                            fun open(f: FileEntry) = nav.playFiles(root, path, queue, f)
                            fun menu(f: FileEntry) { menuFor = MenuTarget(f.path, f.name, f) }
                            fun name(f: FileEntry) = titles[f.title] ?: f.title
                            if (grid) items(videos.chunked(vcols), key = { "f:" + it.first().path }) { row ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                                    row.forEach { f ->
                                        VideoGridCell(root, f, name(f), store.history.videoNote(root, f.path), store.history.progressOf(root, f.path), f.path in favs, current(f), Modifier.weight(1f), { open(f) }, { menu(f) }) { DownloadMark(dlOf(f), f) }
                                    }
                                    repeat(vcols - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            } else items(videos, key = { "f:" + it.path }) { f ->
                                VideoRow(
                                    root, f, store.history.progressOf(root, f.path), f.path in favs, { open(f) }, { menu(f) }, playing = current(f),
                                    title = name(f), left = store.history.videoNote(root, f.path),
                                ) { DownloadMark(dlOf(f), f) }
                            }
                        }
                        val songs = shown.only(MediaType.AUDIO)
                        if (songs.isNotEmpty()) {
                            header(MediaType.AUDIO, trn(MR.plurals.songs_2, songs.size, songs.size))
                            items(songs, key = { "f:" + it.path }, span = { full() }) { f ->
                                MusicRow(
                                    f, current(f), f.path in favs, { nav.playFiles(root, path, queue, f) }, { menuFor = MenuTarget(f.path, f.name, f) },
                                    cover = app.repo.coverModel(root, f.path),
                                ) { DownloadMark(dlOf(f), f) }
                            }
                        }
                        val books = shown.only(MediaType.BOOK)
                        if (books.isNotEmpty()) {
                            header(MediaType.BOOK, trn(MR.plurals.books_2, books.size, books.size))
                            items(books, key = { "f:" + it.path }, span = { full() }) { f ->
                                BookRow(
                                    f, novels[root.itemKey(f.path)]?.takeIf { it.updated > 0 }?.progress, f.path in favs,
                                    { nav.navigate(Routes.novel(root, f.path)) }, { menuFor = MenuTarget(f.path, f.name, f) },
                                ) { DownloadMark(dlOf(f), f) }
                            }
                        }
                        // 图片排成方格，一行几张按屏幕宽度定，和上面视频用列表还是网格无关
                        if (images.isNotEmpty()) {
                            header(MediaType.IMAGE, trn(MR.plurals.pictures_2, images.size, images.size))
                            items(images.chunked(cols), key = { "i:" + it.first().path }, span = { full() }) { row ->
                                ImageRow(root, row, cols, downloaded = { dlOf(it)?.complete == true }, onOpen = ::openPic)
                            }
                        }
                        // 说明、网址之类的小文本不算小说，收在最下面
                        if (l.notes.isNotEmpty() && (filter == null || filter == MediaType.BOOK)) {
                            item(key = "nh", span = full) { NotesHeader(l.notes.size, showNotes) { showNotes = !showNotes } }
                            if (showNotes) items(l.notes, key = { "f:" + it.path }, span = { full() }) { f ->
                                BookRow(f, null, f.path in favs, { app.novels.markNote(root, f.path); nav.navigate(Routes.novel(root, f.path)) }, { menuFor = MenuTarget(f.path, f.name, f) }) { DownloadMark(dlOf(f), f) }
                            }
                        }
                    }
                    FastScrollbar(gridState) { _, key -> nameOfKey(key) }
                    }
                }
            }
            }
        }
    }
    freshMenu?.let { g ->
        val card = Fresh.card(root, g)
        val m = ItemActions(card.title, root, card.path, g.type, tr(MR.strings.remove_from_new)) { forget { app.fresh.dismiss(root, g) } }
        ItemActionsSheet(m, onOpenFolder = if (m.folder == path) null else ({ nav.openFolder(root, m.folder) })) { freshMenu = null }
    }
    if (confirmFresh) ConfirmDialog(
        tr(MR.strings.mark_all_as_seen_2), tr(MR.strings.they_just_wont_be_listed_in_new_anymore), tr(MR.strings.mark_all),
        onConfirm = { confirmFresh = false; forget { app.fresh.clear(root, path) } }, onDismiss = { confirmFresh = false },
    )
    if (sortMenu) SortSheet(
        root.isLocal, sort, onSort = { app.store.setSort(root, it) }, grid = gridPref.takeIf { MediaType.VIDEO in types }, onGrid = { app.settings.videoGrid.set(it) },
        books = showBooks, onBooks = { showBooks(it) }, onDismiss = { sortMenu = false },
    )
    menuFor?.let { ItemMenu(root, it, onDismiss = { menuFor = null }, onDownloadFolder = { p -> dlFolder = p }) }
    dlFolder?.let { p -> DownloadDialog(root, p, ui.listing?.takeIf { p == path && !vm.saved }, onDismiss = { dlFolder = null }) }
}

/** 折叠起来的说明类文本 */
@Composable
private fun NotesHeader(n: Int, open: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Dimens.lg, end = Dimens.sm, top = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(trn(MR.plurals.more_info_text_files, n, n), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.TextButton(onClick = onToggle) { Text(if (open) tr(MR.strings.collapse) else tr(MR.strings.show), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** 有小说没列出来 */
@Composable
private fun HiddenBooks(n: Int, modifier: Modifier, onShow: () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = Dimens.lg, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(trn(MR.plurals.books_here_arent_shown, n, n), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.TextButton(onClick = onShow) { Text(tr(MR.strings.show_books_in_this_library)) }
    }
}

/** 从「已下载」进来：没下载的没列出来，说一声，免得以为缺了几集 */
@Composable
private fun SavedBanner(modifier: Modifier, onAll: () -> Unit) {
    Row(modifier.fillMaxWidth().tag("folder-saved").padding(start = Dimens.lg, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(MR.strings.only_showing_whats_downloaded_to_this), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.TextButton(onClick = onAll) { Text(tr(MR.strings.show_all_3)) }
    }
}

/** 连不上电脑时：列表是手机上已下载的部分 */
@Composable
private fun OfflineBanner(modifier: Modifier, onRetry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().tag("folder-offline").padding(horizontal = Dimens.lg, vertical = Dimens.xs).clip(MaterialTheme.shapes.large).background(cs.surfaceContainerHigh)
            .padding(start = Dimens.lg, end = Dimens.xs, top = Dimens.xs, bottom = Dimens.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CloudOff, null, Modifier.size(Dimens.iconMd), tint = cs.onSurfaceVariant)
        Column(Modifier.padding(start = Dimens.md).weight(1f)) {
            Text(tr(MR.strings.cant_reach_the_pc), style = MaterialTheme.typography.bodyMedium)
            Text(tr(MR.strings.only_showing_whats_downloaded_to_this_2), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        androidx.compose.material3.TextButton(onClick = onRetry) { Text(tr(MR.strings.retry), color = cs.onSurface) }
    }
}

/** 文件夹页的开头：在哪一层、完整的名字、里面有什么 */
@Composable
private fun FolderHead(root: Root, path: String, title: String, l: Listing, books: Boolean, onGo: (String) -> Unit) {
    Column(Modifier.padding(bottom = Dimens.sm)) {
        if (path.isNotEmpty()) Breadcrumbs(root, path, onGo)
        Text(title, Modifier.padding(horizontal = Dimens.lg), style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        fun n(t: MediaType) = l.items.count { it.type == t }
        val size = l.items.sumOf { it.size }
        val what = Format.counts(n(MediaType.VIDEO), n(MediaType.AUDIO), n(MediaType.IMAGE), l.folders.size, if (books) n(MediaType.BOOK) else 0)
        if (l.items.isNotEmpty() || l.folders.isNotEmpty()) Text(
            if (size > 0) "$what · ${Format.size(size)}" else what, Modifier.padding(horizontal = Dimens.lg).padding(top = 2.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 排序、视频怎么排、显不显示小说 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortSheet(local: Boolean, sort: SortOrder, onSort: (SortOrder) -> Unit, grid: Boolean?, onGrid: (Boolean) -> Unit, books: Boolean, onBooks: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.md)) {
            Text(tr(MR.strings.sort_and_view), Modifier.padding(horizontal = Dimens.lg).padding(bottom = Dimens.sm), style = MaterialTheme.typography.titleLarge)
            (if (local) SortBy.entries - SortBy.ADDED else SortBy.entries).forEach { s ->
                val on = s == sort.by
                Row(
                    Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) { onSort(sort.pick(s)); onDismiss() }.heightIn(min = 52.dp).padding(horizontal = Dimens.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr(MR.strings.text_2, s.title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = if (on) cs.primary else cs.onSurface)
                    if (on) Icon(Icons.Rounded.Check, null, tint = cs.primary)
                }
            }
            Row(Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                listOf(sort.by.descFirst, !sort.by.descFirst).forEach { d -> FilterChip(sort.desc == d, { onSort(sort.copy(desc = d)) }, { Text(sort.by.direction(d)) }) }
            }
            HorizontalDivider(Modifier.padding(vertical = Dimens.sm), color = cs.outlineVariant)
            if (grid != null) SwitchRow(null, tr(MR.strings.show_videos_in_a_grid), null, grid, onGrid)
            SwitchRow(null, tr(MR.strings.show_books), tr(MR.strings.when_off_books_in_this_library_arent), books, onBooks)
        }
    }
}

/** 「上次看到第 N 张 · 继续看」；看到最后一张了就从头看（给 [onGo] 第几张，null 是接着看） */
@Composable
private fun ContinueReading(index: Int, count: Int, before: Int?, onGo: (Int?) -> Unit) {
    val done = index >= count - 1
    Row(Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Button(onClick = { onGo(if (done) 0 else null) }, Modifier.tag("folder-continue")) {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.padding(end = Dimens.sm).size(Dimens.iconMd)); Text(if (done) tr(MR.strings.start_over_2) else tr(MR.strings.continue__4))
        }
        Text(
            if (done) trn(MR.plurals.finished_pictures, count, count) else tr(MR.strings.at_picture_of, index + 1, count), Modifier.padding(horizontal = Dimens.md).weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 刚才点开了别的图：原来看到的那张还回得去
        if (before != null) QuietButton({ onGo(before) }, Modifier.tag("folder-before")) { Text(tr(MR.strings.back_to_picture, before + 1)) }
    }
}

/** 全部 / 视频 / 音乐 / 图片 */
@Composable
private fun TypeFilter(items: List<FileEntry>, types: List<MediaType>, selected: MediaType?, onSelect: (MediaType?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.lg),
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        FilterChip(selected == null, { onSelect(null) }, label = { Text(tr(MR.strings.all)) })
        types.forEach { t -> FilterChip(selected == t, { onSelect(if (selected == t) null else t) }, label = { Text("${t.title} ${items.count { it.type == t }}") }) }
    }
}

/** 上面几层的名字：点任意一级返回到那一层。自己的名字在下面的大标题里，不重复写 */
@Composable
private fun Breadcrumbs(root: Root, path: String, onGo: (String) -> Unit) {
    val parts = path.split('/')
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.md), verticalAlignment = Alignment.CenterVertically) {
        val grey = MaterialTheme.colorScheme.onSurfaceVariant
        (listOf(root.title) + parts.dropLast(1)).forEachIndexed { i, name ->
            Text(
                name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = grey,
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { onGo(parts.take(i).joinToString("/")) }.padding(horizontal = Dimens.xs, vertical = 6.dp),
            )
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(Dimens.iconSm), tint = grey)
        }
    }
}

/** 回到上层某个文件夹：返回栈里有就逐级返回，没有就直接打开 */
private fun NavHostController.goToFolder(root: Root, from: String, target: String, saved: Boolean) {
    val depth = { p: String -> if (p.isEmpty()) 0 else p.count { it == '/' } + 1 }
    repeat(depth(from) - depth(target)) {
        val prev = previousBackStackEntry
        if (prev?.destination?.route?.startsWith("browse/") == true) popBackStack() else {
            navigate(Routes.browse(root, target, saved)); return
        }
    }
    if (currentBackStackEntry?.arguments?.getString("path") != target) navigate(Routes.browse(root, target, saved))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoGridCell(root: Root, f: FileEntry, title: String, left: String?, progress: Float?, favorite: Boolean, playing: Boolean, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit, mark: @Composable () -> Unit = {}) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        modifier.pressScale(src).clip(MaterialTheme.shapes.medium)
            .combinedClickable(src, androidx.compose.material3.ripple(), onClick = onClick, onLongClick = onLongClick),
    ) {
        VideoThumb(root, f.path, progress, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
        Row(Modifier.padding(top = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (playing) MaterialTheme.colorScheme.primary else Color.Unspecified)
                Text(left ?: Format.size(f.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            mark()
            if (favorite) FavoriteMark()
        }
    }
}

/** 长按的是哪个；[file] 为 null 表示文件夹 */
/** [comic]：里面有图片的文件夹，可以当漫画加进私密页的书架；[episodes]：里面有好几个视频，可以追剧 */
data class MenuTarget(val path: String, val name: String, val file: FileEntry? = null, val comic: Boolean = false, val episodes: Boolean = false)

/** 长按菜单：接下来播放、加入队列、收藏 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemMenu(root: Root, t: MenuTarget, onDismiss: () -> Unit, onDownloadFolder: ((String) -> Unit)? = null) {
    val app = App.get()
    val fav = app.store.records.isFavorite(root, t.path)
    val d = app.downloads
    val dls by d.items.collectAsState()
    val private = app.privacy.isPrivate(root)
    var confirmRemove by remember { mutableStateOf(false) }
    if (confirmRemove) {
        val inside = Offline.inFolder(dls.values, root.key, t.path, recursive = true)
        val followed = app.following.of(root, t.path) != null
        return RemoveDownloadsDialog(t.name, inside, followed, onDismiss = onDismiss) {
            if (followed) app.following.unfollow(root, t.path)
            d.remove(inside.map { it.key }); AppMessages.show(trn(MR.plurals.deleted_downloads, inside.size, inside.size))
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(t.name, Modifier.padding(horizontal = Dimens.xl).padding(bottom = Dimens.sm), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (t.file?.playable == true) {
            MenuRow(Icons.Rounded.SkipNext, tr(MR.strings.play_next)) { app.playback.enqueue(root, listOf(t.file), next = true); onDismiss() }
            MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, tr(MR.strings.add_to_the_end_of_the_queue)) { app.playback.enqueue(root, listOf(t.file), next = false); onDismiss() }
        }
        MenuRow(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (fav) tr(MR.strings.remove_from_favorites) else if (private) tr(MR.strings.add_to_favorites_on_the_private_page) else tr(MR.strings.add_to_favorites_on_home)) {
            app.store.records.toggleFavorite(root, t.path, t.name, folder = t.file == null); onDismiss()
        }
        // 私密页的书架：看过的自动在里面，没看过的可以在这里加
        if (private && (t.comic || t.file?.let { it.isBook && !it.isNote } == true)) {
            val key = root.itemKey(t.path)
            val on = remember(t) {
                val roots = setOf(root.key)
                Shelf.shelf(roots::contains, Shelf.read(roots::contains, app.store.history.reading, app.novels.data.value), app.privateStore.data.value).any { it.key == key }
            }
            MenuRow(Icons.AutoMirrored.Rounded.MenuBook, if (on) tr(MR.strings.remove_from_bookshelf) else tr(MR.strings.add_to_bookshelf)) {
                if (on) app.privateStore.removeFromShelf(key)
                else app.privateStore.addToShelf(root, t.path, t.name, if (t.file == null) MediaType.IMAGE else MediaType.BOOK)
                AppMessages.show(if (on) tr(MR.strings.removed_from_the_bookshelf) else tr(MR.strings.added_to_the_bookshelf_on_the_private)); onDismiss()
            }
        }
        // 下载到手机（只有电脑上的库）
        if (!root.isLocal) {
            val f = t.file
            if (f != null) {
                val dl = dls[Offline.key(root.key, f.path)]
                fun get() {
                    d.enqueue(root, listOf(f))
                    AppMessages.show(if (d.networkBlock() == DlWait.WIFI) tr(MR.strings.added_to_downloads_it_starts_once_youre) else tr(MR.strings.added_to_downloads))
                    onDismiss()
                }
                when {
                    dl == null -> MenuRow(Icons.Rounded.Download, tr(MR.strings.download_to_this_phone_2, Format.size(f.size))) { get() }
                    dl.active -> MenuRow(Icons.Rounded.Close, tr(MR.strings.cancel_download)) { d.remove(listOf(dl.key)); onDismiss() }
                    dl.state == DlState.FAILED || dl.state == DlState.PAUSED -> MenuRow(Icons.Rounded.Refresh, if (dl.state == DlState.FAILED) tr(MR.strings.download_again_last_time, dl.reason ?: tr(MR.strings.failed_2)) else tr(MR.strings.continue_download)) { d.resume(listOf(dl.key)); onDismiss() }
                    dl.outdatedBy(f) -> MenuRow(Icons.Rounded.Update, tr(MR.strings.the_file_on_the_pc_has_changed_download)) { get() }
                }
                if (dl != null && !dl.active) MenuRow(Icons.Rounded.DeleteOutline, if (dl.complete) tr(MR.strings.delete_the_downloaded_file, Format.size(dl.stored.takeIf { it > 0 } ?: dl.size)) else tr(MR.strings.delete_the_downloaded_file_2)) {
                    AppMessages.show(Notice.undo(tr(MR.strings.deleted_the_copy_on_this_phone), d.removeWithUndo(dl.key))); onDismiss()
                }
            } else {
                val inside = Offline.inFolder(dls.values, root.key, t.path, recursive = true)
                val followed = app.following.of(root, t.path)
                if (onDownloadFolder != null) MenuRow(Icons.Rounded.Download, if (followed != null) trn(MR.plurals.following_episodes_ready_settings, followed.count, followed.count) else if (t.episodes) tr(MR.strings.download_or_follow) else tr(MR.strings.download_to_this_phone_3)) { onDismiss(); onDownloadFolder(t.path) }
                if (followed != null) MenuRow(Icons.Rounded.Close, tr(MR.strings.stop_following_keep_whats_downloaded)) {
                    app.following.unfollow(root, t.path); AppMessages.show(tr(MR.strings.no_longer_following_your_downloads_are)); onDismiss()
                }
                if (inside.isNotEmpty()) MenuRow(Icons.Rounded.DeleteOutline, tr(MR.strings.delete_the_downloads_in_this_folder, inside.size)) { confirmRemove = true }
            }
        }
    }
}

@Composable
internal fun MenuRow(icon: ImageVector, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Dimens.xl, vertical = Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, Modifier.padding(start = Dimens.lg), style = MaterialTheme.typography.bodyLarge)
    }
}
