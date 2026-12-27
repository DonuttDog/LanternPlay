package app.remoteplayer.ui

import app.remoteplayer.i18n.*
import app.remoteplayer.ui.components.IconTile
import app.remoteplayer.ui.components.iconOf
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.Routes
import app.remoteplayer.data.noteIn
import app.remoteplayer.library.LocalLibConf
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.Root
import app.remoteplayer.openFolder
import app.remoteplayer.openPlayer
import app.remoteplayer.ui.components.CONTINUE_HEIGHT
import app.remoteplayer.ui.components.ItemActions
import app.remoteplayer.ui.components.ItemActionsSheet
import app.remoteplayer.ui.components.ItemCard
import app.remoteplayer.ui.components.RecentRow
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.components.widthAt
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.MediaRow
import app.remoteplayer.ui.components.MiniPlayer
import app.remoteplayer.ui.components.MissingLibrariesDialog
import app.remoteplayer.ui.components.missingLibraries
import app.remoteplayer.ui.components.SectionHeader
import app.remoteplayer.ui.novel.Segments
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.Format
import app.remoteplayer.ui.components.tag
import kotlinx.coroutines.launch

/** 没展开时「最近」列几条、「书架」列几本 */
private const val FEW_RECENTS = 5
private const val FEW_BOOKS = 6
private val TABS get() = listOf(tr(MR.strings.continue_), tr(MR.strings.recent), tr(MR.strings.bookshelf))

/**
 * 私密页：私密库的继续、最近、书架、各个库、收藏和下载都在这里，首页上一样都不出现。
 * 只在解锁后显示（外面套着 PrivateOnly），一锁上就退回首页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateScreen(nav: NavHostController) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    val priv = privateNow()
    val none = priv.count == 0
    val store by app.store.data.collectAsState()
    val novels by app.novels.data.collectAsState()
    val data by app.privateStore.data.collectAsState()
    val dls by app.downloads.items.collectAsState()
    val thumbs = priv.allows(PrivateAllow.RECENT_THUMBS)

    val (shelf, going, recents, favorites) = remember(priv, store.history, novels, data) { Shelf.page(priv, store.history, novels, data) }
    val downloaded = dls.values.count { priv.isPrivateLibrary(it.root) && it.complete }

    val localLibs = app.local.libs.collectAsState().value.filter { priv.isPrivateLibrary(it.id) }
    val localStats = localStats(localLibs)
    val pcLibs = rememberPcLibraries().filter { priv.isPrivateLibrary(it.id) }
    // 库的数量可能变了：连得上就刷新一次，连不上用上次记下的。电脑上移除了的私密库也在这时清掉
    val missing = missingLibraries()
    var showMissing by remember { mutableStateOf(false) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var allRecents by rememberSaveable { mutableStateOf(false) }
    var allBooks by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<ItemActions?>(null) }
    var manage by remember { mutableStateOf<LocalLibConf?>(null) }
    var privacyFor by remember { mutableStateOf<Root?>(null) }

    fun openFile(root: Root, path: String) { scope.launch { openFileInFolder(nav, root, path) } }
    /** 漫画打开看到的那张；还没看过就打开文件夹 */
    fun openComic(root: Root, folder: String) =
        store.history.reading[root.itemKey(folder)]?.let { openFile(root, it.path) } ?: nav.openFolder(root, folder)
    fun open(root: Root, path: String, type: MediaType) = when (type) {
        MediaType.IMAGE -> openComic(root, path)
        MediaType.AUDIO -> nav.openFolder(root, path)
        MediaType.BOOK -> nav.navigate(Routes.novel(root, path))
        MediaType.VIDEO -> openFile(root, path)
    }

    Scaffold(
        topBar = {
            AppTopBar(tr(MR.strings.private_libraries), onBack = { nav.popBackStack() }, actions = {
                Box {
                    var open by remember { mutableStateOf(false) }
                    IconButton(onClick = { open = true }) { Icon(Icons.Rounded.DeleteSweep, tr(MR.strings.clear_private_history)) }
                    DropdownMenu(open, { open = false }) {
                        DropdownMenuItem({ Text(tr(MR.strings.clear_continue)) }, { open = false; confirm = "continue" }, enabled = going.isNotEmpty())
                        DropdownMenuItem({ Text(tr(MR.strings.clear_recent)) }, { open = false; confirm = "recents" }, enabled = recents.isNotEmpty())
                        DropdownMenuItem({ Text(tr(MR.strings.clear_all_history)) }, { open = false; confirm = "all" })
                    }
                }
                IconButton(onClick = { app.privacy.lock(); AppMessages.show(tr(MR.strings.locked)) }, Modifier.tag("private-lock")) { Icon(Icons.Rounded.Lock, tr(MR.strings.lock_2)) }
            })
        },
        bottomBar = { MiniPlayer(onOpen = { nav.openPlayer() }) },
    ) { pad ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
            val columns = (minOf(maxWidth, Dimens.maxContentWidth) / 100.dp).toInt().coerceAtLeast(1)
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxSize().tag("private"), contentPadding = PaddingValues(bottom = Dimens.xl),
            ) {
                val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                // 没看完的漫画和小说三个列表里都有，所以一次只显示一个
                if (!none) item(key = "tabs", span = full) {
                    Segments(TABS, tab, Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm).tag("private-tabs")) { tab = it }
                }
                if (!none) when (tab) {
                    0 -> if (going.isEmpty()) item(key = "ge", span = full) { Hint(tr(MR.strings.things_youve_started_show_up_here)) } else item(key = "going", span = full) {
                        // 刚看过的排到最前时回到开头，不停在原来那张上
                        val row = rememberLazyListState()
                        LaunchedEffect(going.first().key) { row.scrollToItem(0) }
                        LazyRow(state = row, contentPadding = PaddingValues(horizontal = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                            items(going, key = { "${it.type}:${it.key}" }) { i ->
                                ItemCard(i, i.noteIn(store.history), Modifier.width(widthAt(CONTINUE_HEIGHT, i.type)), thumbs, onClick = { open(i.root, i.path, i.type) }) {
                                    menu = ItemActions(i.title, i.root, i.path, i.type, tr(MR.strings.remove_from_continue_keeps_your)) { app.privateStore.removeContinue(i.key) }
                                }
                            }
                        }
                    }
                    1 -> if (!priv.allows(PrivateAllow.HISTORY)) item(key = "roff", span = full) {
                        Column(Modifier.padding(horizontal = Dimens.lg)) {
                            Text(tr(MR.strings.recently_viewed_items_arent_recorded), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { app.privateActions.setAllowed(PrivateAllow.HISTORY, true) }, contentPadding = PaddingValues(0.dp)) { Text(tr(MR.strings.start_recording_only_shown_on_this_page), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    } else if (recents.isEmpty()) item(key = "re", span = full) { Hint(tr(MR.strings.things_youve_watched_or_listened_to)) } else {
                        items(if (allRecents) recents else recents.take(FEW_RECENTS), key = { "r:${it.type}:${it.key}" }, span = { full() }) { r ->
                            RecentRow(r, store, listOf(r.type.title, r.rootRef.title, Format.date(r.time)).joinToString(" · "), thumbs = thumbs, onClick = { open(r.rootRef, r.path, r.type) }) {
                                menu = ItemActions(r.name, r.rootRef, r.path, r.type, tr(MR.strings.remove_from_recent)) { app.privateStore.removeRecent(r) }
                            }
                        }
                        if (recents.size > FEW_RECENTS) item(key = "rm", span = full) { MoreButton(allRecents, tr(MR.strings.show_all, recents.size)) { allRecents = !allRecents } }
                    }
                    else -> {
                        if (shelf.isEmpty()) item(key = "se", span = full) {
                            Hint(tr(MR.strings.comics_and_books_youve_read_show_up))
                        }
                        itemsIndexed(if (allBooks) shelf else shelf.take(FEW_BOOKS), key = { _, i -> "s:${i.type}:${i.key}" }) { n, i ->
                            // 每格一样宽，两边和标题对齐、中间也隔这么多：越靠右的格子左边留得越少
                            val col = n % columns
                            val sides = PaddingValues(start = Dimens.lg * (columns - col) / columns, end = Dimens.lg * (col + 1) / columns, top = Dimens.xs, bottom = Dimens.xs)
                            ItemCard(i, i.noteIn(store.history), Modifier.padding(sides).fillMaxWidth(), thumbs, onClick = { open(i.root, i.path, i.type) }) {
                                menu = ItemActions(i.title, i.root, i.path, i.type, tr(MR.strings.remove_from_bookshelf)) { app.privateStore.removeFromShelf(i.key) }
                            }
                        }
                        if (shelf.size > FEW_BOOKS) item(key = "sm", span = full) { MoreButton(allBooks, tr(MR.strings.show_all_2, shelf.size)) { allBooks = !allBooks } }
                    }
                }

                item(key = "lh", span = full) { SectionHeader(tr(MR.strings.my_private_libraries)) }
                if (none) item(key = "le", span = full) { Hint(tr(MR.strings.no_private_libraries_yet_press_and_hold)) }
                // 不取库里的画面当封面：私密库的东西不进普通的首页缓存，这里只写名字和数量
                items(pcLibs.map { Root.of(it) to it } + localLibs.mapIndexed { i, c -> c.root to localStats[i] }, key = { "l:" + it.first.key }, span = { full() }) { (r, stats) ->
                    val menuOf = { localLibs.firstOrNull { it.id == r.key }?.let { manage = it } ?: run { privacyFor = r } }
                    MediaRow(
                        r.title, stats?.let { Format.brief(it) } ?: tr(MR.strings.folder_on_this_phone),
                        leading = { IconTile(iconOf(stats)) }, onClick = { nav.openFolder(r, "") }, onLongClick = menuOf,
                        trailing = { IconButton(onClick = menuOf) { Icon(Icons.Rounded.MoreVert, tr(MR.strings.manage, r.title), tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
                    )
                }
                if (missing.isNotEmpty()) item(key = "missing", span = full) {
                    MediaRow(
                        trn(MR.plurals.missing_libraries, missing.size, missing.size), tr(MR.strings.not_on_the_pcs_list_tap_to_check),
                        leading = { IconTile(Icons.AutoMirrored.Rounded.HelpOutline) }, onClick = { showMissing = true }, modifier = Modifier.tag("private-missing"),
                    )
                }
                if (favorites.isNotEmpty()) {
                    item(key = "fh", span = full) { SectionHeader(tr(MR.strings.favorites)) }
                    items(favorites, key = { "f:${it.root}:${it.path}" }, span = { full() }) { f ->
                        FavoriteRow(f, store, onClick = { if (f.folder) nav.openFolder(f.rootRef, f.path) else openFile(f.rootRef, f.path) })
                    }
                }
                if (dls.values.any { priv.isPrivateLibrary(it.root) }) item(key = "dl", span = full) {
                    MediaRow(
                        tr(MR.strings.downloaded), trn(MR.plurals.files_2, downloaded, downloaded), leading = { IconTile(Icons.Rounded.DownloadForOffline) },
                        onClick = { nav.navigate(Routes.PRIVATE_DOWNLOADS) },
                    )
                }
            }
        }
    }

    menu?.let { m -> ItemActionsSheet(m, onOpenFolder = { nav.openFolder(m.root, m.folder) }) { menu = null } }
    manage?.let { c -> LocalLibraryManager(c, onDismiss = { manage = null }, onPrivacy = { privacyFor = it }) }
    privacyFor?.let { r -> PrivacyMenu(r, onDismiss = { privacyFor = null }) }
    if (showMissing) MissingLibrariesDialog(missing) { showMissing = false }
    val dismiss = { confirm = null }
    when (confirm) {
        "continue" -> ConfirmDialog(
            tr(MR.strings.clear_continue_2), tr(MR.strings.this_only_empties_the_list_your_place), tr(MR.strings.clear_2),
            onConfirm = { app.privateStore.clearContinue(); confirm = null }, onDismiss = dismiss, destructive = true,
        )
        "recents" -> ConfirmDialog(
            tr(MR.strings.clear_recent_2), tr(MR.strings.this_only_empties_this_list_for_private), tr(MR.strings.clear_2),
            onConfirm = { app.privateStore.clearRecents(); confirm = null }, onDismiss = dismiss, destructive = true,
        )
        "all" -> ConfirmDialog(
            tr(MR.strings.clear_all_private_history), tr(MR.strings.recent_items_playback_progress_and), tr(MR.strings.clear),
            onConfirm = {
                app.privateActions.clearRecords()
                confirm = null; AppMessages.show(tr(MR.strings.private_history_cleared))
            },
            onDismiss = dismiss, destructive = true,
        )
    }
}

@Composable
private fun Hint(text: String) = Text(
    text, Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)
