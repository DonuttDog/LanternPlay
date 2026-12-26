package app.remoteplayer.desktop.ui.settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.net.AdminDevice
import app.remoteplayer.desktop.net.AdminLibrary
import app.remoteplayer.desktop.net.AdminState
import app.remoteplayer.desktop.net.ApiException
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.Screen
import app.remoteplayer.desktop.ui.SettingsPage
import app.remoteplayer.desktop.ui.components.AppDialog
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.autoFocus
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.iconOf
import app.remoteplayer.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager

// 设置 → 媒体库：库列表、单个库的共享和私密设置、添加库

internal fun shareText(lib: AdminLibrary, devices: List<AdminDevice>): String = when {
    lib.shareAll -> "共享给所有手机"
    else -> devices.count { it.id in lib.shareWith }.let { if (it == 0) "不共享给手机" else "共享给 $it 台手机" }
}

@Composable
internal fun LibrariesPage(app: AppState, s: AdminState, onAdd: () -> Unit) {
    val priv by app.privacy.state.collectAsState()
    PageTitle("媒体库") {
        Button(onAdd) { Icon(Icons.Rounded.CreateNewFolder, null); Spacer(Modifier.width(Dimens.xs)); Text("添加文件夹") }
    }
    Note("电脑播放器能看到所有库；手机只能看到共享给它的库。新添加的库默认不共享。也可以把文件夹直接拖进窗口来添加。")
    val shown = s.libraries.filterNot { priv.hidden(it.id, "") }
    SettingsGroup(null) {
        shown.forEach { lib ->
            val private = priv.isPrivateLibrary(lib.id)
            SettingsCard(
                iconOf(lib), lib.name,
                listOfNotNull(Format.counts(lib, books = true).ifEmpty { "空的" }, shareText(lib, s.devices), "可以在外网访问".takeIf { lib.remote }, "私密".takeIf { private }).joinToString(" · "),
                onClick = { app.nav.open(Screen.Settings(SettingsPage.LIBRARIES, lib.id)) },
            )
        }
        if (shown.size < s.libraries.size && !priv.concealed) SettingsCard(Icons.Rounded.Lock, "还有 ${s.libraries.size - shown.size} 个私密媒体库", "解锁后显示") {
            QuietButton({ app.requireUnlock {} }) { Text("解锁") }
        }
        if (s.libraries.isEmpty()) SettingsCard(Icons.Rounded.FolderOpen, "还没有媒体库", "把放视频、音乐、图片或小说的文件夹加进来，就能在播放器和手机上看") {
            Button(onAdd) { Text("添加文件夹") }
        }
    }
}

@Composable
internal fun LibraryPage(app: AppState, admin: AdminModel, s: AdminState, id: String, privacy: PrivacyToggle) {
    val lib = s.libraries.firstOrNull { it.id == id }
    if (lib == null) {
        PageTitle("媒体库")
        Note("这个媒体库已经移除了")
        return
    }
    val scope = rememberCoroutineScope()
    val priv by app.privacy.state.collectAsState()
    val private = priv.isPrivateLibrary(lib.id)
    var confirmRemove by remember { mutableStateOf(false) }
    PageTitle(lib.name, "媒体库", onParent = app.nav::back)
    /** 新位置里对不上原来的文件：新位置和要问用户的话 */
    var confirmMove by remember { mutableStateOf<Pair<File, String>?>(null) }
    fun move(dir: File, force: Boolean) = admin.act {
        try {
            app.api.moveLibrary(lib.id, dir.absolutePath, force)
            app.privacy.moved(lib.id, dir.absolutePath)
            app.toast("位置已更改，正在扫描")
        } catch (e: ApiException) {
            if (e.code == 409 && !force) confirmMove = dir to e.message.orEmpty() else throw e
        }
    }

    // 名称和位置
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(Dimens.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(iconOf(lib), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(Dimens.lg))
        Column(Modifier.weight(1f)) {
            var name by remember(lib.id, lib.name) { mutableStateOf(lib.name) }
            fun save() { if (name.isBlank()) name = lib.name else if (name.trim() != lib.name) { admin.updateLibrary(lib, buildJsonObject { put("name", JsonPrimitive(name.trim())) }); app.toast("名称已保存") } }
            val saveLater by rememberUpdatedState(::save)
            DisposableEffect(Unit) { onDispose { if (name.isNotBlank() && name.trim() != lib.name) saveLater() } }
            OutlinedTextField(
                name, { name = it },
                Modifier.widthIn(max = 360.dp).onFocusChanged { if (!it.isFocused) save() }
                    .onPreviewKeyEvent { if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { save(); true } else false },
                singleLine = true, label = { Text("名称（按回车保存）") },
            )
            Text(lib.path, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Format.counts(lib, books = true).ifEmpty { "还没有扫描到文件" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        QuietButton({ runCatching { java.awt.Desktop.getDesktop().open(File(lib.path)) }.onFailure { app.toast("打不开这个文件夹") } }) {
            Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(Dimens.xs)); Text("打开文件夹")
        }
    }

    SettingsGroup("这台电脑") {
        SwitchCard(
            Icons.Rounded.Lock, "设为私密",
            "播放器里要输入密码才看得到，首页和最近列表不显示。不影响共享：手机上是否私密由手机自己设。",
            private,
        ) { on -> privacy.toggle(lib.id, lib.name, lib.path, on) }
    }

    SettingsGroup("共享给手机", "手机上只看得到共享给它的库") {
        SwitchCard(Icons.Rounded.Devices, "所有手机", "包括以后新配对的手机", lib.shareAll) { on -> admin.updateLibrary(lib, buildJsonObject { put("shareAll", JsonPrimitive(on)) }) }
        s.devices.forEach { d ->
            SwitchCard(Icons.Rounded.PhoneAndroid, d.name, lastSeenText(d) + if (lib.shareAll) " · 已包含在「所有手机」里" else "", lib.shareAll || d.id in lib.shareWith, enabled = !lib.shareAll) { on ->
                val next = if (on) lib.shareWith + d.id else lib.shareWith - d.id
                admin.updateLibrary(lib, buildJsonObject { put("shareWith", JsonArray(next.distinct().map(::JsonPrimitive))) })
            }
        }
        if (s.devices.isEmpty()) SettingsCard(Icons.Rounded.PhoneAndroid, "还没有配对的手机", "在手机上打开留灯，输入配对码 ${s.pairCode}")
        SwitchCard(Icons.Rounded.Public, "允许在外网访问", "手机不在家里的网络时（内置组网或公网地址）也能看这个库", lib.remote) { on ->
            admin.updateLibrary(lib, buildJsonObject { put("remote", JsonPrimitive(on)) })
        }
    }

    SettingsGroup("只在这台电脑可见的子文件夹", "这些子文件夹不会出现在任何手机上") {
        lib.private.forEach { p ->
            SettingsCard(Icons.Rounded.FolderOff, p) {
                TextButton({ admin.updateLibrary(lib, buildJsonObject { put("private", JsonArray((lib.private - p).map(::JsonPrimitive))) }) }) { Text("移除") }
            }
        }
        SettingsCard(Icons.Rounded.CreateNewFolder, "选择子文件夹…", null, onClick = {
            scope.launch {
                val dir = chooseFolder(File(lib.path)) ?: return@launch
                val rel = relativeTo(dir, File(lib.path))
                if (rel.isNullOrEmpty()) { app.toast("请选择「${lib.name}」里面的子文件夹"); return@launch }
                admin.updateLibrary(lib, buildJsonObject { put("private", JsonArray((lib.private + rel).distinct().map(::JsonPrimitive))) })
            }
        })
    }

    SettingsGroup(null) {
        SettingsCard(Icons.Rounded.DriveFileMove, "更改位置…", "换了硬盘或移动了文件夹时用。共享设置、播放进度和收藏都会保留", onClick = {
            scope.launch { chooseFolder(File(lib.path).parentFile)?.let { move(it, false) } }
        })
        SettingsCard(Icons.Rounded.Delete, "移除这个媒体库", "不会删除任何文件，只是不再列出", danger = true, onClick = { confirmRemove = true })
    }
    confirmMove?.let { (dir, why) -> Confirm("仍然更改位置？", why, "仍然更改", { confirmMove = null }) { move(dir, true) } }
    if (confirmRemove) Confirm(
        "移除「${lib.name}」？", "不会删除任何文件。但这个库的播放进度、最近播放会失效，以后重新添加同一个文件夹也找不回来。只是换了位置的话，请用「更改位置」。", "移除", { confirmRemove = false },
    ) {
        admin.act { app.api.removeLibrary(lib.id); app.privateActions.removeLibrary(lib.id) }
        app.nav.back()
    }
}

@Composable
internal fun AddLibraryDialog(dir: File, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by remember { mutableStateOf(dir.name) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加媒体库") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(dir.absolutePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it }, Modifier.focusRequester(autoFocus()), singleLine = true, label = { Text("名称") })
                Text("里面的视频、音乐、图片和小说都会列出来。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("添加后默认不共享给手机，可以在它的设置里勾选。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ onAdd(name.trim().ifEmpty { dir.name }) }) { Text("添加") } },
        dismissButton = { QuietText(onDismiss) { Text("取消") } },
    )
}

/** 系统风格的选择文件夹对话框 */
internal suspend fun chooseFolder(start: File?): File? = withContext(Dispatchers.Main) {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val fc = JFileChooser(start).apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "选择文件夹"
        isAcceptAllFileFilterUsed = false
    }
    if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) fc.selectedFile else null
}

/** dir 相对 root 的路径（/ 分隔）；不在 root 里面返回 null */
internal fun relativeTo(dir: File, root: File): String? {
    val d = dir.canonicalFile.toPath()
    val r = root.canonicalFile.toPath()
    if (!d.startsWith(r)) return null
    return r.relativize(d).toString().replace('\\', '/')
}
