package app.remoteplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.Routes
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.grouped
import app.remoteplayer.data.only
import app.remoteplayer.openFolder
import app.remoteplayer.openImage
import app.remoteplayer.openPlayer
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.BookRow
import app.remoteplayer.ui.components.EmptyState
import app.remoteplayer.ui.components.ErrorState
import app.remoteplayer.ui.components.FastScrollbar
import app.remoteplayer.ui.components.FolderRow
import app.remoteplayer.ui.components.MediaRow
import app.remoteplayer.ui.components.MiniPlayer
import app.remoteplayer.ui.components.MusicRow
import app.remoteplayer.ui.components.SectionHeader
import app.remoteplayer.ui.components.VideoRow
import app.remoteplayer.ui.components.nameOfKey
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.util.Errors
import app.remoteplayer.util.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 在一个库的 [under] 文件夹里找文件；[root] 为 null 时找首页上的所有库（私密库的不找，也不提） */
@Composable
fun SearchScreen(nav: NavHostController, root: Root?, under: String) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var q by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<List<Pair<Root, SearchResult>>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<Pair<Root, MenuTarget>?>(null) }
    val focus = remember { FocusRequester() }
    val store by app.store.data.collectAsState()
    val playing by app.playback.ui.collectAsState()
    val cols = imageColumns(LocalConfiguration.current.screenWidthDp.dp.coerceAtMost(Dimens.maxContentWidth))
    val historyRaw by app.settings.searchHistory.state.collectAsState()
    val history = historyRaw.lines().filter { it.isNotBlank() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(q) {
        if (q.isBlank()) { result = null; error = null; return@LaunchedEffect }
        delay(300)
        loading = true
        try {
            result = if (root != null) listOf(root to app.repo.search(root, q, under)) else searchEverywhere(q)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result = null; error = Errors.friendly(e, "搜索失败")
        }
        loading = false
    }
    val where = when { root == null -> "所有媒体库"; under.isEmpty() -> "「${root.title}」"; else -> "「${Format.nameOf(under)}」" }
    val favs = store.history.favorites.map { it.root to it.path }.toSet()
    fun saveQuery() { if (root == null || !app.privacy.isPrivate(root)) app.settings.addSearch(q) }

    Scaffold(
        topBar = {
            AppTopBar("", onBack = { nav.popBackStack() }, titleContent = {
                TextField(
                    q, { q = it }, Modifier.fillMaxWidth().padding(end = Dimens.md).focusRequester(focus).tag("search"), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge, shape = Pill,
                    placeholder = { Text("搜索${where}", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Rounded.Close, "清空") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { saveQuery() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            })
        },
        bottomBar = { MiniPlayer(onOpen = { nav.openPlayer() }) },
    ) { pad ->
        val r = result
        val offline = r?.any { it.second.offline } == true
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                q.isBlank() && history.isEmpty() -> EmptyState(Icons.Rounded.Search, "找文件和文件夹", "输入名字里的几个字就行")
                q.isBlank() -> LazyColumn(Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxSize()) {
                    item { SectionHeader("最近搜索", actionLabel = "清除", onAction = { app.settings.searchHistory.set("") }) }
                    items(history, key = { "h:$it" }) { h ->
                        MediaRow(h, null, leading = { Icon(Icons.Rounded.History, null, Modifier.size(Dimens.icon), tint = MaterialTheme.colorScheme.onSurfaceVariant) }, onClick = { q = h })
                    }
                }
                error != null -> ErrorState(error!!, title = "搜索失败")
                r != null && r.all { it.second.isEmpty } && !loading -> EmptyState(Icons.Rounded.SearchOff, "没有找到「${q.trim()}」", if (offline) "连不上电脑，只搜了下载到手机上的" else "在${where}里没有这个名字的文件")
                r != null -> Box(Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxSize()) {
                val resultState = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize(), state = resultState) {
                    if (offline) item {
                        Text(
                            "连不上电脑，只搜了已下载到手机的", Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    r.filterNot { it.second.isEmpty }.forEach { (at, found) ->
                        val here = favs.filter { it.first == at.key }.map { it.second }.toSet()
                        if (root == null) item(key = "r:" + at.key) { SectionHeader(at.title) }
                        items(found.folders, key = { "d:" + at.key + ":" + it.path }) { f ->
                            FolderRow(at, f, f.path in here, onClick = { saveQuery(); nav.openFolder(at, f.path) }, onLongClick = { menuFor = at to MenuTarget(f.path, f.name, comic = f.images > 0) })
                        }
                        val files = found.items.grouped()
                        val titles = Format.videoTitles(files.only(MediaType.VIDEO).map { it.title })
                        // 搜出来的不知道在哪，写上所在的文件夹
                        fun where(f: FileEntry) = Format.nameOf(Format.parentOf(f.path)).ifEmpty { null }
                        items(files.filter { it.playable }, key = { "f:" + at.key + ":" + it.path }) { f ->
                            val open = { saveQuery(); scope.launch { openFileInFolder(nav, at, f.path) }; Unit }
                            val menu = { menuFor = at to MenuTarget(f.path, f.name, f) }
                            val now = playing.current?.let { it.root.key == at.key && it.file.path == f.path } == true
                            if (f.isVideo) VideoRow(at, f, store.history.progressOf(at, f.path), f.path in here, open, menu, playing = now, title = titles[f.title] ?: f.title, left = where(f))
                            else MusicRow(f, now, f.path in here, open, menu, cover = app.repo.coverModel(at, f.path))
                        }
                        items(files.only(MediaType.BOOK), key = { "f:" + at.key + ":" + it.path }) { f ->
                            BookRow(f, null, f.path in here, { saveQuery(); nav.navigate(Routes.novel(at, f.path)) }, { menuFor = at to MenuTarget(f.path, f.name, f) })
                        }
                        val images = files.only(MediaType.IMAGE)
                        if (images.isNotEmpty()) {
                            item { SectionHeader("图片 · ${images.size} 张") }
                            items(images.chunked(cols), key = { "i:" + at.key + ":" + it.first().path }) { row ->
                                ImageRow(at, row, cols) { f -> saveQuery(); nav.openImage(at, f.path) }
                            }
                        }
                    }
                }
                FastScrollbar(resultState) { _, key -> nameOfKey(key) }
                }
            }
        }
    }
    menuFor?.let { (at, t) -> ItemMenu(at, t, onDismiss = { menuFor = null }) }
}

/** 同时在首页上的每个库里找，按首页的顺序排；个别库读不了就跳过，全都读不了才算失败 */
private suspend fun searchEverywhere(q: String): List<Pair<Root, SearchResult>> = coroutineScope {
    val app = App.get()
    val pc = if (app.settings.isPaired) savedPcLibraries(app.settings.pcLibraries.value).map { Root.of(it) } else emptyList()
    val roots = (pc + app.local.libs.value.map { it.root }).filterNot { app.privacy.isPrivate(it) }
    val all = roots.map { r ->
        async {
            try {
                Result.success(r to app.repo.search(r, q, ""))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }.awaitAll()
    all.mapNotNull { it.getOrNull() }.ifEmpty { all.firstOrNull()?.getOrThrow(); emptyList() }
}
