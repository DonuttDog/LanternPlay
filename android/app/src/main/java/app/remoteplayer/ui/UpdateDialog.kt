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
import app.remoteplayer.i18n.*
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
            AppMessages.show(tr(MR.strings.youre_up_to_date, (st as UpdateState.UpToDate).version))
            Updater.dismiss()
        }
    }

    val reopens = if (SilentInstall.canReopen(ctx)) tr(MR.strings.app_will_close_for_a_few_seconds_after) else tr(MR.strings.app_will_close_to_install_the_new)

    when (val s = st) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text(tr(MR.strings.version_is_available, s.release.version)) },
            text = { Text(listOfNotNull(
                tr(MR.strings.you_have, s.current),
                if (s.release.patchSize > 0) tr(MR.strings.only_the_changed_parts_will_be, Format.size(s.release.patchSize), Format.size(s.release.size))
                else tr(MR.strings.the_package_will_be_downloaded_from_the, Format.size(s.release.size)),
                reopens.takeIf { Updater.silentInstall(ctx) },
            ).joinToString("\n")) },
            confirmButton = { TextButton(modifier = Modifier.tag("update-go"), onClick = { scope.launch { Updater.download(ctx, s.release) } }) { Text(if (Updater.silentInstall(ctx)) tr(MR.strings.update) else tr(MR.strings.download_and_install)) } },
            dismissButton = { TextButton(onClick = { Updater.dismiss() }) { Text(tr(MR.strings.later)) } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(tr(MR.strings.downloading, s.release.version)) },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(s.progress * 100).toInt()}%")
                    if (s.note.isNotEmpty()) Text(s.note)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { Updater.cancel() }) { Text(tr(MR.strings.cancel)) } },
        )
        is UpdateState.Installing -> AlertDialog(
            onDismissRequest = {},
            title = { Text(tr(MR.strings.installing, s.release.version)) },
            text = {
                Column {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(if (SilentInstall.canReopen(ctx)) tr(MR.strings.app_will_close_for_a_few_seconds_then) else tr(MR.strings.app_will_close_tap_its_icon_again_in_a))
                }
            },
            confirmButton = {},
        )
        is UpdateState.Ready -> if (s.waiting) AlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text(tr(MR.strings.new_version_downloaded)) },
            text = { Text(tr(MR.strings.something_is_playing_or_downloading_so)) },
            confirmButton = { TextButton(onClick = { Updater.dismiss() }) { Text(tr(MR.strings.ok)) } },
            dismissButton = { TextButton(modifier = Modifier.tag("update-now"), onClick = { Updater.proceed(ctx, s, forced = true) }) { Text(tr(MR.strings.update_now)) } },
        ) else {
            val allowed = remember(resumes) { Updater.canInstall(ctx) }
            AlertDialog(
                onDismissRequest = { Updater.dismiss() },
                title = { Text(tr(MR.strings.new_version_downloaded)) },
                text = {
                    Text(
                        if (allowed) tr(MR.strings.tap_install_then_follow_the_system)
                        else tr(MR.strings.allow_app_to_install_unknown_apps_first),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { if (Updater.canInstall(ctx)) Updater.proceed(ctx, s, forced = true) else { waitingPermission = true; Updater.openInstallPermission(ctx) } }) {
                        Text(if (allowed) tr(MR.strings.install) else tr(MR.strings.allow))
                    }
                },
                dismissButton = {
                    if (!allowed) TextButton(onClick = { Updater.install(ctx, s.file) }) { Text(tr(MR.strings.install)) }
                    else TextButton(onClick = { Updater.dismiss() }) { Text(tr(MR.strings.close)) }
                },
            )
        }
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { Updater.dismiss() },
            title = { Text(tr(MR.strings.update_failed)) },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { Updater.dismiss() }) { Text(tr(MR.strings.ok)) } },
        )
        else -> {}
    }
}
