package app.remoteplayer.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.remoteplayer.desktop.ui.components.AppDialog
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.hotkey
import app.remoteplayer.desktop.ui.theme.ThemeChoice
import app.remoteplayer.desktop.ui.video.VideoCanvas
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.desktop.win.TrayMenu
import app.remoteplayer.desktop.win.Win32

// 主窗口用到的小部件：快捷键、窗口位置判断、关闭时的询问、深浅色

/** Compose 接收按键的画布。焦点给窗口外框的话，快捷键要点一下窗口才有反应 */
internal fun keyTarget(c: java.awt.Container): java.awt.Component? = c.components.firstNotNullOfOrNull {
    if (it is java.awt.Canvas && it !is VideoCanvas && it.isFocusable) it else (it as? java.awt.Container)?.let(::keyTarget)
}

/** 窗口左上角附近是否落在某块屏幕上 */
internal fun onSomeScreen(x: Int, y: Int): Boolean =
    java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.defaultConfiguration.bounds.contains(x + 40, y + 20) }

/** 听歌和浏览时的快捷键（看画面时有自己的一套，没处理的也会到这里）：空格 播放/暂停，Ctrl+← / → 上一个 / 下一个，Ctrl+↑ / ↓ 音量 */
internal fun commonKey(app: AppState, e: androidx.compose.ui.input.key.KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown ) return false
    when {
        e.key == Key.F1 -> { app.showShortcuts = true; return true }
        e.key == Key.Escape && app.nav.fullscreen -> { app.nav.fullscreen = false; return true }
        // 小窗里 Esc 是回到大窗口，不是离开播放页
        e.key == Key.Escape && app.nav.mini -> { app.nav.mini = false; return true }
        // 听歌时也能 T 缩成置顶小窗（看画面时由画面页处理）
        e.key == Key.T && !e.isCtrlPressed && app.nav.screen == Screen.Player && app.playback.current != null -> { app.nav.toggleMini(); return true }
        // 看画面时 Esc 不离开，免得误触（返回用 Backspace 或左上角按钮）
        e.key == Key.Escape && app.nav.canGoBack && !(app.nav.screen == Screen.Player && app.playback.current?.isVideo == true) -> { app.nav.back(); return true }
        e.isCtrlPressed && e.key == Key.F -> { when (val s = app.nav.screen) { is Screen.Browse -> app.nav.open(Screen.Search(s.root)); Screen.Home -> app.nav.open(Screen.Search(null)); else -> {} }; return true }
        app.playback.current == null -> return false
        e.key == Key.Spacebar && !e.isCtrlPressed -> app.togglePlay()
        e.isCtrlPressed && e.key == Key.DirectionRight -> app.playback.next()
        e.isCtrlPressed && e.key == Key.DirectionLeft -> app.playback.previous()
        e.isCtrlPressed && e.key == Key.DirectionUp -> app.volumeBy(5)
        e.isCtrlPressed && e.key == Key.DirectionDown -> app.volumeBy(-5)
        else -> return false
    }
    return true
}

/** 第一次点 X 时问一次，可以记住 */
@Composable
internal fun CloseDialog(app: AppState, onDismiss: () -> Unit, onBackground: () -> Unit, onQuit: () -> Unit) {
    var always by remember { mutableStateOf(false) }
    fun choose(v: Int, f: () -> Unit) { onDismiss(); if (always) app.store.update { it.copy(closeAction = v) }; f() }
    AppDialog(
        onDismiss, title = { Text("关闭窗口") },
        text = {
            Column {
                val video = if (app.store.data.collectAsState().value.videoBackground) "视频也只放声音" else "视频会暂停"
                Text("收到后台：音乐继续放（$video），从任务栏右下角的图标找回来。\n退出：停止播放并关闭播放器（手机连接的服务不受影响）。")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(always, { always = it }); Text("以后都这样，不再询问（可在播放器设置里改）")
                }
            }
        },
        confirmButton = { TextButton({ choose(1, onBackground) }) { Text("收到后台") } },
        dismissButton = { Row { QuietText(onDismiss) { Text("取消") }; TextButton({ choose(2, onQuit) }) { Text("退出播放器") } } },
    )
}

/** 界面用深色还是浅色；「跟随 Windows」时每隔几秒看一次系统设置 */
@Composable
internal fun appDark(d: app.remoteplayer.desktop.storage.DesktopData): Boolean {
    val choice = runCatching { ThemeChoice.valueOf(d.themeMode) }.getOrDefault(ThemeChoice.DARK)
    var sys by remember { mutableStateOf(Win32.systemDark()) }
    LaunchedEffect(choice) {
        while (choice == ThemeChoice.SYSTEM) { sys = Win32.systemDark(); kotlinx.coroutines.delay(3000) }
    }
    return when (choice) { ThemeChoice.DARK -> true; ThemeChoice.LIGHT -> false; ThemeChoice.SYSTEM -> sys }
}

/**
 * 显示着私密内容时，截屏、录屏、屏幕共享里看不到主窗口。弹层（进度预览、菜单、提示）和桌面歌词是各自独立的小窗口，
 * 随时会新建：显示私密内容期间每 0.3 秒把新出现的也挡住；不再显示时全部放开。
 */
@Composable
internal fun CaptureGuard(window: java.awt.Window, secret: Boolean) {
    LaunchedEffect(secret) {
        runCatching { Win32.excludeFromCapture(window, secret) }
        fun others() = java.awt.Window.getWindows().filter { it !== window && it.isDisplayable }
        if (!secret) { others().forEach { w -> runCatching { Win32.excludeFromCapture(w, false) } }; return@LaunchedEffect }
        while (true) {
            others().forEach { w -> runCatching { Win32.excludeFromCapture(w, true) } }
            kotlinx.coroutines.delay(300)
        }
    }
}

/** 托盘图标的提示和右键菜单（菜单用 Swing 画：AWT 原生菜单的中文会变成方块）。[song] 为 null 表示没在放 */
internal fun updateTray(
    tray: TrayMenu, app: AppState, song: String?, paused: Boolean, data: app.remoteplayer.desktop.storage.DesktopData,
    canLock: Boolean, show: Boolean, quit: () -> Unit,
) {
    fun key(a: HotAction) = app.hotkey(a).let { if (it.isEmpty()) "" else "    $it" }
    tray.set(
        if (song != null) "留灯：$song" else "留灯播放器",
        listOfNotNull(
            song?.let { TrayMenu.Item((if (paused) "已暂停：" else "正在播放：") + it.take(40), enabled = false) },
            TrayMenu.Item("显示播放器") { app.showRequests++ },
            TrayMenu.Separator,
            TrayMenu.Item(if (paused) "播放" else "暂停") { app.playback.togglePause() },
            TrayMenu.Item("上一个") { app.playback.previous() },
            TrayMenu.Item("下一个") { app.playback.next() },
            TrayMenu.Separator,
            TrayMenu.Item((if (data.desk.enabled) "关闭桌面歌词" else "打开桌面歌词") + key(HotAction.LYRICS)) {
                app.store.update { it.copy(desk = it.desk.copy(enabled = !it.desk.enabled, locked = true)) }
            },
            if (data.desk.enabled) TrayMenu.Item((if (data.desk.locked) "移动桌面歌词" else "锁定桌面歌词") + key(HotAction.LYRICS_LOCK)) { app.toggleLyricsLock() } else null,
            TrayMenu.Separator,
            if (canLock) TrayMenu.Item("锁上私密库") { app.lockPrivate() } else null,
            TrayMenu.Item("退出播放器") { quit() },
        ),
    )
    tray.show(show)
}
