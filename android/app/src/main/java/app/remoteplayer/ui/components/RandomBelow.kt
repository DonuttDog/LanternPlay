package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Errors
import app.remoteplayer.util.RandomPick
import app.remoteplayer.util.RandomPlay
import app.remoteplayer.util.RandomWay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 「连同子文件夹」的两个随机按钮，规则见 [RandomPick]。子文件夹里没有能放的就不出现；
 * 有好几类时点了先问放哪一类。[saved] 时只从下载到手机上的里挑。挑好后由 [onOpen] 打开
 */
@Composable
fun RandomBelow(root: Root, path: String, title: String, l: Listing, saved: Boolean, onOpen: (RandomPlay.Result) -> Unit) {
    val types = l.below?.types.orEmpty()
    if (types.isEmpty()) return
    val app = App.get()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun go(type: MediaType, way: RandomWay) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val r = RandomPlay.pick(
                    root, path, title, type, way, app.repo.below(root, path, saved),
                    RandomPlay.Records(app.store.history),
                )
                if (r == null) AppMessages.show(tr(MR.strings.nothing_left_in_the_subfolders_pull, type.title)) else { onOpen(r); r.note?.let(AppMessages::show) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppMessages.show(Errors.friendly(e, e.message ?: tr(MR.strings.couldnt_read_the_subfolders)))
            } finally { busy = false }
        }
    }
    Column(Modifier.padding(horizontal = Dimens.lg).padding(top = Dimens.sm)) {
        Text(tr(MR.strings.with_subfolders), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.widthIn(max = 480.dp - Dimens.lg * 2).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
            // 里面就是一部剧的几季时，没有别的系列可挑
            if (!RandomPick.single(l.folders.map { it.name }, l.items.any { it.playable })) {
                WayButton(Icons.Rounded.Casino, tr(MR.strings.random_series), types, Modifier.weight(1f).tag("random-series")) { go(it, RandomWay.SERIES) }
            }
            WayButton(Icons.Rounded.Shuffle, if (types == listOf(MediaType.IMAGE)) tr(MR.strings.random_one) else tr(MR.strings.shuffle_all), types, Modifier.weight(1f).tag("random-all")) { go(it, RandomWay.ALL) }
        }
    }
}

@Composable
private fun WayButton(icon: ImageVector, text: String, types: List<MediaType>, modifier: Modifier, onPick: (MediaType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        QuietButton({ if (types.size == 1) onPick(types[0]) else open = true }, Modifier.fillMaxWidth()) {
            Icon(icon, null, Modifier.padding(end = 6.dp).size(Dimens.iconMd)); Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            types.forEach { t -> DropdownMenuItem({ Text(t.title) }, { open = false; onPick(t) }) }
        }
    }
}
