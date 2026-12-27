package app.remoteplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.R
import app.remoteplayer.Routes
import app.remoteplayer.data.noteIn
import app.remoteplayer.i18n.*
import app.remoteplayer.net.ApiException
import app.remoteplayer.data.Counted
import app.remoteplayer.data.Favorite
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.Library
import app.remoteplayer.library.LocalLibConf
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.Root
import app.remoteplayer.net.Route
import app.remoteplayer.data.ServerInfo
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.ShelfItem
import app.remoteplayer.storage.StoreData
import app.remoteplayer.data.grouped
import app.remoteplayer.data.only
import app.remoteplayer.data.showTitle
import app.remoteplayer.novel.NovelRecord
import app.remoteplayer.openFolder
import app.remoteplayer.openImage
import app.remoteplayer.openPlayer
import app.remoteplayer.ui.art.BookCover
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.CONTINUE_HEIGHT
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.CoverArt
import app.remoteplayer.ui.components.EmptyState
import app.remoteplayer.ui.components.FavoriteMark
import app.remoteplayer.ui.components.FolderTile
import app.remoteplayer.ui.components.Hero
import app.remoteplayer.ui.components.ItemActions
import app.remoteplayer.ui.components.ItemActionsSheet
import app.remoteplayer.ui.components.ItemCard
import app.remoteplayer.ui.components.LibraryTile
import app.remoteplayer.ui.components.MediaRow
import app.remoteplayer.ui.components.MiniPlayer
import app.remoteplayer.ui.components.MixedLeading
import app.remoteplayer.ui.components.NavRow
import app.remoteplayer.ui.components.RecentRow
import app.remoteplayer.ui.components.SectionHeader
import app.remoteplayer.ui.components.SetPinDialog
import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.StatusBarOnPicture
import app.remoteplayer.ui.components.UnlockDialog
import app.remoteplayer.ui.components.VideoThumb
import app.remoteplayer.ui.components.fadeUnderStatusBar
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.components.whereIs
import app.remoteplayer.ui.components.widthAt
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalDark
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.ui.theme.staggerIn
import app.remoteplayer.update.Updater
import app.remoteplayer.util.Errors
import app.remoteplayer.util.Format
import app.remoteplayer.util.MediaExts
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: NavHostController) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store by app.store.data.collectAsState()
    val serverName by app.settings.serverName.state.collectAsState()
    var info by remember { mutableStateOf<ServerInfo?>(null) }
    var offline by remember { mutableStateOf<String?>(null) }
    var actions by remember { mutableStateOf<ItemActions?>(null) }
    var confirmGoing by remember { mutableStateOf(false) }
    var confirmRecents by remember { mutableStateOf(false) }
    var allRecents by rememberSaveable { mutableStateOf(false) }
    val paired = app.settings.isPaired
    val priv = privateNow()
    val unlocked = priv.unlocked
    val hasPin = priv.hasPin
    // 开了「藏起私密库」：首页始终不出现私密库卡片，长按标题才能进去
    val hideEntry = priv.hideEntry
    // 私密库的东西只在私密页里，解锁了也不混进首页
    fun hidden(key: String) = priv.isPrivateLibrary(key)
    var unlockAsk by remember { mutableStateOf(false) }
    fun enterPrivate() { if (unlocked) nav.navigate(Routes.PRIVATE) { launchSingleTop = true } else unlockAsk = true }
    // 首页第一次出现时各区块依次淡入；之后返回首页直接显示
    var intro by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); intro = false }
    val allLocalLibs by app.local.libs.collectAsState()
    val localLibs = allLocalLibs.filterNot { hidden(it.id) }
    // 先显示上次记下的库，连上后再刷新
    val savedPcLibs = rememberPcLibraries()
    val allPcLibs = info?.takeIf { it.paired && !it.outdated }?.roots ?: savedPcLibs
    val pcLibs = if (paired) allPcLibs.filterNot { hidden(it.id) } else emptyList()
    // 私密库个数（只算现在还存在的库）
    val privateCount = priv.eachLibrary { k -> allLocalLibs.any { it.id == k } || (paired && allPcLibs.any { it.id == k }) }.count { it }

    suspend fun refresh() {
        if (!paired) return
        try {
            val i = app.api.info(); info = i; offline = null
            if (i.paired && !i.outdated) app.settings.rememberLibraries(i.roots)
        } catch (e: Exception) { offline = Errors.friendly(e, tr(MR.strings.cant_connect_to_the_pc_3)) }
    }
    // 换网后重新连上（局域网 ↔ 远程）时自动刷新离线提示
    val linkNow by app.api.connection.link.collectAsState()
    LaunchedEffect(linkNow) { if (linkNow != null && offline != null) { refresh(); Updater.checkOnStart(ctx) } }
    LaunchedEffect(Unit) {
        refresh()
        Updater.checkOnStart(ctx)
    }
    // 回到首页、隔天再切回来时看看有没有新加的。电脑可能还没找到，所以失败了不提示
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose { } }
    LaunchedEffect(resumes) { if (resumes > 1 && paired) runCatching { app.api.info() }.onSuccess { info = it; offline = null } }
    val freshChanges by app.fresh.changes.collectAsState()
    val pcRoots = pcLibs.map { Root.of(it) }
    LaunchedEffect(pcRoots, linkNow != null, resumes, freshChanges) { if (linkNow != null) app.fresh.refresh(pcRoots) }

    fun openItem(root: Root, path: String, type: MediaType?) {
        when (type) {
            null, MediaType.AUDIO -> nav.openFolder(root, path)
            // 漫画记的是文件夹：打开看到的那张
            MediaType.IMAGE -> store.history.reading[root.itemKey(path)]?.let { spot -> scope.launch { openFileInFolder(nav, root, spot.path) } } ?: nav.openFolder(root, path)
            else -> scope.launch { openFileInFolder(nav, root, path) }
        }
    }

    /** 接着看「继续」里的一项：音乐接着放。文件已经不在的从「继续」里拿掉，不然一直占着首页；它的进度留着 */
    fun goOn(i: ShelfItem) {
        val gone = { app.store.records.removeContinue(i.key) }
        when (i.type) {
            MediaType.AUDIO -> scope.launch { continueMusic(nav, i.root, i.path) }
            MediaType.BOOK -> openItem(i.root, i.path, i.type)
            else -> scope.launch { openFileInFolder(nav, i.root, i.cover ?: i.path, gone) }
        }
    }

    // 私密库的记录从不出现在首页（即使已经解锁），只在私密页显示
    val novels by app.novels.data.collectAsState()
    val (going, recents, favorites) = remember(priv, store, novels) { shelfHome(priv, store, novels) }
    val freshLibs by app.fresh.libs.collectAsState()
    val noBooks by app.settings.novelHiddenRoots.state.collectAsState()
    val news = remember(freshLibs, noBooks, priv, store.readModes) {
        freshLibs.filterKeys { !hidden(it) }.mapValues { (key, l) -> Fresh.tidy(l, key !in noBooks) { app.store.readMode(Root.of(key), it) } }
    }
    /** 「继续」里一项的小字；在追的剧来了新的几集，也写在这里 */
    fun noteOf(i: ShelfItem) = listOfNotNull(i.noteIn(store.history).ifEmpty { null }, Fresh.addedTo(i, news[i.root.key].orEmpty(), going)).joinToString(" · ")
    val dls by app.downloads.items.collectAsState()
    val hasDownloads = dls.values.any { !hidden(it.root) }

    fun goingActions(i: ShelfItem) = ItemActions(i.showTitle(), i.root, i.path, i.type, tr(MR.strings.remove_from_continue_keeps_your_2)) { app.store.records.removeContinue(i.key) }

    val header: @Composable (onPicture: Boolean) -> Unit = { onPicture ->
        HomeHeader(
            onPicture,
            // 长按标题进私密页：开了「藏起私密库」时这是唯一的入口，没开时也能用
            onTitleLongPress = { hasPin.also { if (it) enterPrivate() } },
            status = {
                val link by app.api.connection.link.collectAsState()
                val remoteTag = link?.route?.takeIf { it != Route.LAN }?.let { if (it == Route.TAILNET) tr(MR.strings.built_in_network_2) else tr(MR.strings.remote) } ?: tr(MR.strings.local_network).takeIf { link != null }
                if (paired) ServerChip(serverName.ifEmpty { app.settings.serverUrl.value } + remoteTag?.let { " · $it" }.orEmpty(), online = offline == null && info?.paired != false, checking = info == null && offline == null, onPicture)
                else Text(
                    tr(MR.strings.not_connected_to_a_pc_tap_to_connect), Modifier.tag("home-connect").clickable { nav.navigate(Routes.CONNECT) },
                    style = MaterialTheme.typography.labelLarge, color = if (onPicture) Color(Style.LAMP) else MaterialTheme.colorScheme.primary,
                )
            },
        ) {
            if (unlocked && priv.count > 0 && !hideEntry) HeaderButton(Icons.Rounded.LockOpen, tr(MR.strings.lock_private_libraries), onPicture, "home-lock") { app.privacy.lock(); AppMessages.show(tr(MR.strings.private_libraries_locked)) }
            if (paired || localLibs.isNotEmpty()) HeaderButton(Icons.Rounded.Search, tr(MR.strings.search_all_libraries), onPicture, "home-search") { nav.navigate(Routes.SEARCH_ALL) }
            HeaderButton(Icons.Rounded.DownloadForOffline, tr(MR.strings.downloaded), onPicture, "home-downloads") { nav.navigate(Routes.DOWNLOADS) }
            HeaderButton(Icons.Rounded.Settings, tr(MR.strings.settings), onPicture, "home-settings") { nav.navigate(Routes.SETTINGS) }
        }
    }
    val first = remember(going, store) { Shelf.hero(going, store.history.reading) { app.store.readMode(it.root, it.path) } }
    val rest = going - setOfNotNull(first)
    val now by app.playback.ui.collectAsState()
    val list = rememberLazyListState()
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    // 状态栏下面还是大图（不是滚上来的内容）
    val onPicture by remember(first == null, statusBar) {
        derivedStateOf { first != null && list.firstVisibleItemIndex == 0 && (list.layoutInfo.visibleItemsInfo.firstOrNull()?.let { it.size + it.offset > statusBar } ?: true) }
    }
    StatusBarOnPicture(onPicture)

    Scaffold(
        topBar = { if (first == null) header(false) },
        bottomBar = { MiniPlayer(showPrivate = false, onOpen = { nav.openPlayer() }) },
    ) { pad ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = if (first == null) pad.calculateTopPadding() else 0.dp, bottom = pad.calculateBottomPadding())) {
            val heroHeight = (maxHeight * 0.58f).coerceIn(300.dp, 600.dp)
            // 大图铺满整个宽度，其余内容在大屏上不拉得太宽
            val part = Modifier.widthIn(max = Dimens.maxContentWidth)
            val disconnected = paired && (offline != null || info?.paired == false)
            val outdated = paired && info?.outdated == true
            LazyColumn(Modifier.fillMaxSize().tag("home"), list, contentPadding = PaddingValues(bottom = if (disconnected || outdated) NOTICE_SPACE else Dimens.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                if (first != null) item(key = "hero") {
                    Hero(
                        first, noteOf(first), store, heroHeight, playing = isOn(first, now), onOpen = { goOn(first) },
                        onLongClick = { actions = goingActions(first) },
                    ) { header(true) }
                }
                if (rest.isNotEmpty()) {
                    item(key = "gh") { SectionHeader(tr(MR.strings.continue_), part.staggerIn(0, intro), actionLabel = tr(MR.strings.clear_2), onAction = { confirmGoing = true }) }
                    item(key = "going") {
                        // 刚看过的排到最前时回到开头，不停在原来那张上
                        val row = rememberLazyListState()
                        LaunchedEffect(rest.first().key) { row.scrollToItem(0) }
                        LazyRow(part.fillMaxWidth().staggerIn(1, intro), state = row, contentPadding = PaddingValues(horizontal = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                            items(rest, key = { "${it.type}:${it.key}" }) { i ->
                                ItemCard(i, noteOf(i), Modifier.width(widthAt(CONTINUE_HEIGHT, i.type)), onClick = { goOn(i) }) {
                                    actions = goingActions(i)
                                }
                            }
                        }
                    }
                }
                item(key = "libs") {
                    Box(part.staggerIn(2, intro)) { LibrariesSection(nav, pcLibs, localLibs, priv, paired, fresh = news.mapValues { (key, l) -> Fresh.withoutChased(Root.of(key), l, going) }, onConnect = { nav.navigate(Routes.CONNECT) }) }
                }
                if (paired && pcLibs.isEmpty() && info?.outdated == false) item {
                    Text(
                        tr(MR.strings.the_pc_isnt_sharing_any_library_with),
                        part.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (privateCount > 0 && !(hideEntry && hasPin)) item {
                    Box(part) { PrivateLockCard(privateCount, unlocked, onClick = { enterPrivate() }) }
                }
                if (favorites.isNotEmpty()) {
                    item(key = "fh") { SectionHeader(tr(MR.strings.favorites), part.staggerIn(3, intro)) }
                    items(favorites, key = { "fav:${it.root}:${it.path}" }) { f ->
                        FavoriteRow(f, store, part.animateItem().staggerIn(3, intro)) {
                            if (f.folder) openItem(f.rootRef, f.path, null) else scope.launch { openFileInFolder(nav, f.rootRef, f.path) }
                        }
                    }
                }
                if (recents.isNotEmpty()) {
                    item(key = "rh") { SectionHeader(tr(MR.strings.recent), part.staggerIn(4, intro), actionLabel = tr(MR.strings.clear_2), onAction = { confirmRecents = true }) }
                    items(if (allRecents) recents else recents.take(FEW_RECENTS), key = { "r:${it.type}:${it.key}" }) { r ->
                        RecentRow(r, store, whereIs(r.rootRef, r.path), part.animateItem().staggerIn(4, intro), onClick = { openItem(r.rootRef, r.path, r.type) }) {
                            actions = ItemActions(r.name.ifEmpty { r.rootRef.title }, r.rootRef, r.path, r.type, tr(MR.strings.remove_from_recent)) { app.store.removeRecent(r.key) }
                        }
                    }
                    if (recents.size > FEW_RECENTS) item(key = "rm") { MoreButton(allRecents, tr(MR.strings.show_all, recents.size)) { allRecents = !allRecents } }
                }
                if (going.isEmpty() && recents.isEmpty() && favorites.isEmpty() && (pcLibs.isNotEmpty() || localLibs.isNotEmpty())) item {
                    EmptyState(
                        Icons.Rounded.Movie, tr(MR.strings.start_here),
                        tr(MR.strings.open_a_library_above_and_play_something),
                        Modifier.fillMaxWidth().padding(top = Dimens.xl),
                    )
                }
            }
            // 连不上时的提示盖在底部，不插在列表里：找电脑要几秒，那时内容往下一跳，正要点的就点错了
            Column(Modifier.align(Alignment.BottomCenter).tag("home-notice"), horizontalAlignment = Alignment.CenterHorizontally) {
                if (disconnected) Card(
                    part.fillMaxWidth().padding(horizontal = Dimens.md, vertical = Dimens.sm),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest), elevation = CardDefaults.cardElevation(6.dp),
                ) {
                    Row(Modifier.padding(Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.padding(start = Dimens.md).weight(1f)) {
                            Text(
                                if (info?.paired == false) tr(MR.strings.pairing_has_expired) else tr(MR.strings.cant_connect_to_the_pc_3),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                if (info?.paired == false) tr(MR.strings.enter_the_pairing_code_again) else tr(MR.strings.check_that_app_is_running_on_the_pc_and),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { app.api.connection.invalidate(); scope.launch { refresh() } }) { Text(tr(MR.strings.retry), color = MaterialTheme.colorScheme.onSurface) }
                        // 连不上时可以看下载到手机上的
                        if (info?.paired != false && hasDownloads) TextButton(onClick = { nav.navigate(Routes.DOWNLOADS) }) { Text(tr(MR.strings.see_downloads), color = MaterialTheme.colorScheme.onSurface) }
                        // 只有配对失效时才需要重新配对；连不上多半是电脑没开或不在同一个网络
                        if (info?.paired == false) TextButton(onClick = { nav.navigate(Routes.CONNECT) }) { Text(tr(MR.strings.pair_again)) }
                    }
                }
                if (outdated) Card(
                    part.fillMaxWidth().padding(horizontal = Dimens.md, vertical = Dimens.sm),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest), elevation = CardDefaults.cardElevation(6.dp),
                ) {
                    Column(Modifier.padding(Dimens.lg)) {
                        Text(tr(MR.strings.the_pc_needs_an_update), style = MaterialTheme.typography.titleSmall)
                        Text(
                            tr(MR.strings.this_version_of_the_phone_app_needs_app),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { app.api.connection.invalidate(); scope.launch { refresh() } }) { Text(tr(MR.strings.retry), color = MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
            // 大图滚走后，滚到状态栏下面的内容不和时间、电量叠在一起
            if (first != null && !onPicture) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f)))
        }
    }

    if (confirmGoing) ConfirmDialog(
        tr(MR.strings.clear_continue_2), tr(MR.strings.this_includes_the_large_picture_at_the), tr(MR.strings.clear_2),
        onConfirm = { app.store.records.clearContinue(); confirmGoing = false }, onDismiss = { confirmGoing = false }, destructive = true,
    )
    if (confirmRecents) ConfirmDialog(
        tr(MR.strings.clear_recent_2), tr(MR.strings.this_only_empties_the_list_your), tr(MR.strings.clear_2),
        onConfirm = { app.store.clearRecents(keep = going.map { it.key }.toSet()); confirmRecents = false }, onDismiss = { confirmRecents = false }, destructive = true,
    )
    actions?.let { a -> ItemActionsSheet(a, onOpenFolder = { nav.openFolder(a.root, a.folder) }) { actions = null } }
    if (unlockAsk) UnlockDialog(onUnlocked = { unlockAsk = false; nav.navigate(Routes.PRIVATE) { launchSingleTop = true } }, onDismiss = { unlockAsk = false })
}

/** 首页的「继续」和「最近」 */
internal fun shelfHome(priv: PrivateState, store: StoreData, novels: Map<String, NovelRecord>): Shelf.Home =
    Shelf.home(priv, store.history, novels, store.recents.map { it.toEntry() })

/** 现在正放着「继续」里的这一项 */
private fun isOn(i: ShelfItem, now: app.remoteplayer.playback.PlaybackUi): Boolean {
    val c = now.current?.takeIf { now.isPlaying && it.root.key == i.root.key } ?: return false
    return if (i.type == MediaType.AUDIO) !c.isVideo && Format.parentOf(c.file.path) == i.path else c.isVideo && c.file.path == i.path
}

/** 底部有提示时，列表末尾多留这么多，最后一行也滚得出来 */
private val NOTICE_SPACE = 160.dp

/** 没展开时「最近」列几条 */
private const val FEW_RECENTS = 5

/** 首页顶部：名字 + 连接状态 + 圆形按钮 */
@Composable
private fun HomeHeader(onPicture: Boolean, onTitleLongPress: () -> Boolean, status: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val longPress by androidx.compose.runtime.rememberUpdatedState(onTitleLongPress)
    // 压在大图上时整行都接住点击：想点按钮却点偏了，不会把下面的视频放起来
    Box(if (onPicture) Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } } else Modifier) { Row(
        Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = Dimens.maxContentWidth).fillMaxWidth().statusBarsPadding().padding(start = Dimens.lg, end = Dimens.md, top = Dimens.md, bottom = Dimens.sm).then(if (onPicture) Modifier.fadeUnderStatusBar() else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // 长按没有涟漪、没有无障碍提示：它是藏起来的入口；真的弹出解锁时才震一下
            Text(
                stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, maxLines = 1, color = if (onPicture) Color.White else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(onLongPress = {
                        if (longPress()) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    })
                },
            )
            status()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm), content = actions)
    } }
}

/** 顶部的圆形按钮 */
@Composable
private fun HeaderButton(icon: ImageVector, label: String, onPicture: Boolean, tag: String, onClick: () -> Unit) = FilledTonalIconButton(
    onClick, Modifier.size(44.dp).tag(tag),
    colors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = if (onPicture) Color.Black.copy(alpha = 0.32f) else MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = if (onPicture) Color.White else MaterialTheme.colorScheme.onSurface,
    ),
) { Icon(icon, label, Modifier.size(22.dp)) }

@Composable
private fun ServerChip(name: String, online: Boolean, checking: Boolean, onPicture: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(8.dp).clip(Pill).background(
                when {
                    checking -> MaterialTheme.colorScheme.outline
                    online -> LocalDark.current.let { Color(Palette(Style.seeds(it), it).online) }
                    else -> MaterialTheme.colorScheme.error
                },
            ),
        )
        Text(
            " $name", style = MaterialTheme.typography.labelMedium, color = if (onPicture) Color.White.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 一条收藏（首页和私密页共用） */
@Composable
internal fun FavoriteRow(f: Favorite, store: StoreData, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val root = f.rootRef
    MediaRow(
        if (f.folder) f.name else Format.stripExt(f.name), whereIs(root, f.path),
        leading = {
            MixedLeading {
                when {
                    f.folder -> FolderTile()
                    f.type == MediaType.VIDEO -> VideoThumb(root, f.path, store.history.progressOf(root, f.path), Modifier.fillMaxWidth())
                    f.type == MediaType.BOOK -> BookCover(Format.stripExt(f.name), Modifier.width(40.dp))
                    f.type == MediaType.IMAGE -> VideoThumb(root, f.path, null, Modifier.width(48.dp), ratio = 1f, icon = Icons.Rounded.Image)
                    else -> CoverArt(Format.stripExt(f.name), App.get().repo.coverModel(root, f.path), 48.dp)
                }
            }
        },
        onClick = onClick, modifier = modifier, trailing = { FavoriteMark() },
    )
}

/** 打开单个文件：加载它所在文件夹的本层列表，从这个文件开始播放。 */
suspend fun openFileInFolder(nav: NavHostController, root: Root, path: String, onGone: () -> Unit = {}) {
    val app = App.get()
    val folder = Format.parentOf(path)
    if (MediaExts.typeOf(path) == MediaType.BOOK) return nav.navigate(Routes.novel(root, path))
    try {
        val l = app.repo.list(root, folder)
        val items = l.items.grouped()
        val f = items.firstOrNull { it.path == path }
        when {
            f != null -> if (f.isImage) nav.openImage(root, folder, items.only(MediaType.IMAGE), f) else nav.playFiles(root, folder, items, f)
            // 离线时列的是下载过的，不在里面不等于电脑上没有
            l.offline -> AppMessages.show(tr(MR.strings.cant_reach_the_pc_and_this_file_isnt))
            // 看到的那张没了，别的还在
            MediaExts.typeOf(path) == MediaType.IMAGE && items.any { it.isImage } -> nav.openFolder(root, folder)
            else -> { AppMessages.show(tr(MR.strings.this_file_no_longer_exists)); onGone() }
        }
    } catch (e: ApiException) {
        if (e.code == 404) { AppMessages.show(tr(MR.strings.this_file_no_longer_exists)); onGone() } else AppMessages.show(tr(MR.strings.couldnt_open_it, Errors.friendly(e)))
    } catch (e: Exception) {
        AppMessages.show(tr(MR.strings.couldnt_open_it, Errors.friendly(e)))
    }
}

/** 接着听一个文件夹：播放条上就是它的话接着放，否则从上次听的那首开始 */
suspend fun continueMusic(nav: NavHostController, root: Root, folder: String) {
    val app = App.get()
    val cur = app.playback.current
    if (cur != null && !cur.isVideo && cur.root.key == root.key && Format.parentOf(cur.file.path) == folder) {
        if (app.playback.ui.value.isPlaying) nav.openPlayer() else app.playback.play()
        return
    }
    val songs = try { app.repo.list(root, folder).items.only(MediaType.AUDIO) } catch (e: java.io.IOException) { emptyList() }
    val last = app.store.data.value.recents.firstOrNull { it.folder && it.root == root.key && it.path == folder }?.song
    if (songs.isEmpty()) nav.openFolder(root, folder) else nav.playFiles(root, folder, songs, songs.firstOrNull { it.path == last })
}

/** 一行两个库 */
@Composable
internal fun LibRows(items: List<Pair<Root, Counted?>>, priv: PrivateState, fresh: Map<String, List<FreshGroup>>, onOpen: (Root) -> Unit, onMenu: (Root) -> Unit) = Column {
    items.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
            row.forEach { (r, st) -> key(r.key) { LibraryTile(Modifier.weight(1f).tag("library"), r, st, priv.isPrivateLibrary(r.key), onClick = { onOpen(r) }, onLongClick = { onMenu(r) }, fresh = fresh[r.key].orEmpty()) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * 「媒体库」：电脑上的和手机上的文件夹排在一起，手机上的带小标记。长按设为私密，手机上的还能改名、移除。
 * 「添加」是加手机上的文件夹（系统文件夹选择器），电脑上的在电脑里加。
 */
@Composable
private fun LibrariesSection(nav: NavHostController, pc: List<Library>, libs: List<LocalLibConf>, priv: PrivateState, paired: Boolean, fresh: Map<String, List<FreshGroup>>, onConnect: () -> Unit) {
    val app = App.get()
    var picked by remember { mutableStateOf<android.net.Uri?>(null) }
    var manage by remember { mutableStateOf<LocalLibConf?>(null) }
    var privacyFor by remember { mutableStateOf<Root?>(null) }
    var menuFor by remember { mutableStateOf<Root?>(null) }
    privacyFor?.let { r -> PrivacyMenu(r, onDismiss = { privacyFor = null }) }
    menuFor?.let { r -> LibrarySheet(r, onPrivacy = { privacyFor = r }) { menuFor = null } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) picked = uri }
    Column {
        if (paired || libs.isNotEmpty()) SectionHeader(tr(MR.strings.libraries), actionLabel = tr(MR.strings.add_phone_folder), onAction = { picker.launch(null) })
        val stats = localStats(libs)
        LibRows(
            pc.map { Root.of(it) to it } + libs.mapIndexed { i, c -> c.root to stats[i] }, priv, fresh, onOpen = { nav.openFolder(it, "") },
            onMenu = { r -> libs.firstOrNull { it.root.key == r.key }?.let { manage = it } ?: run { menuFor = r } },
        )
        if (!paired) {
            // 没有连电脑：两种用法各一行
            if (libs.isEmpty()) Column(Modifier.padding(horizontal = Dimens.lg).padding(top = Dimens.xl, bottom = Dimens.sm)) {
                Text(tr(MR.strings.where_are_your_files), style = MaterialTheme.typography.headlineSmall)
                Text(tr(MR.strings.videos_songs_comics_and_books_all_work), Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SettingsGroup(null) {
                NavRow(Icons.Rounded.Computer, tr(MR.strings.on_my_pc), tr(MR.strings.watch_and_listen_as_soon_as_youre), onConnect)
                if (libs.isEmpty()) NavRow(Icons.Rounded.PhoneAndroid, tr(MR.strings.on_this_phone), tr(MR.strings.choose_a_folder_to_add)) { picker.launch(null) }
            }
        }
    }

    picked?.let { uri ->
        AddLocalLibraryDialog(uri, onDismiss = { picked = null }) { name ->
            picked = null
            val c = runCatching { app.local.add(uri, name) }.getOrElse { AppMessages.show(tr(MR.strings.couldnt_add_it, it.message)); return@AddLocalLibraryDialog }
            AppMessages.show(tr(MR.strings.added_scanning, c.name))
            // 用 App 级作用域：首页列表重组不会打断扫描
            app.local.scope.launch {
                runCatching { app.local.index(c.id, maxAgeMs = 0) }
                    .onSuccess { AppMessages.show(tr(MR.strings.finished_scanning, c.name, Format.counts(it.counts(), books = true))) }
                    .onFailure { AppMessages.show(tr(MR.strings.couldnt_scan, it.message)) }
            }
        }
    }
    manage?.let { c -> LocalLibraryManager(c, onDismiss = { manage = null }, onPrivacy = { privacyFor = it }) }
}

/** 长按电脑上的媒体库：先说能做什么，不一上来就问要不要设为私密 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySheet(r: Root, onPrivacy: () -> Unit, onDismiss: () -> Unit) = androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
    Text(r.title, Modifier.padding(horizontal = Dimens.xl).padding(bottom = Dimens.sm), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    MenuRow(Icons.Rounded.Lock, tr(MR.strings.make_private), Modifier.tag("library-private")) { onDismiss(); onPrivacy() }
    Spacer(Modifier.height(Dimens.lg))
}

/** 本机库的内容统计，来自索引缓存（没有缓存时后台扫描一次）；扫描完会更新 */
@Composable
internal fun localStats(libs: List<LocalLibConf>): List<Counted?> {
    val local = App.get().local
    val scans by local.scans.collectAsState()
    return libs.map { c -> androidx.compose.runtime.key(c.id) { androidx.compose.runtime.produceState<Counted?>(null, c.id, scans) { value = local.stats(c.id) }.value } }
}

/** 电脑上的库：上次连上时记下的 */
@Composable
internal fun rememberPcLibraries(): List<Library> {
    val saved by App.get().settings.pcLibraries.state.collectAsState()
    return remember(saved) { savedPcLibraries(saved) }
}

internal fun savedPcLibraries(json: String): List<Library> =
    runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<List<Library>>(json) }.getOrDefault(emptyList())

/** 管理一个本机库：改名、重新扫描、私密、移除（首页和私密页共用） */
@Composable
internal fun LocalLibraryManager(c: LocalLibConf, onDismiss: () -> Unit, onPrivacy: (Root) -> Unit) {
    val app = App.get()
    ManageLocalLibraryDialog(
        c, onDismiss = onDismiss,
        onRename = { app.local.rename(c.id, it); onDismiss() },
        onRescan = {
            onDismiss()
            AppMessages.show(tr(MR.strings.scanning_again, c.name))
            app.local.scope.launch {
                runCatching { app.local.index(c.id, maxAgeMs = 0) }
                    .onSuccess { AppMessages.show(tr(MR.strings.finished_scanning, c.name, Format.counts(it.counts(), books = true))) }
                    .onFailure { AppMessages.show(tr(MR.strings.couldnt_scan, it.message)) }
            }
        },
        onPrivacy = { onDismiss(); onPrivacy(c.root) },
        onRemove = { app.privateActions.removeLibrary(c.id); onDismiss(); AppMessages.show(tr(MR.strings.removed_no_files_were_deleted, c.name)) },
    )
}

@Composable
private fun AddLocalLibraryDialog(uri: android.net.Uri, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val default = remember(uri) {
        runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').substringAfterLast('/') }.getOrNull()
            ?.ifEmpty { null } ?: tr(MR.strings.phone_folder)
    }
    var name by remember { mutableStateOf(default) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(MR.strings.add_a_folder_on_this_phone)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr(MR.strings.name_2)) })
                Text(tr(MR.strings.all_videos_songs_pictures_and_books), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(name.trim().ifEmpty { default }) }) { Text(tr(MR.strings.add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

@Composable
private fun ManageLocalLibraryDialog(c: LocalLibConf, onDismiss: () -> Unit, onRename: (String) -> Unit, onRescan: () -> Unit, onPrivacy: () -> Unit, onRemove: () -> Unit) {
    var name by remember { mutableStateOf(c.name) }
    var confirm by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (confirm) tr(MR.strings.remove, c.name) else tr(MR.strings.manage_library_on_this_phone)) },
        text = {
            if (confirm) Text(tr(MR.strings.this_folder_just_wont_be_shown_anymore))
            else Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr(MR.strings.name_2)) })
                val priv = App.get().privacy.isPrivate(c.id)
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    OutlinedButton(onClick = onRescan) { Text(tr(MR.strings.scan_again)) }
                    OutlinedButton(onClick = onPrivacy) { Text(if (priv) tr(MR.strings.make_normal) else tr(MR.strings.make_private_2)) }
                }
            }
        },
        confirmButton = {
            if (confirm) TextButton(onClick = onRemove) { Text(tr(MR.strings.remove_2), color = MaterialTheme.colorScheme.error) }
            else TextButton(enabled = name.isNotBlank() && name.trim() != c.name, onClick = { onRename(name.trim()) }) { Text(tr(MR.strings.save)) }
        },
        dismissButton = {
            if (confirm) TextButton(onClick = { confirm = false }) { Text(tr(MR.strings.cancel)) }
            else TextButton(onClick = { confirm = true }) { Text(tr(MR.strings.remove_2), color = MaterialTheme.colorScheme.error) }
        },
    )
}


/** 首页上代表所有私密库的一张卡片：点它解锁并打开私密页 */
@Composable
private fun PrivateLockCard(count: Int, unlocked: Boolean, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm).clip(MaterialTheme.shapes.large).tag("private-entry").clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = Dimens.md).weight(1f)) {
                Text(tr(MR.strings.private_libraries_2), style = MaterialTheme.typography.titleSmall)
                Text(if (unlocked) tr(MR.strings.unlocked_tap_to_open) else trn(MR.plurals.hidden_libraries_tap_to_unlock, count, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * 设为私密 / 取消私密。第一次用要先设密码；设为私密时可顺便清除这个库已有的播放记录。
 * 设为私密不解锁：锁着时这个库直接藏进锁着的私密库里（以前会顺手解锁，等于不输密码就能看所有私密库）。
 * 刚在这里第一次设密码时，设密码那一步已经解锁了（那时还没有别的私密库）。
 */
@Composable
fun PrivacyMenu(r: Root, onDismiss: () -> Unit) {
    val app = App.get()
    val priv = privateNow()
    var step by remember { mutableStateOf(if (priv.isPrivateLibrary(r.key)) "unset" else if (priv.hasPin) "set" else "pin") }
    fun where() = if (priv.hideEntry) tr(MR.strings.press_and_hold_the_title_on_home_to) else tr(MR.strings.open_it_from_private_libraries_on_home)

    when (step) {
        "pin" -> SetPinDialog(onDone = { step = "set" }, onDismiss = onDismiss)
        "set" -> { var clear by remember { mutableStateOf(false) }; AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Rounded.Lock, null) },
            title = { Text(tr(MR.strings.make_private_3, r.title)) },
            text = {
                Column { Text(
                    tr(MR.strings.once_its_private_n_home_no_longer_shows),
                    // 小屏、大字体放不下时说明自己滚，下面的勾选框总看得到
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                )
                    // 默认不清：清掉找不回来
                    Row(
                        Modifier.padding(top = Dimens.md).fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(clear, role = androidx.compose.ui.semantics.Role.Checkbox) { clear = it }.tag("private-clear"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(clear, null, Modifier.padding(end = Dimens.sm, top = Dimens.sm, bottom = Dimens.sm))
                        Text(tr(MR.strings.also_clear_this_librarys_history_and))
                    }
                }
            },
            confirmButton = {
                TextButton(modifier = Modifier.tag("private-keep"), onClick = {
                    app.privateActions.setPrivate(r.key, "", clear)
                    AppMessages.show(if (clear) tr(MR.strings.made_private_and_its_history_was, where()) else tr(MR.strings.made_private, where())); onDismiss()
                }) { Text(tr(MR.strings.make_private_2)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
        ) }
        else -> ConfirmDialog(
            tr(MR.strings.make_normal_again, r.title), tr(MR.strings.it_will_always_be_shown_on_home_and), tr(MR.strings.make_normal),
            onConfirm = { app.privateActions.setNormal(r.key); AppMessages.show(tr(MR.strings.is_no_longer_private, r.title)); onDismiss() },
            onDismiss = onDismiss,
        )
    }
}

/** 列表只露出前几条时，下面的「全部 N 条」（首页和私密页共用） */
@Composable
internal fun MoreButton(open: Boolean, more: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.padding(horizontal = Dimens.xs), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) { Text(if (open) tr(MR.strings.collapse) else more) }
