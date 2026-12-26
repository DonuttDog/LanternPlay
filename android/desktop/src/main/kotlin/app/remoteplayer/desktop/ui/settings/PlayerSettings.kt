package app.remoteplayer.desktop.ui.settings
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Shortcut
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material3.FilterChip
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.RecordDialog
import app.remoteplayer.desktop.ui.theme.ThemeChoice
import app.remoteplayer.ui.ThinSlider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.storage.DeskLyricsPrefs
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.desktop.win.Shell
import app.remoteplayer.music.lyricbar.Presets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

// 设置 → 外观、播放、快捷键、系统、关于（只和这台电脑上的播放器有关的设置）

@Composable
internal fun AppearancePage(app: AppState) {
    val data by app.store.data.collectAsState()
    PageTitle("外观")
    SettingsGroup(null) {
        SettingsCard(Icons.Rounded.DarkMode, "深色、浅色", "选「跟随 Windows」时随系统的应用模式变化") {
            ThemeChoice.entries.forEach { c -> FilterChip(data.themeMode == c.name, { app.store.update { it.copy(themeMode = c.name) } }, label = { Text(c.title) }) }
        }
        SwitchCard(Icons.Rounded.Animation, "减少动画", "换页、弹窗都直接切换，不播放过渡动画", data.reduceMotion) { on -> app.store.update { it.copy(reduceMotion = on) } }
    }
}

// ---------- 播放与歌词 ----------

@Composable
internal fun PlaybackPage(app: AppState) {
    val data by app.store.data.collectAsState()
    val d = data.desk
    fun desk(f: (DeskLyricsPrefs) -> DeskLyricsPrefs) = app.store.update { it.copy(desk = f(it.desk)) }
    PageTitle("播放与歌词")
    SettingsGroup("播放") {
        SwitchCard(Icons.Rounded.Headphones, "离开视频画面后继续播放声音", "关着时，从播放页返回或收到后台，视频会暂停；音乐不受影响", data.videoBackground) { on ->
            app.store.update { it.copy(videoBackground = on) }
        }
    }
    SettingsGroup("桌面歌词", "放歌时把歌词浮在桌面最上层；私密库的歌默认不显示（见「隐私与私密库」）") {
        SwitchCard(Icons.Rounded.Lyrics, "显示桌面歌词", "锁定时鼠标会直接穿过歌词，不挡下面的窗口和游戏", d.enabled) { on -> desk { it.copy(enabled = on, locked = true) } }
        SettingsCard(Icons.Rounded.OpenWith, "位置", "解锁后拖动歌词到想要的地方，15 秒不动会自动锁回去", enabled = d.enabled) {
            QuietButton({ desk { it.copy(locked = !it.locked) } }, enabled = d.enabled) { Text(if (d.locked) "移动歌词" else "完成") }
        }
        SwitchCard(Icons.Rounded.Fullscreen, "其他程序全屏时隐藏", "玩全屏游戏、看全屏视频时自动藏起来；按快捷键可以临时显示", d.hideOnFullscreen) { on -> desk { it.copy(hideOnFullscreen = on) } }
        SwitchCard(Icons.Rounded.Pause, "暂停时隐藏", null, d.hideWhenPaused) { on -> desk { it.copy(hideWhenPaused = on) } }
        SwitchCard(Icons.Rounded.Subject, "显示下一句", null, d.twoLines) { on -> desk { it.copy(twoLines = on) } }
        SettingsCard(Icons.Rounded.FormatSize, "字号", "${d.sizeSp}") {
            ThinSlider(d.sizeSp.toFloat(), { v -> desk { it.copy(sizeSp = v.roundToInt()) } }, Modifier.width(260.dp), valueRange = 16f..64f)
        }
        SettingsCard(Icons.Rounded.SpaceBar, "宽度", "${d.width}") {
            ThinSlider(d.width.toFloat(), { v -> desk { it.copy(width = (v / 20).roundToInt() * 20) } }, Modifier.width(260.dp), valueRange = 400f..1800f)
        }
        SettingsCard(Icons.Rounded.Palette, "配色", null) {
            ChoiceButton(Presets.all, Presets.all.firstOrNull { it.id == d.presetId } ?: Presets.all.first(), { it.title }) { p -> desk { it.copy(presetId = p.id) } }
        }
    }
}

// ---------- 快捷键 ----------

@Composable
internal fun HotkeysPage(app: AppState) {
    val data by app.store.data.collectAsState()
    var recording by remember { mutableStateOf<HotAction?>(null) }
    val failed by app.hotkeyFailures.collectAsState()
    PageTitle("快捷键") { QuietButton({ app.showShortcuts = true }) { Text("查看所有快捷键（F1）") } }
    SettingsGroup(
        "全局快捷键",
        "在游戏里、在其他程序里也能用。键盘上的媒体键（播放、上一首、下一首）不用设置，Windows 会交给最近在播放的程序。",
    ) {
        HotAction.entries.forEach { a ->
            val k = data.hotkeys[a.id] ?: a.default
            SettingsCard(
                null, a.title,
                when {
                    a in failed && k.isNotEmpty() -> "这个组合键被其他程序占用了，请换一个"
                    a == HotAction.PANIC -> "「老板键」：在任何程序里按下，暂停播放、锁上私密库并把播放器收到后台"
                    else -> null
                },
            ) {
                QuietButton({ recording = a }) { Text(k.ifEmpty { "未设置" }) }
                if (k.isNotEmpty()) QuietText({ app.store.update { it.copy(hotkeys = it.hotkeys + (a.id to "")) } }) { Text("清除") }
            }
        }
    }
    recording?.let { a -> RecordDialog(a, { recording = null }) { c -> app.store.update { it.copy(hotkeys = it.hotkeys + (a.id to c.toString())) } } }
}

// ---------- 窗口与系统 ----------

@Composable
internal fun SystemPage(app: AppState) {
    val data by app.store.data.collectAsState()
    val scope = rememberCoroutineScope()
    var openWith by remember { mutableStateOf(Shell.openWithRegistered()) }
    PageTitle("窗口与系统")
    SettingsGroup("窗口") {
        SettingsCard(Icons.Rounded.Close, "点窗口的 X 时", "收到后台时音乐继续放，从任务栏右下角的图标找回来") {
            listOf("每次询问", "收到后台", "退出播放器").forEachIndexed { i, t -> FilterChip(data.closeAction == i, { app.store.update { it.copy(closeAction = i) } }, label = { Text(t) }) }
        }
    }
    SettingsGroup("Windows") {
        if (Shell.playerExe == null) SettingsCard(Icons.Rounded.DesktopWindows, "桌面快捷方式、右键「打开方式」", "开发版不支持，安装版里才能设置")
        else {
            SettingsCard(Icons.Rounded.Shortcut, "桌面快捷方式", "打开播放器时会自动启动服务，不用先开另一个程序") {
                QuietButton({ scope.launch { app.toast(if (withContext(Dispatchers.IO) { Shell.createShortcut() }) "已放到桌面" else "创建失败") } }) { Text("创建") }
            }
            SwitchCard(Icons.Rounded.OpenWith, "加到右键「打开方式」", "视频、音乐、图片和小说可以直接用留灯打开；不会改变默认程序", openWith) { on ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { if (on) Shell.registerOpenWith() else Shell.unregisterOpenWith() }
                    openWith = Shell.openWithRegistered()
                    if (openWith) app.store.update { it.copy(openWith = Shell.OPEN_WITH_VERSION) }
                    if (!ok) app.toast("设置失败")
                }
            }
        }
    }
}

// ---------- 关于 ----------

@Composable
internal fun AboutPage(app: AppState) {
    var server by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { server = runCatching { app.api.info().version }.getOrNull() }
    val version = System.getProperty("rp.version") ?: System.getProperty("jpackage.app-version") ?: "开发版"
    PageTitle("关于")
    SettingsGroup(null) {
        val staged = remember { Shell.stagedVersion() }
        SettingsCard(
            Icons.Rounded.Info, "留灯播放器",
            "版本 $version" + (staged?.let { "\n新版本 $it 已准备好：关掉播放器后，本机服务会在一分钟内换上，再打开就是新版本" } ?: ""),
        )
        SettingsCard(Icons.Rounded.Dns, "本机服务", server?.let { "版本 $it · 在任务栏右下角的托盘里" } ?: "没有连上")
        val dir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "RemotePlayer")
        SettingsCard(Icons.Rounded.Storage, "播放器的数据", "播放进度、最近播放、设置都在这里：${dir.path}") {
            QuietButton({ runCatching { java.awt.Desktop.getDesktop().open(dir) }.onFailure { app.toast("打不开这个文件夹") } }) { Text("打开") }
        }
        SettingsCard(Icons.Rounded.Keyboard, "所有快捷键", "按 F1 随时查看", onClick = { app.showShortcuts = true })
    }
}
