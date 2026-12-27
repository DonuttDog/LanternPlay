package app.remoteplayer.ui.components

import app.remoteplayer.download.DlWait
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
            if (remote != null && item.outdatedBy(remote)) Icon(Icons.Rounded.Update, "电脑上的文件有更新", m, tint = MaterialTheme.colorScheme.tertiary)
            else Icon(Icons.Rounded.DownloadDone, "已下载到手机", m.tag("download-done"), tint = MaterialTheme.colorScheme.primary)
        DlState.QUEUED, DlState.RUNNING -> {
            val live by App.get().downloads.live.collectAsState()
            val done = live[item.key] ?: item.done
            if (item.size > 0 && done > 0) CircularProgressIndicator({ (done.toFloat() / item.size).coerceIn(0f, 1f) }, m, strokeWidth = 2.dp)
            else CircularProgressIndicator(m, strokeWidth = 2.dp)
        }
        DlState.PAUSED -> Icon(Icons.Rounded.PauseCircle, "下载已暂停", m, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        DlState.FAILED -> Icon(Icons.Rounded.ErrorOutline, "下载失败", m, tint = MaterialTheme.colorScheme.error)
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
            error = Errors.friendly(e, "列不出文件：${e.message}")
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
                AppMessages.show("追剧中：手机上会一直备好接下来的 $count 集")
            }
            following != null && !follow -> {
                app.following.unfollow(root, path)
                AppMessages.show("不追了：已下载的留着")
            }
            else -> {
                val n = d.enqueue(root, xs)
                AppMessages.show(if (n > 0) "已加入下载：$n 个文件" else "都已经下载过了")
            }
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("下载到手机") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(if (path.isEmpty()) root.title else Format.nameOf(path), style = MaterialTheme.typography.titleSmall)
                if (subCount == null || subCount > 0) Row(
                    Modifier.fillMaxWidth().clickable { touched = true; recursive = !recursive }, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(recursive, { touched = true; recursive = it })
                    Text(if (subCount != null) "连同子文件夹（$subCount 个，含更深的）" else "连同子文件夹")
                }
                if (followable) {
                    Row(Modifier.fillMaxWidth().clickable { follow = !follow }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(follow, { follow = it })
                        Text("追剧：只备好接下来要看的几集")
                    }
                    if (follow) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                            FollowRules.COUNTS.forEach { n -> FilterChip(count == n, { count = n }, { Text("$n 集") }) }
                        }
                        Text(
                            (if (!showGuess) "" else guess?.let { (p, done) -> "最近看到「${Format.videoTitle(Format.stripExt(Format.nameOf(p)))}」" + (if (done) "（看完了）" else "") + "。" } ?: "还没看过这里的，从第一集开始。") +
                                "看过去的自动删（自己点下载的不删），电脑上出了新的一集会自动下。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    files == null -> {
                        Text("正在统计…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    followPlan != null && followPlan.isEmpty() -> Text("接下来的几集都已经在手机上了")
                    todo.isNullOrEmpty() -> Text(if (files!!.isEmpty()) "这一层没有文件" + (if (!recursive && subCount != 0) "，可以勾选「连同子文件夹」" else "") else "都已经下载过了")
                    else -> {
                        Text(
                            if (followPlan != null) "先下 ${todo.size} 集：${Format.videoTitle(todo.first().title)}" + (if (todo.size > 1) " – ${Format.videoTitle(todo.last().title)}" else "") + " · ${Format.size(need)}"
                            else "${todo.size} 个文件 · ${Format.size(need)}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            "手机剩余 ${Format.size(free)}" + if (!enough) "，空间不够" else "",
                            color = if (enough) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Text(
                    "字幕、歌词、缩略图和封面会一起下载。下完后没网、电脑关机也能看。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (private) Text("这是私密库：下载的内容锁上时不显示，也不会出现在通知里。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (block == DlWait.WIFI || followable && follow && d.meteredByOverride()) Text(
                    "现在用的不是 Wi-Fi：会等连上 Wi-Fi 再下载。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
            }
        },
        confirmButton = {
            when {
                followable && follow -> TextButton(onClick = { start(false) }, enabled = files != null && enough) { Text(if (following == null) "开始追剧" else "保存") }
                following != null && !follow -> TextButton(onClick = { start(false) }) { Text("不追了") }
                else -> TextButton(modifier = Modifier.tag("download-go"), onClick = { start(false) }, enabled = !todo.isNullOrEmpty() && enough) { Text("下载") }
            }
        },
        dismissButton = {
            Row {
                // 追剧自动下的总是等 Wi-Fi，不提供「用流量下载」
                if (block == DlWait.WIFI && !(followable && follow)) TextButton(onClick = { start(true) }, enabled = !todo.isNullOrEmpty() && enough) { Text("用流量下载") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

/** 删一整个文件夹的下载前问一下：要重新下很久 */
@Composable
fun RemoveDownloadsDialog(folder: String, items: Collection<DlItem>, followed: Boolean, onDismiss: () -> Unit, onRemove: () -> Unit) = ConfirmDialog(
    "删除「$folder」的下载？",
    "手机上的 ${items.size} 个文件会删掉（${Format.size(items.sumOf { if (it.complete) it.stored.takeIf { s -> s > 0 } ?: it.size else it.done })}），电脑上的不受影响。" + if (followed) "这部剧也不再追。" else "",
    "删除", onConfirm = { onRemove(); onDismiss() }, onDismiss = onDismiss, destructive = true,
)

/** 下载前给手机留的空间 */
private const val RESERVE = 300L * 1024 * 1024
