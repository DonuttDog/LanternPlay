package app.remoteplayer.ui

import app.remoteplayer.download.DlWait
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.data.Root
import app.remoteplayer.download.DlFolder
import app.remoteplayer.download.DlState
import app.remoteplayer.download.Downloads
import app.remoteplayer.download.Offline
import app.remoteplayer.i18n.*
import app.remoteplayer.openFolder
import app.remoteplayer.openPlayer
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.EmptyState
import app.remoteplayer.ui.components.FastScrollbar
import app.remoteplayer.ui.components.FolderPicture
import app.remoteplayer.ui.components.MediaRow
import app.remoteplayer.ui.components.MiniPlayer
import app.remoteplayer.ui.components.QuietButton
import app.remoteplayer.ui.components.RemoveDownloadsDialog
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.components.ThinProgress
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Format

/**
 * 已下载到手机的：按文件夹列出，点开先只列已下载的，可以改成显示全部（连不上电脑时也能看）。
 * 顶部是占用、剩余空间和下载进度；私密库的不在这里，从私密页进来（[private]）才单独列。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(nav: NavHostController, private: Boolean = false) {
    val app = App.get()
    val d = app.downloads
    val items by d.items.collectAsState()
    val status by d.status.collectAsState()
    val priv = privateNow()
    fun mine(root: String) = priv.isPrivateLibrary(root) == private
    val wifiOnly by app.settings.downloadWifiOnly.state.collectAsState()
    val visible = items.values.filter { mine(it.root) }
    val folders = Offline.folders(visible)
    val used = visible.sumOf { if (it.complete) it.stored.takeIf { s -> s > 0 } ?: it.size else it.done }
    val free = remember(items.size) { d.freeBytes() }
    var menuFor by remember { mutableStateOf<DlFolder?>(null) }
    var removing by remember { mutableStateOf<DlFolder?>(null) }
    val follows by app.following.all.collectAsState()
    var confirmAll by remember { mutableStateOf(false) }
    // 从列表数，不用 status.pending：那个一秒才更新一次，刚点下载就进来时先少一块、过一会儿才冒出来，把下面的按钮顶走，点下去落空
    val pending = visible.count { it.active }
    val paused = visible.count { it.state == DlState.PAUSED || it.state == DlState.FAILED }

    fun open(f: DlFolder) {
        val r = Root.of(f.root, f.rootTitle)
        Root.register(r)
        nav.openFolder(r, f.path, saved = true)
    }

    Scaffold(
        topBar = { AppTopBar(if (private) tr(MR.strings.downloads_from_private_libraries) else tr(MR.strings.downloaded), onBack = { nav.popBackStack() }) },
        bottomBar = { MiniPlayer(onOpen = { nav.openPlayer() }) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
            val listState = rememberLazyListState()
            LazyColumn(Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxSize().tag("downloads"), state = listState, contentPadding = PaddingValues(bottom = Dimens.xl)) {
                if (visible.isNotEmpty()) item {
                    Column(Modifier.padding(horizontal = Dimens.lg).padding(bottom = Dimens.sm), verticalArrangement = Arrangement.spacedBy(Dimens.xs)) {
                        Text(
                            trn(MR.plurals.files_free_on_this_phone, visible.count { it.complete }, visible.count { it.complete }, Format.size(used), Format.size(free)),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (pending > 0) {
                            val pct = if (status.total > 0) (status.done.toFloat() / status.total).coerceIn(0f, 1f) else 0f
                            Text(
                                status.waiting?.let { tr(MR.strings.left, pending, it.text) }
                                    ?: (tr(MR.strings.downloading_left, pending) + if (status.speed > 0) " · " + tr(MR.strings.s, Format.size(status.speed)) else ""),
                                Modifier.padding(top = Dimens.md), style = MaterialTheme.typography.titleMedium,
                                color = if (status.waiting != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                            )
                            if (status.waiting == null) ThinProgress(pct, Modifier.fillMaxWidth().padding(vertical = Dimens.xs))
                            Row(Modifier.padding(top = Dimens.xs), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                                QuietButton({ d.pauseAll() }, Modifier.tag("downloads-pause")) { Icon(Icons.Rounded.Pause, null, Modifier.size(Dimens.iconMd)); Text(tr(MR.strings.pause_all), Modifier.padding(start = Dimens.xs)) }
                                if (status.waiting == DlWait.WIFI) QuietButton({ d.allowMetered = true; d.kick(force = true) }) { Text(tr(MR.strings.use_mobile_data)) }
                                if (status.waiting == DlWait.NO_SPACE) QuietButton({ d.kick(force = true) }) { Text(tr(MR.strings.continue_after_freeing_up_space)) }
                            }
                        } else if (paused > 0) QuietButton({ d.resumeAll() }, Modifier.padding(top = Dimens.sm).tag("downloads-resume")) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(Dimens.iconMd)); Text(tr(MR.strings.continue_paused_or_failed, paused), Modifier.padding(start = Dimens.xs))
                        }
                    }
                }
                if (folders.isEmpty()) item {
                    EmptyState(
                        Icons.Rounded.DownloadForOffline, tr(MR.strings.no_downloads_yet),
                        tr(MR.strings.open_a_folder_and_tap_the_download),
                        Modifier.fillMaxWidth().padding(vertical = 96.dp),
                    )
                } else {
                    items(folders, key = { it.root + ":" + it.path }) { f -> FolderLine(f, follows[Offline.key(f.root, f.path)]?.count, onClick = { open(f) }, onLongClick = { menuFor = f }) }
                }
                item(key = "more") {
                    SettingsGroup(tr(MR.strings.download_settings)) {
                        SwitchRow(Icons.Rounded.Wifi, tr(MR.strings.only_download_on_wi_fi), tr(MR.strings.on_mobile_data_downloads_wait_and_start), wifiOnly) {
                            app.settings.downloadWifiOnly.set(it); d.kick(force = true)
                        }
                        if (visible.isNotEmpty()) SettingRow(Icons.Rounded.DeleteSweep, tr(MR.strings.delete_all_downloads), titleColor = MaterialTheme.colorScheme.error, modifier = Modifier.tag("downloads-clear")) { confirmAll = true }
                    }
                }
            }
            FastScrollbar(listState)
        }
    }

    menuFor?.let { f ->
        val keys = Offline.inFolder(visible, f.root, f.path, recursive = false).map { it.key }
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(f.name.ifEmpty { f.rootTitle }, Modifier.padding(horizontal = Dimens.xl).padding(bottom = Dimens.sm), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SheetRow(Icons.Rounded.FolderOpen, tr(MR.strings.open)) { menuFor = null; open(f) }
            if (f.complete < f.count) {
                if (f.failed + f.paused > 0) SheetRow(Icons.Rounded.Refresh, tr(MR.strings.continue_or_retry_the_rest)) { d.resume(keys); menuFor = null }
                if (f.count - f.complete - f.failed - f.paused > 0) SheetRow(Icons.Rounded.Pause, tr(MR.strings.pause)) { d.pause(keys); menuFor = null }
            }
            val followed = follows[Offline.key(f.root, f.path)]
            if (followed != null) SheetRow(Icons.Rounded.Close, tr(MR.strings.stop_following_keep_whats_downloaded)) {
                app.following.unfollow(Root.of(f.root, f.rootTitle), f.path); AppMessages.show(tr(MR.strings.no_longer_following_your_downloads_are)); menuFor = null
            }
            SheetRow(Icons.Rounded.DeleteOutline, tr(MR.strings.delete_this_folders_downloads, Format.size(f.bytes))) { removing = f; menuFor = null }
        }
    }
    removing?.let { f ->
        val inside = Offline.inFolder(visible, f.root, f.path, recursive = false)
        val followed = follows[Offline.key(f.root, f.path)] != null
        RemoveDownloadsDialog(f.name.ifEmpty { f.rootTitle }, inside, followed, onDismiss = { removing = null }) {
            if (followed) app.following.unfollow(Root.of(f.root, f.rootTitle), f.path)
            d.remove(inside.map { it.key }); AppMessages.show(trn(MR.plurals.deleted_downloads, inside.size, inside.size))
        }
    }
    if (confirmAll) ConfirmDialog(
        tr(MR.strings.delete_all_downloads_2), sentences(trn(MR.plurals.all_downloaded_files_on_this_phone_will, visible.size, visible.size, Format.size(used)), tr(MR.strings.shows_you_follow_will_no_longer_be).takeIf { follows.values.any { mine(it.root) } }), tr(MR.strings.delete_all),
        onConfirm = {
            app.following.unfollowAll { mine(it.root) }
            d.remove(visible.map { it.key }); confirmAll = false
        },
        onDismiss = { confirmAll = false }, destructive = true,
    )
}

@Composable
private fun FolderLine(f: DlFolder, followCount: Int?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val state = when {
        f.complete == f.count -> null
        f.failed > 0 -> tr(MR.strings.failed, f.failed)
        f.paused > 0 -> tr(MR.strings.paused, f.complete, f.count)
        else -> tr(MR.strings.downloading_2, f.complete, f.count)
    }
    Column {
        MediaRow(
            f.name.ifEmpty { f.rootTitle.ifEmpty { tr(MR.strings.top_of_the_library) } },
            listOfNotNull(
                (listOf(f.rootTitle) + f.path.substringBeforeLast('/', "").split('/')).filter { it.isNotEmpty() }.joinToString(" › ").takeIf { f.path.isNotEmpty() && it.isNotEmpty() },
                Format.counts(f.videos, f.songs, f.images, 0, f.books).ifEmpty { null },
                Format.size(f.bytes),
                followCount?.let { trn(MR.plurals.following_episodes_ready, it, it) },
                state,
            ).joinToString(" · "),
            leading = { FolderPicture(pictureOf(f)) }, onClick = onClick, onLongClick = onLongClick, titleMaxLines = 2,
        )
        if (state != null) ThinProgress(f.complete.toFloat() / f.count, Modifier.fillMaxWidth().padding(start = Dimens.lg + Dimens.leading + Dimens.md, end = Dimens.lg))
    }
}

/** 这个文件夹的图。没有封面的歌、小说画文件夹图标 */
@Composable
private fun pictureOf(f: DlFolder): Any? {
    if (f.preview.isEmpty()) return null
    val repo = App.get().repo
    val r = Root.of(f.root, f.rootTitle)
    return if (f.videos + f.images > 0) repo.thumbModel(r, f.preview) else repo.coverModel(r, f.preview)
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Dimens.xl, vertical = Dimens.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, Modifier.padding(start = Dimens.lg), style = MaterialTheme.typography.bodyLarge)
    }
}
