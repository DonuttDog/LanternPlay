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
import app.remoteplayer.i18n.*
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
    lib.shareAll -> tr(MR.strings.shared_with_all_phones)
    else -> devices.count { it.id in lib.shareWith }.let { if (it == 0) tr(MR.strings.not_shared_with_phones) else trn(MR.plurals.shared_with_phones, it, it) }
}

@Composable
internal fun LibrariesPage(app: AppState, s: AdminState, onAdd: () -> Unit) {
    val priv by app.privacy.state.collectAsState()
    PageTitle(tr(MR.strings.libraries)) {
        Button(onAdd) { Icon(Icons.Rounded.CreateNewFolder, null); Spacer(Modifier.width(Dimens.xs)); Text(tr(MR.strings.add_folder)) }
    }
    Note(tr(MR.strings.the_pc_player_sees_all_libraries_phones))
    val shown = s.libraries.filterNot { priv.hidden(it.id, "") }
    SettingsGroup(null) {
        shown.forEach { lib ->
            val private = priv.isPrivateLibrary(lib.id)
            SettingsCard(
                iconOf(lib), lib.name,
                listOfNotNull(Format.counts(lib, books = true).ifEmpty { tr(MR.strings.empty) }, shareText(lib, s.devices), tr(MR.strings.internet_access).takeIf { lib.remote }, tr(MR.strings.private_).takeIf { private }).joinToString(" · "),
                onClick = { app.nav.open(Screen.Settings(SettingsPage.LIBRARIES, lib.id)) },
            )
        }
        if (shown.size < s.libraries.size && !priv.concealed) SettingsCard(Icons.Rounded.Lock, trn(MR.plurals.more_private_libraries, s.libraries.size - shown.size, s.libraries.size - shown.size), tr(MR.strings.shown_once_unlocked)) {
            QuietButton({ app.requireUnlock {} }) { Text(tr(MR.strings.unlock)) }
        }
        if (s.libraries.isEmpty()) SettingsCard(Icons.Rounded.FolderOpen, tr(MR.strings.no_libraries_yet), tr(MR.strings.add_folders_with_videos_music_pictures_2)) {
            Button(onAdd) { Text(tr(MR.strings.add_folder)) }
        }
    }
}

@Composable
internal fun LibraryPage(app: AppState, admin: AdminModel, s: AdminState, id: String, privacy: PrivacyToggle) {
    val lib = s.libraries.firstOrNull { it.id == id }
    if (lib == null) {
        PageTitle(tr(MR.strings.libraries))
        Note(tr(MR.strings.this_library_has_been_removed))
        return
    }
    val scope = rememberCoroutineScope()
    val priv by app.privacy.state.collectAsState()
    val private = priv.isPrivateLibrary(lib.id)
    var confirmRemove by remember { mutableStateOf(false) }
    PageTitle(lib.name, tr(MR.strings.libraries), onParent = app.nav::back)
    /** 新位置里对不上原来的文件：新位置和要问用户的话 */
    var confirmMove by remember { mutableStateOf<Pair<File, String>?>(null) }
    fun move(dir: File, force: Boolean) = admin.act {
        try {
            app.api.moveLibrary(lib.id, dir.absolutePath, force)
            app.privacy.moved(lib.id, dir.absolutePath)
            app.toast(tr(MR.strings.location_changed_scanning))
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
            fun save() { if (name.isBlank()) name = lib.name else if (name.trim() != lib.name) { admin.updateLibrary(lib, buildJsonObject { put("name", JsonPrimitive(name.trim())) }); app.toast(tr(MR.strings.name_saved)) } }
            val saveLater by rememberUpdatedState(::save)
            DisposableEffect(Unit) { onDispose { if (name.isNotBlank() && name.trim() != lib.name) saveLater() } }
            OutlinedTextField(
                name, { name = it },
                Modifier.widthIn(max = 360.dp).onFocusChanged { if (!it.isFocused) save() }
                    .onPreviewKeyEvent { if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { save(); true } else false },
                singleLine = true, label = { Text(tr(MR.strings.name_press_enter_to_save)) },
            )
            Text(lib.path, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Format.counts(lib, books = true).ifEmpty { tr(MR.strings.no_files_found_yet) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        QuietButton({ runCatching { java.awt.Desktop.getDesktop().open(File(lib.path)) }.onFailure { app.toast(tr(MR.strings.cant_open_this_folder)) } }) {
            Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(Dimens.xs)); Text(tr(MR.strings.open_folder))
        }
    }

    SettingsGroup(tr(MR.strings.this_pc)) {
        SwitchCard(
            Icons.Rounded.Lock, tr(MR.strings.make_private_2),
            tr(MR.strings.the_player_asks_for_a_pin_to_show_it),
            private,
        ) { on -> privacy.toggle(lib.id, lib.name, lib.path, on) }
    }

    SettingsGroup(tr(MR.strings.share_with_phones), tr(MR.strings.phones_only_see_libraries_shared_with)) {
        SwitchCard(Icons.Rounded.Devices, tr(MR.strings.all_phones), tr(MR.strings.including_phones_you_pair_later), lib.shareAll) { on -> admin.updateLibrary(lib, buildJsonObject { put("shareAll", JsonPrimitive(on)) }) }
        s.devices.forEach { d ->
            SwitchCard(Icons.Rounded.PhoneAndroid, d.name, lastSeenText(d) + if (lib.shareAll) " · " + tr(MR.strings.included_in_all_phones) else "", lib.shareAll || d.id in lib.shareWith, enabled = !lib.shareAll) { on ->
                val next = if (on) lib.shareWith + d.id else lib.shareWith - d.id
                admin.updateLibrary(lib, buildJsonObject { put("shareWith", JsonArray(next.distinct().map(::JsonPrimitive))) })
            }
        }
        if (s.devices.isEmpty()) SettingsCard(Icons.Rounded.PhoneAndroid, tr(MR.strings.no_paired_phones_yet), tr(MR.strings.open_app_on_the_phone_and_enter_pairing, s.pairCode))
        SwitchCard(Icons.Rounded.Public, tr(MR.strings.allow_internet_access), tr(MR.strings.phones_can_also_see_this_library_when), lib.remote) { on ->
            admin.updateLibrary(lib, buildJsonObject { put("remote", JsonPrimitive(on)) })
        }
    }

    SettingsGroup(tr(MR.strings.subfolders_only_visible_on_this_pc), tr(MR.strings.these_subfolders_never_show_up_on_any)) {
        lib.private.forEach { p ->
            SettingsCard(Icons.Rounded.FolderOff, p) {
                TextButton({ admin.updateLibrary(lib, buildJsonObject { put("private", JsonArray((lib.private - p).map(::JsonPrimitive))) }) }) { Text(tr(MR.strings.remove_2)) }
            }
        }
        SettingsCard(Icons.Rounded.CreateNewFolder, tr(MR.strings.choose_subfolder), null, onClick = {
            scope.launch {
                val dir = chooseFolder(File(lib.path)) ?: return@launch
                val rel = relativeTo(dir, File(lib.path))
                if (rel.isNullOrEmpty()) { app.toast(tr(MR.strings.choose_a_subfolder_inside, lib.name)); return@launch }
                admin.updateLibrary(lib, buildJsonObject { put("private", JsonArray((lib.private + rel).distinct().map(::JsonPrimitive))) })
            }
        })
    }

    SettingsGroup(null) {
        SettingsCard(Icons.Rounded.DriveFileMove, tr(MR.strings.change_location), tr(MR.strings.for_when_youve_changed_drives_or_moved), onClick = {
            scope.launch { chooseFolder(File(lib.path).parentFile)?.let { move(it, false) } }
        })
        SettingsCard(Icons.Rounded.Delete, tr(MR.strings.remove_this_library), tr(MR.strings.no_files_are_deleted_it_just_wont_be), danger = true, onClick = { confirmRemove = true })
    }
    confirmMove?.let { (dir, why) -> Confirm(tr(MR.strings.change_the_location_anyway), why, tr(MR.strings.change_anyway), { confirmMove = null }) { move(dir, true) } }
    if (confirmRemove) Confirm(
        tr(MR.strings.remove, lib.name), tr(MR.strings.no_files_are_deleted_but_this_librarys), tr(MR.strings.remove_2), { confirmRemove = false },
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
        title = { Text(tr(MR.strings.add_library)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(dir.absolutePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it }, Modifier.focusRequester(autoFocus()), singleLine = true, label = { Text(tr(MR.strings.name_2)) })
                Text(tr(MR.strings.all_videos_music_pictures_and_books), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(tr(MR.strings.new_libraries_arent_shared_with_phones), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ onAdd(name.trim().ifEmpty { dir.name }) }) { Text(tr(MR.strings.add)) } },
        dismissButton = { QuietText(onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

/** 系统风格的选择文件夹对话框 */
internal suspend fun chooseFolder(start: File?): File? = withContext(Dispatchers.Main) {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val fc = JFileChooser(start).apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = tr(MR.strings.choose_folder)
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
