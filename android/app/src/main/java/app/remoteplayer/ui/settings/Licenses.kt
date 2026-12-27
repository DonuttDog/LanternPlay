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
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val components = listOf(
    "AndroidX Media3、Jetpack Compose" to "Apache-2.0",
    "NextLib（FFmpeg 解码与解封装扩展）" to "GPL-3.0",
    "FFmpeg" to "LGPL-3.0 以上",
    "dav1d、Mbed TLS（随 FFmpeg）" to "BSD-2-Clause、Apache-2.0",
    "libass、FreeType、HarfBuzz、FriBidi、Fontconfig、Expat、libunibreak（字幕）" to "ISC、FTL、MIT、LGPL-2.1、zlib 等",
    "Legado、Legado with MD3（小说排版、章节规则、仿真翻页）" to "GPL-3.0",
    "OkHttp、Coil、kotlinx.serialization" to "Apache-2.0",
    "Reorderable、TinyPinyin、Commons Compress" to "Apache-2.0",
    "Tailscale（内置组网）" to "BSD-3-Clause",
    "jsoup" to "MIT",
    "jbsdiff" to "BSD-2-Clause",
    "ICU（小说编码识别）" to "Unicode-3.0",
    "交互参考：Next Player、Gramophone" to "GPL-3.0",
)

/** 安装包里的许可证全文：（显示的名字，在 assets 里的路径）。前一半由 app/build.gradle.kts 收进来，后一半是 NextLib 自己带的 */
internal fun licenseTexts(assets: AssetManager): List<Pair<String, String>> {
    fun files(path: String): List<String> = assets.list(path).orEmpty().toList().let { if (it.isEmpty()) listOf(path) else it.flatMap { n -> files("$path/$n") } }
    return files("licenses").map { it.substringAfterLast('/').removeSuffix(".txt") to it }.sortedByDescending { it.second.endsWith("/第三方声明.txt") } +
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
        title = { Text("开源组件") },
        text = {
            LazyColumn {
                items(components) { (n, l) -> ListItem(headlineContent = { Text(n) }, supportingContent = { Text(l) }, colors = clear) }
                item { Text("许可证全文", Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall) }
                items(texts) { t -> ListItem(headlineContent = { Text(t.first) }, modifier = Modifier.clickable { open = t }, colors = clear) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
    open?.let { (name, path) ->
        // 有的几十 KB，按行放进列表，打开不卡
        val lines by produceState(emptyList<String>(), path) { value = withContext(Dispatchers.IO) { assets.open(path).bufferedReader().readLines() } }
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(name) },
            text = { SelectionContainer { LazyColumn { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } } } },
            confirmButton = { TextButton(onClick = { open = null }) { Text("返回") } },
        )
    }
}
