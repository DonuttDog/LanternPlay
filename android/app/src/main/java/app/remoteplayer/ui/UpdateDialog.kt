package app.remoteplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.remoteplayer.update.SilentInstall
import app.remoteplayer.update.UpdateState
import app.remoteplayer.update.Updater
import app.remoteplayer.util.Format
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.tag
import kotlinx.coroutines.launch

/** 放在界面最外层：根据 [Updater.state] 弹出更新提示、下载进度、安装按钮。 */
@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by Updater.state.collectAsState()
    // 从系统设置（开启「安装未知应用」）返回时刷新；如果权限已开、安装包已下好，直接拉起安装
    var resumes by remember { mutableIntStateOf(0) }
    var waitingPermission by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumes++
        val s = Updater.state.value
        if (waitingPermission && s is UpdateState.Ready && Updater.canInstall(ctx)) {
            waitingPermission = false
            Updater.proceed(ctx, s)
        }
        onPauseOrDispose {}
    }

    LaunchedEffect(st) {
        if (st is UpdateState.UpToDate) {
            AppMessages.show("已是最新版本 ${(st as UpdateState.UpToDate).version}")
            Updater.dismiss()
        }
    }

    val reopens = if (SilentInstall.canReopen(ctx)) "下好后留灯会关掉几秒，换上新版再自己打开。" else "下好后留灯会关掉换上新版，过几秒再点图标打开。"

    when (val s = st) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text("发现新版本 ${s.release.version}") },
            text = { Text("当前版本 ${s.current}。\n${if (s.release.patchSize > 0) "只下载变化的部分（${Format.size(s.release.patchSize)}，完整安装包 ${Format.size(s.release.size)}）" else "安装包从电脑下载（${Format.size(s.release.size)}）"}，更新后数据和配对都会保留。${if (Updater.silentInstall(ctx)) "\n$reopens" else ""}") },
            confirmButton = { TextButton(modifier = Modifier.tag("update-go"), onClick = { scope.launch { Updater.download(ctx, s.release) } }) { Text(if (Updater.silentInstall(ctx)) "更新" else "下载并安装") } },
            dismissButton = { TextButton(onClick = { Updater.dismiss() }) { Text("以后再说") } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("正在下载 ${s.release.version}") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(s.progress * 100).toInt()}%")
                    if (s.note.isNotEmpty()) Text(s.note)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { Updater.cancel() }) { Text("取消") } },
        )
        is UpdateState.Installing -> AlertDialog(
            onDismissRequest = {},
            title = { Text("正在换上 ${s.release.version}") },
            text = {
                Column {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(if (SilentInstall.canReopen(ctx)) "留灯会关掉几秒，再自己打开。" else "留灯会关掉，过几秒再点图标打开。")
                }
            },
            confirmButton = {},
        )
        is UpdateState.Ready -> if (s.waiting) AlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text("新版本已下载") },
            text = { Text("正在播放或下载，先不打断。停下来并离开留灯几分钟后，会自己换上新版。") },
            confirmButton = { TextButton(onClick = { Updater.dismiss() }) { Text("好") } },
            dismissButton = { TextButton(modifier = Modifier.tag("update-now"), onClick = { Updater.proceed(ctx, s, forced = true) }) { Text("现在更新") } },
        ) else {
            val allowed = remember(resumes) { Updater.canInstall(ctx) }
            AlertDialog(
                onDismissRequest = { Updater.dismiss() },
                title = { Text("新版本已下载") },
                text = {
                    Text(
                        if (allowed) "点「安装」后按系统提示完成更新。"
                        else "需要先允许留灯「安装未知应用」：点「去开启」，打开开关后返回这里再点「安装」。",
                    )
                },
                confirmButton = {
                    TextButton(onClick = { if (Updater.canInstall(ctx)) Updater.proceed(ctx, s, forced = true) else { waitingPermission = true; Updater.openInstallPermission(ctx) } }) {
                        Text(if (allowed) "安装" else "去开启")
                    }
                },
                dismissButton = {
                    if (!allowed) TextButton(onClick = { Updater.install(ctx, s.file) }) { Text("安装") }
                    else TextButton(onClick = { Updater.dismiss() }) { Text("关闭") }
                },
            )
        }
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text("更新失败") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { Updater.dismiss() }) { Text("好") } },
        )
        else -> {}
    }
}
