package app.remoteplayer.desktop.ui

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.noteIn
import app.remoteplayer.data.Library
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Shelf
import app.remoteplayer.data.Root
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.ui.components.CONTINUE_HEIGHT
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.FavoriteRows
import app.remoteplayer.desktop.ui.components.IconLabel
import app.remoteplayer.desktop.ui.components.ItemCard
import app.remoteplayer.desktop.ui.components.MoreButton
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.RecentRow
import app.remoteplayer.desktop.ui.components.SectionTitle
import app.remoteplayer.desktop.ui.components.TopBar
import app.remoteplayer.desktop.ui.components.widthAt
import app.remoteplayer.desktop.ui.novel.Segments
import app.remoteplayer.desktop.ui.settings.rememberPrivacyToggle
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format
import kotlinx.coroutines.launch

/** 没展开时「最近」列几条、「书架」列几本 */
private const val FEW_RECENTS = 6
private const val FEW_BOOKS = 14
private val TABS get() = listOf(tr(MR.strings.continue_), tr(MR.strings.recent), tr(MR.strings.bookshelf))

/**
 * 私密库专页：继续、最近、书架、收藏和各个私密库都在这里，首页上一样都不出现。
 * 内容怎么拼由 core 的 [Shelf] 决定，和手机一样。只在解锁后显示，一锁上就退回首页。
 */
@Composable
fun PrivateScreen(app: AppState) {
    val scope = rememberCoroutineScope()
    val priv by app.privacy.state.collectAsState()
    val none = priv.count == 0
    val store by app.store.data.collectAsState()
    val novels by app.store.novels.data.collectAsState()
    val data by app.store.shelf.data.collectAsState()
    val thumbs = priv.allows(PrivateAllow.RECENT_THUMBS)
    val toggle = rememberPrivacyToggle(app)

    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val libs by produceState<List<Library>?>(null, attempt) {
        runCatching { app.api.info().roots }.onSuccess { l -> l.forEach(Root::of); value = l; error = null }.onFailure { error = it.message ?: tr(MR.strings.cant_reach_the_app_service) }
    }

    val (shelf, going, recents, favorites) = remember(priv, store.history, novels, data) { Shelf.page(priv, store.history, novels, data) }
    val history = priv.allows(PrivateAllow.HISTORY)

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var allRecents by rememberSaveable { mutableStateOf(false) }
    var allBooks by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }

    fun open(root: Root, path: String, type: MediaType) { when (type) {
        MediaType.IMAGE -> app.openComic(root, path)
        MediaType.AUDIO -> app.nav.open(Screen.Browse(root, path))
        MediaType.BOOK -> app.openBook(root, path)
        MediaType.VIDEO -> scope.launch { app.openIn(root, path) }
    } }
    fun menu(root: Root, path: String, type: MediaType, remove: String, onRemove: () -> Unit) = listOf(
        ContextMenuItem(tr(MR.strings.open)) { open(root, path, type) },
        ContextMenuItem(tr(MR.strings.open_containing_folder)) { app.nav.open(Screen.Browse(root, if (type == MediaType.IMAGE || type == MediaType.AUDIO) path else Format.parentOf(path))) },
        ContextMenuItem(remove, onRemove),
    )

    Column(Modifier.fillMaxSize()) {
        TopBar(tr(MR.strings.private_libraries), onBack = app.nav::back) {
            Box {
                var open by remember { mutableStateOf(false) }
                QuietText({ open = true }) { IconLabel(Icons.Rounded.DeleteSweep, tr(MR.strings.clear_history_2)) }
                DropdownMenu(open, { open = false }) {
                    DropdownMenuItem({ Text(tr(MR.strings.clear_continue)) }, { open = false; confirm = "continue" }, enabled = going.isNotEmpty())
                    DropdownMenuItem({ Text(tr(MR.strings.clear_recent)) }, { open = false; confirm = "recents" }, enabled = recents.isNotEmpty())
                    DropdownMenuItem({ Text(tr(MR.strings.clear_all_history)) }, { open = false; confirm = "all" })
                }
            }
            QuietButton(app::lockPrivate, Modifier.padding(horizontal = Dimens.sm)) { IconLabel(Icons.Rounded.Lock, tr(MR.strings.lock_2)) }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(120.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Dimens.xl, end = Dimens.xl, bottom = Dimens.xl),
            horizontalArrangement = Arrangement.spacedBy(Dimens.lg), verticalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            // 没看完的漫画和小说三个列表里都有，所以一次只显示一个
            if (!none) item(key = "tabs", span = full) {
                Row(Modifier.padding(top = Dimens.lg, bottom = Dimens.xs)) { Segments(TABS, tab, Modifier.widthIn(max = 360.dp)) { tab = it } }
            }
            if (!none) when (tab) {
                0 -> if (going.isEmpty()) item(key = "ge", span = full) { Hint(tr(MR.strings.things_youve_started_show_up_here)) } else item(key = "going", span = full) {
                    // 刚看过的排到最前时回到开头，不停在原来那张上
                    val row = rememberLazyListState()
                    LaunchedEffect(going.first().key) { row.scrollToItem(0) }
                    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(Dimens.lg)) {
                        items(going, key = { "${it.type}:${it.key}" }) { i ->
                            ItemCard(app, i, i.noteIn(store.history), thumbs, Modifier.width(widthAt(CONTINUE_HEIGHT, i.type)), { open(i.root, i.path, i.type) }) {
                                menu(i.root, i.path, i.type, tr(MR.strings.remove_from_continue_keeps_your_2)) { app.store.shelf.removeContinue(i.key) }
                            }
                        }
                    }
                }
                1 -> if (!history) item(key = "roff", span = full) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(MR.strings.recently_viewed_items_arent_recorded), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        QuietText({ app.privateActions.setAllowed(PrivateAllow.HISTORY, true) }) { Text(tr(MR.strings.start_recording_only_shown_on_this_page)) }
                    }
                } else if (recents.isEmpty()) item(key = "re", span = full) { Hint(tr(MR.strings.things_youve_watched_or_listened_to)) } else {
                    items((if (allRecents) recents else recents.take(FEW_RECENTS)).chunked(2), key = { row -> "r:${row[0].type}:${row[0].key}" }, span = { full() }) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.lg)) {
                            row.forEach { r ->
                                Box(Modifier.weight(1f)) {
                                    RecentRow(app, r, listOf(r.type.title, r.rootRef.title, Format.date(r.time)).joinToString(" · "), store, thumbs, { open(r.rootRef, r.path, r.type) }) { menu(r.rootRef, r.path, r.type, tr(MR.strings.remove_from_recent)) { app.store.shelf.removeRecent(r) } }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (recents.size > FEW_RECENTS) item(key = "rm", span = full) { MoreButton(allRecents, tr(MR.strings.show_all, recents.size)) { allRecents = !allRecents } }
                }
                else -> {
                    if (shelf.isEmpty()) item(key = "se", span = full) { Hint(tr(MR.strings.comics_and_books_youve_read_show_up_2)) }
                    items(if (allBooks) shelf else shelf.take(FEW_BOOKS), key = { "s:${it.type}:${it.key}" }) { i ->
                        ItemCard(app, i, i.noteIn(store.history), thumbs, Modifier.fillMaxWidth(), { open(i.root, i.path, i.type) }) { menu(i.root, i.path, i.type, tr(MR.strings.remove_from_bookshelf)) { app.store.shelf.removeFromShelf(i.key) } }
                    }
                    if (shelf.size > FEW_BOOKS) item(key = "sm", span = full) { MoreButton(allBooks, tr(MR.strings.show_all_2, shelf.size)) { allBooks = !allBooks } }
                }
            }

            if (favorites.isNotEmpty()) {
                item(key = "fh", span = full) { SectionTitle(tr(MR.strings.favorites)) }
                item(key = "fav", span = full) { FavoriteRows(app, favorites, store, thumbs) }
            }
            item(key = "lh", span = full) { SectionTitle(tr(MR.strings.my_private_libraries)) }
            val mine = libs.orEmpty().filter { priv.isPrivateLibrary(it.id) }
            if (none) item(key = "le", span = full) { Hint(tr(MR.strings.no_private_libraries_yet_right_click_a)) }
            else if (libs == null && error != null) item(key = "lx", span = full) {
                Row(verticalAlignment = Alignment.CenterVertically) { Hint(tr(MR.strings.couldnt_read_the_libraries, error)); QuietText({ attempt++ }) { Text(tr(MR.strings.retry)) } }
            }
            if (mine.isNotEmpty()) item(key = "libs", span = full) { BoxWithConstraints { LibraryGrid(mine, maxWidth, { it.id }, most = 240.dp) { l -> LibraryTile(app, l, true, toggle) } } }
        }
    }

    when (confirm) {
        "continue" -> Confirm(tr(MR.strings.clear_continue_2), tr(MR.strings.this_only_empties_the_list_your_place_2), tr(MR.strings.clear_2), { confirm = null }) { app.store.shelf.clearContinue() }
        "recents" -> Confirm(tr(MR.strings.clear_recent_2), tr(MR.strings.this_only_empties_this_list_for_private), tr(MR.strings.clear_2), { confirm = null }) { app.store.shelf.clearRecents() }
        "all" -> Confirm(
            tr(MR.strings.clear_all_private_history), tr(MR.strings.recent_items_playback_progress_and_2), tr(MR.strings.clear), { confirm = null },
        ) { app.privateActions.clearRecords(); app.toast(tr(MR.strings.private_history_cleared)) }
    }
}

@Composable
private fun Hint(text: String) = Text(text, Modifier.padding(vertical = Dimens.xs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
