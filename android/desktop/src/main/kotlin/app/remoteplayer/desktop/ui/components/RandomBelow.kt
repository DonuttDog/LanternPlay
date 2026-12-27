package app.remoteplayer.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.i18n.*
import app.remoteplayer.util.RandomPick
import app.remoteplayer.util.RandomPlay
import app.remoteplayer.util.RandomWay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 「连同子文件夹」的两个随机按钮，规则见 [RandomPick]，和手机一样。有好几类时点了先问放哪一类 */
@Composable
fun RandomBelow(app: AppState, root: Root, path: String, title: String, l: Listing) {
    val types = l.below?.types.orEmpty()
    if (types.isEmpty()) return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun go(type: MediaType, way: RandomWay) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val r = RandomPlay.pick(
                    root, path, title, type, way, app.api.below(root, path) { app.folders.byName(root, it).items },
                    RandomPlay.Records(app.store.history),
                )
                if (r == null) { app.toast(tr(MR.strings.nothing_left_in_the_subfolders_try, type.title)); return@launch }
                val opened = if (type == MediaType.IMAGE) app.showImages(root, r.files, r.files.indexOf(r.start)) else app.play(root, r.files, r.start, r.title, shuffle = r.start == null)
                if (opened) r.note?.let(app::toast) // 提示里有名字：挑的时候锁上了就不弹
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                app.toast(e.message ?: tr(MR.strings.couldnt_read_the_subfolders))
            } finally { busy = false }
        }
    }
    Row(Modifier.fillMaxWidth().padding(bottom = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(MR.strings.with_subfolders), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // 里面就是一部剧的几季时，没有别的系列可挑
        if (!RandomPick.single(l.folders.map { it.name }, l.items.any { it.playable })) WayButton(Icons.Rounded.Casino, tr(MR.strings.random_series), types) { go(it, RandomWay.SERIES) }
        WayButton(Icons.Rounded.Shuffle, if (types == listOf(MediaType.IMAGE)) tr(MR.strings.random_one) else tr(MR.strings.shuffle_all), types) { go(it, RandomWay.ALL) }
    }
}

@Composable
private fun WayButton(icon: ImageVector, text: String, types: List<MediaType>, onPick: (MediaType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        QuietButton({ if (types.size == 1) onPick(types[0]) else open = true }) { IconLabel(icon, text) }
        DropdownMenu(open, { open = false }) { types.forEach { t -> DropdownMenuItem({ Text(t.title) }, { open = false; onPick(t) }) } }
    }
}
