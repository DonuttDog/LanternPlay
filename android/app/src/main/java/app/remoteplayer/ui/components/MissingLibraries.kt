package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.semantics.Role
import app.remoteplayer.App
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages

/** 打开页面时清掉电脑上已经移除的私密库，返回分不清是移除了还是暂时看不到的 */
@Composable
internal fun missingLibraries(): List<String> {
    var ids by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) { ids = App.get().refreshLibraries() }
    val priv = privateNow()
    return ids.filter(priv::isPrivateLibrary)
}

/** 分不清的由用户挑着清。默认都不选：清错了，本该私密的库会露出来 */
@Composable
internal fun MissingLibrariesDialog(ids: List<String>, onDismiss: () -> Unit) {
    val app = App.get()
    val downloads by app.downloads.items.collectAsState()
    val recents = app.privateStore.data.collectAsState().value.recents
    val favorites = app.store.data.collectAsState().value.history.favorites
    var picked by remember { mutableStateOf(emptySet<String>()) }
    val kept = remember(ids, downloads) { ids.filter(app.downloads::keeps).toSet() }
    val chosen = picked.filter { it in ids && it !in kept }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(MR.strings.clean_up_missing_libraries)) },
        text = {
            ShieldScreen() // 列着看过什么
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr(MR.strings.missing_libraries_may_only_be_unshared))
                Text(tr(MR.strings.cleaning_up_deletes_its_history), Modifier.padding(vertical = Dimens.sm))
                ids.forEach { id ->
                    val title = Root.of(id).title
                    // 名字多半已经不知道了，靠看过、收藏过什么来认
                    val hint = recents.firstOrNull { it.root == id }?.name ?: favorites.lastOrNull { it.root == id }?.name
                    Row(
                        Modifier.fillMaxWidth().toggleable(id in chosen, enabled = id !in kept, role = Role.Checkbox) { picked = if (it) picked + id else picked - id }
                            .padding(vertical = Dimens.sm).tag("missing-$id"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(id in chosen, null, Modifier.padding(end = Dimens.sm), enabled = id !in kept)
                        Column {
                            Text(if (title == id) tr(MR.strings.unnamed_library, id) else title)
                            val note = if (id in kept) tr(MR.strings.still_has_downloads_on_this_phone) else hint?.let { tr(MR.strings.has_this_file, it) }
                            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), modifier = Modifier.tag("missing-clean"), onClick = {
                chosen.forEach(app.privateActions::removeLibrary)
                AppMessages.show(tr(MR.strings.cleaned_up)); onDismiss()
            }) { Text(tr(MR.strings.clean_up)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}
