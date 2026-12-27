package app.remoteplayer.desktop

import androidx.compose.foundation.layout.fillMaxSize
import app.remoteplayer.desktop.net.ApiException
import app.remoteplayer.desktop.ui.CaptureGuard
import app.remoteplayer.desktop.ui.CloseDialog
import app.remoteplayer.desktop.ui.Content
import app.remoteplayer.desktop.ui.appDark
import app.remoteplayer.desktop.ui.commonKey
import app.remoteplayer.desktop.ui.components.DialogLayer
import app.remoteplayer.desktop.ui.components.dialogs
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.ui.components.ShortcutsDialog
import app.remoteplayer.desktop.ui.components.hotkey
import app.remoteplayer.i18n.*
import java.io.File
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.remoteplayer.desktop.ui.DesktopLyrics
import app.remoteplayer.desktop.ui.keyTarget
import app.remoteplayer.desktop.ui.onSomeScreen
import app.remoteplayer.desktop.ui.updateTray
import app.remoteplayer.desktop.util.Log
import app.remoteplayer.desktop.win.Combo
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.desktop.win.Win32
import app.remoteplayer.desktop.win.TrayMenu
import androidx.compose.runtime.DisposableEffect
import app.remoteplayer.desktop.ui.components.UnlockDialog
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.Navigator
import app.remoteplayer.desktop.ui.theme.RpTheme
import app.remoteplayer.desktop.ui.Screen

private val icon by lazy {
    val bytes = object {}.javaClass.getResourceAsStream("/icon.png")!!.readBytes()
    BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap())
}

@OptIn(FlowPreview::class)
fun main(args: Array<String>) {
    // 打包版没有控制台：没接住的异常写进 desktop.log，出了问题才有据可查
    Thread.setDefaultUncaughtExceptionHandler { t, e -> Log.i("未处理的异常（${t.name}）：${e.stackTraceToString().take(4000)}") }
    app.remoteplayer.data.Records.log = Log::i
    app.remoteplayer.text.Words.current = app.remoteplayer.text.AppWords
    // 弹层（菜单、进度预览）用独立窗口，才能盖在 mpv 的原生画面上
    System.setProperty("compose.layers.type", "WINDOW")
    val fileArgs = if (args.any { it.startsWith("--") }) emptyList() else args.map { File(it).absolutePath }
    // 已经在运行时，把参数交给它：文件路径，或者 --play / --settings 这类命令（以前带 -- 的会被丢掉）
    val forward = if (fileArgs.isNotEmpty()) fileArgs else args.toList()
    val messages = kotlinx.coroutines.channels.Channel<List<String>>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    if (!claimInstance(forward) { messages.trySend(it) }) return

    application {
        val app = remember {
            val nav = Navigator()
            AppState(nav, Services(pageOpen = { nav.screen == Screen.Player }, canShowPicture = { nav.windowVisible }, showPicture = { nav.open(Screen.Player) }))
        }
        val shows = app.showRequests
        LaunchedEffect(shows) { if (shows > 0) app.nav.windowVisible = true }
        LaunchedEffect(Unit) {
            for (m in messages) {
                app.showRequests++
                if (m.any { it.startsWith("--") }) openFromArgs(app, m.toTypedArray()) else app.openFiles(m.map(::File))
            }
        }
        LaunchedEffect(Unit) { if (fileArgs.isNotEmpty()) app.openFiles(fileArgs.map(::File)) else openFromArgs(app, args) }

        // 记住上次的窗口位置和大小；位置不在任何屏幕上（拔了副屏）时改回居中
        val saved = remember { app.store.data.value.window }
        val winState = rememberWindowState(
            size = DpSize(saved.width.dp, saved.height.dp),
            position = if (saved.placed && onSomeScreen(saved.x, saved.y)) WindowPosition(saved.x.dp, saved.y.dp) else WindowPosition(Alignment.Center),
            placement = if (saved.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        )
        /** 进入全屏或小窗前的位置和是否最大化；不为 null 时不保存窗口位置 */
        var beforeSpecial by remember { mutableStateOf<Pair<java.awt.Rectangle, Boolean>?>(null) }
        LaunchedEffect(winState) {
            snapshotFlow { Triple(winState.position, winState.size, winState.placement) }.debounce(600).collect { (p, s, pl) ->
                if (app.nav.fullscreen || app.nav.mini || beforeSpecial != null) return@collect
                app.store.update { d ->
                    val w = d.window.copy(maximized = pl == WindowPlacement.Maximized)
                    d.copy(window = if (pl == WindowPlacement.Floating && p is WindowPosition.Absolute)
                        w.copy(x = p.x.value.toInt(), y = p.y.value.toInt(), width = s.width.value.toInt(), height = s.height.value.toInt()) else w)
                }
            }
        }
        val playing by app.playback.ui.collectAsState()
        val paused by remember { app.playback.state.map { it.paused }.distinctUntilChanged() }.collectAsState(true)
        val data by app.store.data.collectAsState()
        val tray = remember { TrayMenu(javax.imageio.ImageIO.read(object {}.javaClass.getResourceAsStream("/icon.png")!!)) { app.showRequests++ } }
        DisposableEffect(tray) { onDispose { tray.dispose() } }
        // 语言：播放器里改，服务的托盘和网页跟着变。服务可能还没启动，多试几次；旧版服务没有这个接口，不用再试
        LaunchedEffect(data.language) {
            repeat(8) { i ->
                val e = runCatching { app.api.setLanguage(data.language) }.exceptionOrNull()
                if (e == null || e is ApiException) return@LaunchedEffect
                kotlinx.coroutines.delay(1000L shl i)
            }
        }
        LaunchedEffect(data.hotkeys) {
            app.hotkeys.set(HotAction.entries.mapNotNull { a -> Combo.parse(app.hotkey(a))?.let { a to it } }.toMap())
        }
        fun quit() { tray.dispose(); app.shutdown(); exitApplication() }
        val priv by app.privacy.state.collectAsState()
        val unlockedNow = priv.unlocked
        val lockDelay by app.privacy.lockDelaySec.collectAsState()
        // 私密的歌：托盘里默认只写「私密内容」
        val song = playing.current?.let { c ->
            if (priv.blocks(c.root.key, c.file.path, PrivateAllow.MEDIA_INFO)) tr(MR.strings.private_content) else c.file.title
        }
        fun toBackground() {
            app.nav.windowVisible = false
            app.nav.home()
            if (!data.backgroundHintShown) {
                app.store.update { it.copy(backgroundHintShown = true) }
                tray.show(true)
                tray.notify(tr(MR.strings.app_is_still_running_in_the_background), tr(MR.strings.click_the_app_icon_at_the_bottom_right))
            }
        }

        Window(
            // X 的行为固定：用户选过「收到后台」或「退出」就照做，没选过就问
            onCloseRequest = {
                when (data.closeAction) {
                    1 -> toBackground()
                    2 -> quit()
                    else -> { app.nav.mini = false; app.askClose = true } // 小窗里放不下对话框
                }
            },
            visible = app.nav.windowVisible,
            state = winState,
            title = tr(MR.strings.app),
            icon = icon,
            alwaysOnTop = app.nav.mini,
            // 有对话框时按键只给对话框：Esc 关闭，其余给输入框，不触发播放快捷键
            onPreviewKeyEvent = { e ->
                val d = dialogs.lastOrNull()
                if (d == null) app.keyHandler?.invoke(e) ?: false
                else if (e.key == Key.Escape && e.type == KeyEventType.KeyDown) { d.dismiss(); true } else false
            },
            // 公共快捷键（输入框会先吃掉自己的按键，到不了这里）
            onKeyEvent = { e -> dialogs.isEmpty() && commonKey(app, e) },
        ) {
            val themeData by app.store.data.collectAsState()
            val dark = appDark(themeData)
            // 显示着私密内容时，截屏、录屏、屏幕共享里看不到这个窗口（可以在隐私设置里放开）。
            // 不看是否已解锁：能显示出来就要挡，哪怕是从某个漏了密码检查的入口打开的
            val secret = !priv.allows(PrivateAllow.CAPTURE) &&
                (app.isPrivate(app.nav.screen) || playing.current?.let { priv.isPrivate(it.root.key, it.file.path) } == true)
            CaptureGuard(window, secret)
            // 按住 → 倍速时切到别的窗口，松开按键的消息就到不了这里：离开时当作松开
            DisposableEffect(window) {
                val l = object : java.awt.event.WindowAdapter() { override fun windowLostFocus(e: java.awt.event.WindowEvent) = app.picture.releaseHold() }
                window.addWindowFocusListener(l)
                onDispose { window.removeWindowFocusListener(l) }
            }
            LaunchedEffect(dark) { runCatching { Win32.darkTitleBar(window, dark) } }
            // 全屏、小窗（缩到右下角并置顶）、普通三种状态的切换
            LaunchedEffect(app.nav.fullscreen, app.nav.mini) {
                val big = java.awt.Dimension(900, 600)
                val maxed = window.extendedState and java.awt.Frame.MAXIMIZED_BOTH == java.awt.Frame.MAXIMIZED_BOTH
                if ((app.nav.fullscreen || app.nav.mini) && beforeSpecial == null) beforeSpecial = window.bounds to maxed
                if (!app.nav.fullscreen) runCatching { Win32.fullscreen(window, false) }
                when {
                    app.nav.fullscreen -> runCatching { Win32.fullscreen(window, true) }
                    app.nav.mini -> {
                        if (maxed) window.extendedState = java.awt.Frame.NORMAL
                        window.minimumSize = java.awt.Dimension(320, 220)
                        val gc = window.graphicsConfiguration
                        val ins = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc)
                        window.setBounds(gc.bounds.x + gc.bounds.width - ins.right - 500, gc.bounds.y + gc.bounds.height - ins.bottom - 330, 480, 310)
                    }
                    else -> {
                        window.minimumSize = big
                        beforeSpecial?.let { (r, m) ->
                            if (!m) window.bounds = r
                            else if (!maxed) {
                                val w = app.store.data.value.window
                                if (w.placed && onSomeScreen(w.x, w.y)) window.setBounds(w.x, w.y, w.width, w.height) else window.setSize(w.width, w.height)
                                window.extendedState = java.awt.Frame.MAXIMIZED_BOTH
                            }
                            kotlinx.coroutines.delay(1000) // 等位置稳定后再允许保存
                            beforeSpecial = null
                        }
                    }
                }
            }
            // 再次启动或从托盘唤回时：还原最小化并放到最前
            LaunchedEffect(shows, app.nav.windowVisible) {
                if (app.nav.windowVisible) {
                    if (window.extendedState and java.awt.Frame.ICONIFIED != 0) window.extendedState = window.extendedState and java.awt.Frame.ICONIFIED.inv()
                    window.toFront(); (keyTarget(window) ?: window).requestFocus()
                }
            }
            RpTheme(dark, themeData.reduceMotion) {
                Surface(Modifier.fillMaxSize()) { Content(app) }
                if (app.askClose) CloseDialog(app, { app.askClose = false }, ::toBackground, ::quit)
                app.unlockThen?.let { then -> UnlockDialog(app, onDismiss = { app.unlockThen = null }, onOk = then) }
                if (app.showShortcuts) ShortcutsDialog(app) { app.showShortcuts = false }
                DialogLayer()
            }
        }

        // 锁屏（Win+L）时窗口还开着，也算不在眼前
        var screenLocked by remember { mutableStateOf(false) }
        LaunchedEffect(unlockedNow) {
            screenLocked = false
            while (unlockedNow) { kotlinx.coroutines.delay(2000); screenLocked = Win32.sessionLocked() }
        }
        // 窗口不在眼前满设定的时间就锁上私密库；正在放的话等停下来再锁
        LaunchedEffect(unlockedNow, app.nav.windowVisible, winState.isMinimized, screenLocked, lockDelay) {
            if (!unlockedNow || (app.nav.windowVisible && !winState.isMinimized && !screenLocked) || lockDelay < 0) return@LaunchedEffect
            kotlinx.coroutines.delay(lockDelay * 1000L)
            while (app.playingPrivate) kotlinx.coroutines.delay(5_000)
            app.lockPrivate()
        }

        // 托盘：窗口收起、最小化，或者队列里有东西时显示（歌词、切歌都能从这里控制）。菜单用 Swing 画（AWT 原生菜单的中文会变成方块）
        LaunchedEffect(app.nav.windowVisible, winState.isMinimized, song, paused, data.desk.enabled, data.desk.locked, data.hotkeys, unlockedNow, priv.count == 0, Lang.tag) {
            updateTray(tray, app, song, paused, data, canLock = unlockedNow && priv.count > 0, show = !app.nav.windowVisible || winState.isMinimized || song != null, quit = ::quit)
        }
        RpTheme { DesktopLyrics(app) }
    }
}
