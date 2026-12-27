package app.remoteplayer.desktop.ui

import app.remoteplayer.desktop.win.shownHotkey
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
import app.remoteplayer.i18n.*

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
        onDismiss, title = { Text(tr(MR.strings.close_window)) },
        text = {
            Column {
                val sound = app.store.data.collectAsState().value.videoBackground
                Text(
                    (if (sound) tr(MR.strings.background_music_keeps_playing_videos) else tr(MR.strings.background_music_keeps_playing_videos_2)) +
                        "\n" + tr(MR.strings.exit_stops_playback_and_closes_the),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(always, { always = it }); Text(tr(MR.strings.always_do_this_and_dont_ask_again_you))
                }
            }
        },
        confirmButton = { TextButton({ choose(1, onBackground) }) { Text(tr(MR.strings.keep_in_background)) } },
        dismissButton = { Row { QuietText(onDismiss) { Text(tr(MR.strings.cancel)) }; TextButton({ choose(2, onQuit) }) { Text(tr(MR.strings.exit_player)) } } },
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
    fun key(a: HotAction) = app.hotkey(a).let { if (it.isEmpty()) "" else "    ${shownHotkey(it)}" }
    tray.set(
        if (song != null) tr(MR.strings.app_2, song) else tr(MR.strings.app_player),
        listOfNotNull(
            song?.let { TrayMenu.Item(it.take(40).let { s -> if (paused) tr(MR.strings.paused_2, s) else tr(MR.strings.now_playing_2, s) }, enabled = false) },
            TrayMenu.Item(tr(MR.strings.show_player)) { app.showRequests++ },
            TrayMenu.Separator,
            TrayMenu.Item(if (paused) tr(MR.strings.play) else tr(MR.strings.pause)) { app.playback.togglePause() },
            TrayMenu.Item(tr(MR.strings.previous)) { app.playback.previous() },
            TrayMenu.Item(tr(MR.strings.next)) { app.playback.next() },
            TrayMenu.Separator,
            TrayMenu.Item((if (data.desk.enabled) tr(MR.strings.turn_off_desktop_lyrics) else tr(MR.strings.turn_on_desktop_lyrics)) + key(HotAction.LYRICS)) {
                app.store.update { it.copy(desk = it.desk.copy(enabled = !it.desk.enabled, locked = true)) }
            },
            if (data.desk.enabled) TrayMenu.Item((if (data.desk.locked) tr(MR.strings.move_desktop_lyrics) else tr(MR.strings.lock_desktop_lyrics)) + key(HotAction.LYRICS_LOCK)) { app.toggleLyricsLock() } else null,
            TrayMenu.Separator,
            if (canLock) TrayMenu.Item(tr(MR.strings.lock_private_libraries_2)) { app.lockPrivate() } else null,
            TrayMenu.Item(tr(MR.strings.exit_player)) { quit() },
        ),
    )
    tray.show(show)
}
