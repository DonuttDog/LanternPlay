package app.remoteplayer.ui.settings

import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.privateNow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import app.remoteplayer.util.Format
import app.remoteplayer.ui.components.SwitchRow
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.util.BuildConfigInfo
import app.remoteplayer.Routes
import app.remoteplayer.Routes.SettingsPage
import app.remoteplayer.storage.ThemeMode
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.NavRow
import androidx.compose.material.icons.rounded.Public
import app.remoteplayer.ui.components.OptionDialog
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.update.Updater
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.DownloadForOffline

private val licenses = listOf(
    "AndroidX Media3、Jetpack Compose" to "Apache-2.0",
    "NextLib（FFmpeg 解码与解封装扩展）" to "GPL-3.0",
    "FFmpeg" to "LGPL / GPL",
    "Legado、Legado with MD3（小说排版、章节规则、仿真翻页）" to "GPL-3.0",
    "OkHttp、Coil、kotlinx.serialization" to "Apache-2.0",
    "Reorderable、TinyPinyin、Commons Compress" to "Apache-2.0",
    "Tailscale（内置组网）" to "BSD-3-Clause",
    "jsoup" to "MIT",
    "jbsdiff" to "BSD-2-Clause",
    "ICU（小说编码识别）" to "Unicode-3.0",
    "交互参考：Next Player、Gramophone" to "GPL-3.0",
)

/** 设置的各个页面：主页只放常用项和分类入口，细项进子菜单 */
@Composable
fun SettingsScreen(nav: NavHostController, page: String, onUnpaired: () -> Unit, onConnect: () -> Unit = {}) {
    val back = { nav.popBackStack(); Unit }
    val open = { p: String -> if (p == Routes.DOWNLOADS) nav.navigate(Routes.DOWNLOADS) else nav.navigate(Routes.settings(p)) }
    when (page) {
        SettingsPage.VIDEO -> VideoSettings(back, open)
        SettingsPage.LYRICS -> LyricSettings(back, open)
        SettingsPage.DESKTOP -> DesktopLyricsSettings(back)
        SettingsPage.SUBTITLE -> SubtitleSettings(back)
        SettingsPage.REMOTE -> RemoteSettings(back, open)
        SettingsPage.TAILNET -> TailnetSettings(back)
        SettingsPage.PRIVACY -> PrivacySettings(back)
        else -> MainSettings(back, open, onUnpaired, onConnect)
    }
}

/** 子页面通用骨架：顶栏 + 居中限宽的滚动列 */
@Composable
internal fun SettingsPageScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = { AppTopBar(title, onBack = onBack) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Dimens.xl),
                content = content,
            )
        }
    }
}

@Composable
private fun MainSettings(onBack: () -> Unit, open: (String) -> Unit, onUnpaired: () -> Unit, onConnect: () -> Unit) {
    val app = App.get()
    val st = app.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val url by st.serverUrl.state.collectAsState()
    val name by st.serverName.state.collectAsState()
    val theme by st.themeMode.state.collectAsState()
    val desk by st.desktopLyrics.state.collectAsState()
    val bar by st.statusBarLyrics.state.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }

    SettingsPageScaffold("设置", onBack) {
        SettingsGroup("电脑") {
            if (st.isPaired) {
                val link by app.api.connection.link.collectAsState()
                SettingRow(Icons.Rounded.Computer, name.ifEmpty { "未命名" }, url.substringAfter("://")) { dialog = "address" }
                NavRow(
                    Icons.Rounded.Public, "远程访问",
                    link?.let { "当前：" + it.route.title } ?: "离开家也能连回电脑",
                ) { open(SettingsPage.REMOTE) }
                SettingRow(Icons.AutoMirrored.Rounded.Logout, "断开并重新配对", titleColor = MaterialTheme.colorScheme.error) { dialog = "unpair" }
            } else {
                NavRow(Icons.Rounded.Computer, "连接电脑", "播放电脑共享的文件夹（电脑上要运行留灯）", onConnect)
            }
        }

        if (app.settings.isPaired) {
            SettingsGroup("下载") {
                val dls by app.downloads.items.collectAsState()
                // 锁着时私密库的下载不算进来
                val priv = privateNow()
                val done = dls.values.filter { it.complete && !priv.hidden(it.root, it.path) }
                NavRow(
                    Icons.Rounded.DownloadForOffline, "已下载到手机",
                    if (done.isEmpty()) "出门前把视频、歌曲、漫画下到手机上，没网也能看" else "${done.size} 个文件 · ${Format.size(done.sumOf { it.stored.takeIf { s -> s > 0 } ?: it.size })}",
                ) { open(Routes.DOWNLOADS) }
            }
        }

        SettingsGroup("隐私") {
            val priv = privateNow()
            NavRow(
                Icons.Rounded.Lock, "隐私与播放记录",
                if (priv.hasPin && priv.count > 0 && !priv.concealed) "${priv.count} 个私密库 · 清除记录" else "私密媒体库、播放记录",
            ) { open(SettingsPage.PRIVACY) }
        }

        SettingsGroup("外观") {
            val reduce by st.reduceMotion.state.collectAsState()
            SettingRow(Icons.Rounded.DarkMode, "深色、浅色", theme.title) { dialog = "theme" }
            SwitchRow(Icons.Rounded.Animation, "减少动画", "换页、换歌都直接切换", reduce) { st.reduceMotion.set(it) }
        }

        SettingsGroup("播放") {
            NavRow(Icons.Rounded.OndemandVideo, "视频播放", "断点续播、字幕、倍速和快进") { open(SettingsPage.VIDEO) }
            NavRow(
                Icons.Rounded.Lyrics, "歌词",
                listOfNotNull("桌面歌词".takeIf { desk }, "状态栏歌词".takeIf { bar }).joinToString("、").ifEmpty { "字号、修改歌词、桌面歌词、状态栏" },
            ) { open(SettingsPage.LYRICS) }
        }

        SettingsGroup("存储") {
            LaunchedEffect(Unit) { cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.cacheBytes() } }
            SettingRow(
                Icons.Rounded.CleaningServices, "清除缓存",
                cacheBytes?.let { "占用 ${Format.size(it)}" } ?: "正在统计…",
            ) { dialog = "cache" }
        }

        SettingsGroup("关于") {
            SettingRow(Icons.Rounded.SystemUpdate, "检查更新", "当前版本 ${BuildConfigInfo.versionName(app)}") {
                scope.launch { Updater.check(ctx, silent = false) }
            }
            SettingRow(Icons.Rounded.Code, "开源组件", "留灯以 GPL-3.0 开源") { dialog = "licenses" }
                    }
    }

    when (dialog) {
        "theme" -> OptionDialog("主题", ThemeMode.entries, theme, { it.title }, { st.themeMode.set(it) }, { dialog = null })
        "cache" -> ConfirmDialog(
            "清除缓存？", "缩略图、看过的图片和不在家时的播放缓存会删掉，之后打开时重新从电脑下载。播放记录和收藏不受影响。", "清除",
            onConfirm = {
                dialog = null
                scope.launch {
                    cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.clearCaches(); app.cacheBytes() }
                    android.widget.Toast.makeText(ctx, "已清除缓存", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { dialog = null },
        )
        "unpair" -> ConfirmDialog(
            "断开连接？", "之后需要重新输入电脑上的配对码。", "断开", destructive = true,
            onConfirm = { st.clearPairing(); dialog = null; onUnpaired() }, onDismiss = { dialog = null },
        )
        "address" -> {
            var text by remember { mutableStateOf(url.removePrefix("http://")) }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("电脑地址") },
                text = {
                    Column {
                        Text("电脑换了局域网地址时 App 会自动寻找；找不到就在这里填新地址，不用重新配对。")
                        androidx.compose.material3.OutlinedTextField(
                            text, { text = it; error = null }, Modifier.padding(top = Dimens.md), singleLine = true,
                            isError = error != null, supportingText = error?.let { { Text(it) } },
                        )
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                        scope.launch {
                            busy = true
                            error = app.api.connection.changeAddress(text)
                            busy = false
                            if (error == null) { dialog = null; AppMessages.show("已连接到电脑") }
                        }
                    }) { Text(if (busy) "正在连接…" else "连接") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } },
            )
        }
        "licenses" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("开源组件") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    licenses.forEach { (n, l) ->
                        ListItem(
                            headlineContent = { Text(n) }, supportingContent = { Text(l) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("关闭") } },
        )
    }
}
