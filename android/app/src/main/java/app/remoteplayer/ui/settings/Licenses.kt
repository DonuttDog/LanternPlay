package app.remoteplayer.ui.settings

import android.content.res.AssetManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val components get() = listOf(
    tr(MR.strings.androidx_media3_jetpack_compose) to "Apache-2.0",
    tr(MR.strings.nextlib_ffmpeg_decoders_and_demuxers) to "GPL-3.0",
    "FFmpeg" to tr(MR.strings.lgpl_3_0_or_later),
    tr(MR.strings.dav1d_mbed_tls_with_ffmpeg) to tr(MR.strings.bsd_2_clause_apache_2_0),
    tr(MR.strings.libass_freetype_harfbuzz_fribidi) to tr(MR.strings.isc_ftl_mit_lgpl_2_1_zlib_and_others),
    tr(MR.strings.legado_legado_with_md3_book_layout) to "GPL-3.0",
    tr(MR.strings.okhttp_coil_kotlinx_serialization) to "Apache-2.0",
    tr(MR.strings.reorderable_tinypinyin_commons_compress) to "Apache-2.0",
    tr(MR.strings.tailscale_built_in_network) to "BSD-3-Clause",
    "jsoup" to "MIT",
    "jbsdiff" to "BSD-2-Clause",
    tr(MR.strings.icu_book_encoding_detection) to "Unicode-3.0",
    tr(MR.strings.interaction_ideas_next_player) to "GPL-3.0",
)

/** 安装包里的许可证全文：（显示的名字，在 assets 里的路径）。前一半由 app/build.gradle.kts 收进来，后一半是 NextLib 自己带的 */
internal fun licenseTexts(assets: AssetManager): List<Pair<String, String>> {
    fun files(path: String): List<String> = assets.list(path).orEmpty().toList().let { if (it.isEmpty()) listOf(path) else it.flatMap { n -> files("$path/$n") } }
    return files("licenses").map { it.substringAfterLast('/').removeSuffix(".txt") to it }.sortedByDescending { it.second.endsWith("/第三方声明.txt") } + // 不翻：文件名
        files("native-dependencies").filter { '/' in it }.map { it.split('/')[1] to it }
}

/** 开源组件：先是用到的库，下面是许可证全文，点开看 */
@Composable
internal fun LicensesDialog(onDismiss: () -> Unit) {
    val assets = LocalContext.current.assets
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }
    val texts by produceState(emptyList<Pair<String, String>>()) { value = withContext(Dispatchers.IO) { licenseTexts(assets) } }
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(MR.strings.open_source_components)) },
        text = {
            LazyColumn {
                items(components) { (n, l) -> ListItem(headlineContent = { Text(n) }, supportingContent = { Text(l) }, colors = clear) }
                item { Text(tr(MR.strings.license_texts), Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall) }
                items(texts) { t -> ListItem(headlineContent = { Text(t.first) }, modifier = Modifier.clickable { open = t }, colors = clear) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.close)) } },
    )
    open?.let { (name, path) ->
        // 有的几十 KB，按行放进列表，打开不卡
        val lines by produceState(emptyList<String>(), path) { value = withContext(Dispatchers.IO) { assets.open(path).bufferedReader().readLines() } }
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(name) },
            text = { SelectionContainer { LazyColumn { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } } } },
            confirmButton = { TextButton(onClick = { open = null }) { Text(tr(MR.strings.back)) } },
        )
    }
}
