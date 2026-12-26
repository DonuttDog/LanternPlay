package app.remoteplayer.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.noteIn
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.Library
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.ServerInfo
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.desktop.storage.DesktopData
import app.remoteplayer.desktop.ui.components.CONTINUE_HEIGHT
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.EmptyState
import app.remoteplayer.desktop.ui.components.ErrorState
import app.remoteplayer.desktop.ui.components.FavoriteRows
import app.remoteplayer.desktop.ui.components.Hero
import app.remoteplayer.desktop.ui.components.ItemCard
import app.remoteplayer.desktop.ui.components.LibraryCard
import app.remoteplayer.desktop.ui.components.MoreButton
import app.remoteplayer.desktop.ui.components.RecentRow
import app.remoteplayer.desktop.ui.components.SectionTitle
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.components.TwoColumns
import app.remoteplayer.desktop.ui.components.continueEntry
import app.remoteplayer.desktop.ui.components.entryMenu
import app.remoteplayer.desktop.ui.components.openEntry
import app.remoteplayer.desktop.ui.components.whereIs
import app.remoteplayer.desktop.ui.components.widthAt
import app.remoteplayer.desktop.ui.settings.PrivacyToggle
import app.remoteplayer.desktop.ui.settings.chooseFolder
import app.remoteplayer.desktop.ui.settings.rememberPrivacyToggle
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.iconOf
import app.remoteplayer.novel.NovelRecord
import app.remoteplayer.desktop.playback.PlaybackUi
import app.remoteplayer.desktop.win.Shell
import app.remoteplayer.util.Format
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 首页上代表「私密库」的卡片 */
private val LOCK = Root("", "")

/** 没展开时「最近」列几条 */
private const val FEW_RECENTS = 6

@Composable
fun HomeScreen(app: AppState) {
    var info by remember { mutableStateOf<ServerInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        runCatching { app.api.info() }
            .onSuccess { info = it; error = null }
            .onFailure { error = it.message ?: "连不上本机服务" }
    }
    // 服务没在运行就自动启动它（每次打开播放器只试一次：之后用户自己退出服务的话不再拉起来）
    LaunchedEffect(error) { if (error != null && info == null && !app.triedServer) { app.triedServer = true; app.serverStarting = Shell.startServer(); attempt++ } }
    // 窗口开着放了很久，再切回来时重新看看库里有什么
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused && info != null) runCatching { app.api.info() }.onSuccess { info = it } }
    val data by app.store.data.collectAsState()
    val scope = rememberCoroutineScope()

    // 服务没开时每隔几秒自动重连，服务一起来首页就出现
    LaunchedEffect(error, attempt) { if (error != null && info == null) { kotlinx.coroutines.delay(if (app.serverStarting) 700 else 4000); attempt++ } }
    if (error != null && info == null) {
        if (app.serverStarting && attempt < 25) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                androidx.compose.material3.CircularProgressIndicator(); Spacer(Modifier.height(Dimens.lg)); Text("正在启动留灯服务…")
            }
        } else if (Shell.serverExe != null) {
            EmptyState("留灯服务没有运行", Icons.Rounded.CloudOff, "媒体库由它读取，启动后留在任务栏右下角") { Button({ app.serverStarting = Shell.startServer(); attempt = 1 }) { Text("启动服务") } }
        } else {
            ErrorState("请先运行 RemotePlayerServer.exe（在 desktop 文件夹的上一级）", "连不上本机的留灯服务") { attempt++ }
        }
        return
    }
    val priv by app.privacy.state.collectAsState()
    val unlocked = priv.unlocked
    val all = info?.roots.orEmpty().map(Root::of)
    // 私密库的东西首页上一样都不出现，都在专页里
    val libs = all.filterNot { priv.isPrivateLibrary(it.key) }
    // 开了「藏起私密库」：不显示「私密库」卡片，长按标题才能进
    val lockCard = libs.size < all.size && !(priv.hideEntry && priv.hasPin)
    val toggle = rememberPrivacyToggle(app)
    val novels by app.store.novels.data.collectAsState()
    // 库名要等 [info] 到了才知道，到了再算一遍
    val home = remember(priv, data, novels, info) { homeShelf(priv, data, novels) }
    val freshChanges by app.fresh.changes.collectAsState()
    LaunchedEffect(libs, focused, freshChanges) { if (libs.isNotEmpty()) app.fresh.refresh(libs) }
    val freshLibs by app.fresh.libs.collectAsState()
    val news = remember(freshLibs, priv) { freshLibs.filterKeys { !priv.isPrivateLibrary(it) }.mapValues { Fresh.tidy(it.value, books = true) } }
    val (going, recents, favorites) = home
    /** 「继续」里一项的小字；在追的剧来了新的几集，也写在这里 */
    fun noteOf(i: ShelfItem) = listOfNotNull(i.noteIn(data.history).ifEmpty { null }, Fresh.addedTo(i, news[i.root.key].orEmpty(), going)).joinToString(" · ")
    var allRecents by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    when (confirm) {
        "going" -> Confirm("清空「继续」？", "只清空这个列表，看到哪、书签都留着，再打开会接着看。", "清空", { confirm = null }) { app.store.records.clearContinue() }
        "recents" -> Confirm("清空「最近」？", "只清空这个列表，不影响看到哪和上面的「继续」。", "清空", { confirm = null }) { app.store.clearRecents(keep = going.map { it.key }.toSet()) }
    }
    val open: (Root, String, MediaType) -> Unit = { root, path, type -> scope.launch { openEntry(app, root, path, type) } }
    fun goOn(i: ShelfItem) { scope.launch { continueEntry(app, i) } }
    fun goingMenu(i: ShelfItem) = entryMenu(app, i.root, i.path, i.type, "从「继续」移除（看到哪留着）", { goOn(i) }) { app.store.records.removeContinue(i.key) }
    val playing by app.playback.ui.collectAsState()
    val sounding by remember { app.playback.state.map { !it.paused }.distinctUntilChanged() }.collectAsState(false)
    val header: @Composable (onPicture: Boolean) -> Unit = { onPicture ->
        CompositionLocalProvider(LocalContentColor provides if (onPicture) Color.White else MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.xl, vertical = Dimens.md), verticalAlignment = Alignment.CenterVertically) {
                // 长按标题进私密库：开了「藏起私密库」时这是唯一的入口；没有提示，它是藏起来的入口
                Text(
                    "留灯", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { if (app.privacy.hasPin) app.openPrivate() }) },
                )
                Text(info?.name ?: "正在连接本机服务…", Modifier.padding(start = Dimens.md).weight(1f), style = MaterialTheme.typography.bodyMedium, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
                if (unlocked && lockCard) TipButton(Icons.Rounded.LockOpen, "锁上私密库", onClick = app::lockPrivate)
                if (libs.isNotEmpty()) TipButton(Icons.Rounded.Search, "搜索所有媒体库（Ctrl+F）") { app.nav.open(Screen.Search(null)) }
                TipButton(Icons.Rounded.FileOpen, "打开文件") { scope.launch { app.chooseAndOpen() } }
                TipButton(Icons.Rounded.Settings, "设置") { app.nav.open(Screen.Settings()) }
            }
        }
    }
    val addFolder: () -> Unit = { scope.launch { chooseFolder(null)?.let { app.folderToAdd = it; app.nav.open(Screen.Settings()) } } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val heroHeight = (maxHeight * 0.56f).coerceIn(320.dp, 640.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val first = Shelf.hero(going, data.history.reading)
            if (first != null) Hero(app, first, noteOf(first), data, heroHeight, playing = sounding && isOn(first, playing), { goingMenu(first) }, { goOn(first) }) { header(true) } else header(false)
            Column(Modifier.padding(start = Dimens.xl, end = Dimens.xl, bottom = Dimens.xl)) {
                val rest = going - setOfNotNull(first)
                if (rest.isNotEmpty()) {
                    SectionTitle("继续", "清空") { confirm = "going" }
                    // 刚看过的排到最前时回到开头，不停在原来那张上
                    val row = rememberLazyListState()
                    LaunchedEffect(rest.first().key) { row.scrollToItem(0) }
                    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(Dimens.lg)) {
                        items(rest, key = { "${it.type}:${it.key}" }) { i ->
                            ItemCard(app, i, noteOf(i), true, Modifier.width(widthAt(CONTINUE_HEIGHT, i.type)), { goOn(i) }) { goingMenu(i) }
                        }
                    }
                }
                if (all.isNotEmpty()) SectionTitle("媒体库", "添加", addFolder)
                if (info != null && all.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有媒体库", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(Dimens.sm))
                    Text("把放视频、音乐、图片或小说的文件夹加进来，就能在这里和手机上看。也可以直接把文件或文件夹拖到这个窗口。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Dimens.xl))
                    androidx.compose.material3.Button(addFolder) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(Dimens.xs)); Text("添加文件夹") }
                }
                LibraryGrid(libs + listOfNotNull(LOCK.takeIf { lockCard }), width, { it.key }) { r ->
                    if (r === LOCK) LibraryCard(Modifier, app, null, "私密库", if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, true, if (unlocked) "已解锁，点此打开" else "输入密码查看") { app.openPrivate() }
                    else LibraryTile(app, info!!.roots.first { it.id == r.key }, false, toggle, Fresh.withoutChased(r, news[r.key].orEmpty(), going))
                }
                // 窗口够宽时收藏和最近并排，不让右边空着
                val both = width >= 900.dp && favorites.isNotEmpty() && recents.isNotEmpty()
                val favoriteList: @Composable () -> Unit = {
                    SectionTitle("收藏")
                    FavoriteRows(app, favorites, data, columns = if (both) 1 else 2)
                }
                val recentList: @Composable () -> Unit = {
                    SectionTitle("最近", "清空") { confirm = "recents" }
                    TwoColumns(if (allRecents) recents else recents.take(FEW_RECENTS), if (both) 1 else 2) { r ->
                        val go = { open(r.rootRef, r.path, r.type) }
                        RecentRow(app, r, whereIs(r.rootRef, r.path), data, true, go) { entryMenu(app, r.rootRef, r.path, r.type, "从「最近」移除", go) { app.store.removeRecent(r.key) } }
                    }
                    if (recents.size > FEW_RECENTS) MoreButton(allRecents, "全部 ${recents.size} 条") { allRecents = !allRecents }
                }
                if (both) Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                    Column(Modifier.weight(1f)) { recentList() }
                    Column(Modifier.weight(1f)) { favoriteList() }
                } else {
                    if (favorites.isNotEmpty()) favoriteList()
                    if (recents.isNotEmpty()) recentList()
                }
            }
        }
    }
}

/** 首页的「继续」和「最近」 */
internal fun homeShelf(priv: PrivateState, data: DesktopData, novels: Map<String, NovelRecord>): Shelf.Home =
    Shelf.home(priv, data.history, novels, data.recents.map { it.onHome() })

/** 媒体库的卡片：[width] 放得下就排成一行；只有一两个时每张也不超过 [most] 左右 */
@Composable
internal fun <T> LibraryGrid(tiles: List<T>, width: Dp, id: (T) -> String, most: Dp = 340.dp, tile: @Composable (T) -> Unit) {
    val fit = (width / 210.dp).toInt().coerceIn(2, 6)
    val columns = maxOf(if (tiles.size <= fit) tiles.size else fit, (width / most).toInt().coerceAtLeast(2))
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.lg)) {
        tiles.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.lg)) {
                row.forEach { t -> key(id(t)) { Box(Modifier.weight(1f)) { tile(t) } } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 一个库：点开浏览，右键有常用的几项，不用进设置 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LibraryTile(app: AppState, l: Library, private: Boolean, toggle: PrivacyToggle, fresh: List<FreshGroup> = emptyList()) {
    val scope = rememberCoroutineScope()
    val r = Root.of(l)
    /** 库的文件夹路径：从服务的设置里查 */
    fun withPath(f: (String) -> Unit) = scope.launch {
        runCatching { app.api.adminState().libraries.first { it.id == r.key }.path }.onSuccess(f).onFailure { app.toast("读不到这个库的设置") }
    }
    ContextMenuArea({
        listOf(
            ContextMenuItem("打开") { app.nav.open(Screen.Browse(r)) },
            ContextMenuItem("在资源管理器中打开") { withPath { p -> runCatching { java.awt.Desktop.getDesktop().open(java.io.File(p)) } } },
            ContextMenuItem(if (private) "取消私密" else "设为私密…") { withPath { p -> toggle.toggle(r.key, r.title, p, !private) } },
            ContextMenuItem("媒体库设置") { app.nav.open(Screen.Settings(SettingsPage.LIBRARIES, r.key)) },
        )
    }) {
        LibraryCard(Modifier.fillMaxWidth(), app, r, r.title, iconOf(l), l, private, Format.brief(l), fresh) { app.nav.open(Screen.Browse(r)) }
    }
}

/** 队列里现在这个就是 [i]（音乐的一项是整个文件夹） */
private fun isOn(i: ShelfItem, now: PlaybackUi): Boolean = now.current?.let { c ->
    c.root.key == i.root.key && (if (i.type == MediaType.AUDIO) !c.isVideo && Format.parentOf(c.file.path) == i.path else c.file.path == i.path)
} ?: false
