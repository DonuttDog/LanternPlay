package app.remoteplayer.ui.components

import app.remoteplayer.download.DlWait
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Listing
import app.remoteplayer.data.Root
import app.remoteplayer.download.DlItem
import app.remoteplayer.download.DlState
import app.remoteplayer.download.Follow
import app.remoteplayer.download.FollowRules
import app.remoteplayer.download.Offline
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Errors
import app.remoteplayer.util.Format

/** 列表行右侧的下载标记：下完了、下载中（带进度）、暂停、失败、电脑上的文件有更新 */
@Composable
fun DownloadMark(item: DlItem?, remote: FileEntry? = null) {
    item ?: return
    val m = Modifier.padding(start = Dimens.sm).size(Dimens.iconSm)
    when (item.state) {
        DlState.DONE ->
            if (remote != null && item.outdatedBy(remote)) Icon(Icons.Rounded.Update, tr(MR.strings.the_file_on_the_pc_has_changed), m, tint = MaterialTheme.colorScheme.tertiary)
            else Icon(Icons.Rounded.DownloadDone, tr(MR.strings.downloaded_to_this_phone), m.tag("download-done"), tint = MaterialTheme.colorScheme.primary)
        DlState.QUEUED, DlState.RUNNING -> {
            val live by App.get().downloads.live.collectAsState()
            val done = live[item.key] ?: item.done
            if (item.size > 0 && done > 0) CircularProgressIndicator({ (done.toFloat() / item.size).coerceIn(0f, 1f) }, m, strokeWidth = 2.dp)
            else CircularProgressIndicator(m, strokeWidth = 2.dp)
        }
        DlState.PAUSED -> Icon(Icons.Rounded.PauseCircle, tr(MR.strings.download_paused), m, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        DlState.FAILED -> Icon(Icons.Rounded.ErrorOutline, tr(MR.strings.download_failed), m, tint = MaterialTheme.colorScheme.error)
    }
}

/**
 * 下载一个文件夹：先列出要下的文件（可选连同子文件夹），显示个数、大小和手机剩余空间，确认后加入下载。
 * [here] 是页面上已经有的这一层列表（只下这一层时不用再请求电脑）。
 */
@Composable
fun DownloadDialog(root: Root, path: String, here: Listing?, onDismiss: () -> Unit) {
    val app = App.get()
    val d = app.downloads
    val subCount = here?.folders?.size
    var recursive by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) } // 用户自己点过勾选框
    var files by remember { mutableStateOf<List<FileEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recursive) {
        files = null; error = null
        try {
            val got = d.collect(root, path, recursive, here)
            // 这一层没有文件、只有子文件夹（漫画按话分文件夹很常见）：自动勾上「连同子文件夹」
            if (got.isEmpty() && !recursive && !touched && subCount != 0) { recursive = true; return@LaunchedEffect }
            files = got
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = Errors.friendly(e, tr(MR.strings.couldnt_list_the_files, e.message))
        }
    }
    val items by d.items.collectAsState()
    // 追剧：这一层有两集以上的视频时可以选「只备好接下来的几集」
    val following = app.following.of(root, path)
    var follow by remember { mutableStateOf(following != null) }
    var count by remember { mutableStateOf(following?.count ?: 3) }
    val followable = !recursive && files?.let { FollowRules.episodes(it).size >= 2 } == true
    val guess = remember { following?.let { it.anchor?.let { a -> a to it.anchorDone } } ?: app.following.guess(root, path) }
    val showGuess = remember { app.store.rules.keepsRecent(root, "", music = false) } // 不记播放记录的库不显示看到哪一集
    val followPlan = if (followable && follow) files?.let {
        FollowRules.plan(it, (following ?: Follow(root.key, root.title, path, anchor = guess?.first, anchorDone = guess?.second ?: false)).copy(count = count), items).want
    } else null
    val todo = followPlan ?: files?.filterNot { f -> items[Offline.key(root.key, f.path)]?.let { it.active || it.complete && !it.outdatedBy(f) } == true }
    val need = todo?.sumOf { it.size } ?: 0L
    val free = remember { d.freeBytes() }
    val enough = need + RESERVE < free
    val block = remember { d.networkBlock() }
    val private = app.privacy.isPrivate(root)

    fun start(metered: Boolean) {
        val xs = todo ?: return
        if (metered) d.allowMetered = true
        when {
            followable && follow -> {
                app.following.follow(root, path, count)
                AppMessages.show(trn(MR.plurals.following_the_next_episodes_will_always, count, count))
            }
            following != null && !follow -> {
                app.following.unfollow(root, path)
                AppMessages.show(tr(MR.strings.no_longer_following_your_downloads_are))
            }
            else -> {
                val n = d.enqueue(root, xs)
                AppMessages.show(if (n > 0) trn(MR.plurals.downloading_files_2, n, n) else tr(MR.strings.everything_is_already_downloaded))
            }
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(MR.strings.download_to_this_phone)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(if (path.isEmpty()) root.title else Format.nameOf(path), style = MaterialTheme.typography.titleSmall)
                if (subCount == null || subCount > 0) Row(
                    Modifier.fillMaxWidth().clickable { touched = true; recursive = !recursive }, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(recursive, { touched = true; recursive = it })
                    Text(if (subCount != null) tr(MR.strings.include_subfolders_with_deeper_ones, subCount) else tr(MR.strings.include_subfolders))
                }
                if (followable) {
                    Row(Modifier.fillMaxWidth().clickable { follow = !follow }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(follow, { follow = it })
                        Text(tr(MR.strings.follow_only_keep_the_next_few_episodes))
                    }
                    if (follow) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) { // 英文一行放不下四个
                            FollowRules.COUNTS.forEach { n -> FilterChip(count == n, { count = n }, { Text(trn(MR.plurals.episodes, n, n)) }) }
                        }
                        Text(
                            sentences(
                                if (!showGuess) null else guess?.let { (p, done) ->
                                    val last = Format.videoTitle(Format.stripExt(Format.nameOf(p)))
                                    if (done) tr(MR.strings.last_watched_finished, last) else tr(MR.strings.last_watched, last)
                                } ?: tr(MR.strings.you_havent_watched_anything_here_yet_so),
                                tr(MR.strings.episodes_youve_watched_are_deleted_by),
                            ),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    files == null -> {
                        Text(tr(MR.strings.calculating), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    followPlan != null && followPlan.isEmpty() -> Text(tr(MR.strings.the_next_episodes_are_already_on_this))
                    todo.isNullOrEmpty() -> Text(if (files!!.isEmpty()) { if (!recursive && subCount != 0) tr(MR.strings.no_files_at_this_level_you_can_tick) else tr(MR.strings.no_files_at_this_level) } else tr(MR.strings.everything_is_already_downloaded))
                    else -> {
                        Text(
                            if (followPlan != null) trn(MR.plurals.episodes_first, todo.size, todo.size, listOf(todo.first(), todo.last()).distinct().joinToString(" – ") { Format.videoTitle(it.title) }) + " · ${Format.size(need)}"
                            else trn(MR.plurals.files, todo.size, todo.size, Format.size(need)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            if (enough) tr(MR.strings.free_on_this_phone, Format.size(free)) else tr(MR.strings.free_on_this_phone_which_isnt_enough, Format.size(free)),
                            color = if (enough) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Text(
                    tr(MR.strings.subtitles_lyrics_thumbnails_and_covers),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (private) Text(tr(MR.strings.this_is_a_private_library_its_downloads), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (block == DlWait.WIFI || followable && follow && d.meteredByOverride()) Text(
                    tr(MR.strings.youre_not_on_wi_fi_the_download_will),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
            }
        },
        confirmButton = {
            when {
                followable && follow -> TextButton(onClick = { start(false) }, enabled = files != null && enough) { Text(if (following == null) tr(MR.strings.follow) else tr(MR.strings.save)) }
                following != null && !follow -> TextButton(onClick = { start(false) }) { Text(tr(MR.strings.stop_following)) }
                else -> TextButton(modifier = Modifier.tag("download-go"), onClick = { start(false) }, enabled = !todo.isNullOrEmpty() && enough) { Text(tr(MR.strings.download)) }
            }
        },
        dismissButton = {
            Row {
                // 追剧自动下的总是等 Wi-Fi，不提供「用流量下载」
                if (block == DlWait.WIFI && !(followable && follow)) TextButton(onClick = { start(true) }, enabled = !todo.isNullOrEmpty() && enough) { Text(tr(MR.strings.use_mobile_data)) }
                TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) }
            }
        },
    )
}

/** 删一整个文件夹的下载前问一下：要重新下很久 */
@Composable
fun RemoveDownloadsDialog(folder: String, items: Collection<DlItem>, followed: Boolean, onDismiss: () -> Unit, onRemove: () -> Unit) = ConfirmDialog(
    tr(MR.strings.delete_downloads_of, folder),
    sentences(trn(MR.plurals.files_on_this_phone_will_be_deleted_the, items.size, items.size, Format.size(items.sumOf { if (it.complete) it.stored.takeIf { s -> s > 0 } ?: it.size else it.done })), tr(MR.strings.this_show_will_no_longer_be_followed).takeIf { followed }),
    tr(MR.strings.delete), onConfirm = { onRemove(); onDismiss() }, onDismiss = onDismiss, destructive = true,
)

/** 下载前给手机留的空间 */
private const val RESERVE = 300L * 1024 * 1024
