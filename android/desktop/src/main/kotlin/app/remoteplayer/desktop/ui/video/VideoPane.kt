package app.remoteplayer.desktop.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.mpv.MpvState
import app.remoteplayer.desktop.playback.PlaybackUi
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.EmptyState
import app.remoteplayer.desktop.ui.components.Images
import app.remoteplayer.desktop.ui.components.PickItem
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.components.TopBar
import app.remoteplayer.desktop.ui.components.VolumeSlider
import app.remoteplayer.desktop.ui.components.dialogs
import app.remoteplayer.desktop.ui.player.ModeButtons
import app.remoteplayer.desktop.ui.player.QueuePane
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.schemeOf
import app.remoteplayer.desktop.win.Win32
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.THIN_THUMB
import app.remoteplayer.ui.ThinSlider
import app.remoteplayer.util.Format
import app.remoteplayer.video.StoryboardInfo
import app.remoteplayer.video.StoryboardMath
import java.awt.Cursor
import java.awt.Point
import java.awt.Toolkit
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** mpv 画面所在的重量级 Canvas；拿到窗口句柄（addNotify）时通知播放器 */
class VideoCanvas(private val onReady: (Long) -> Unit) : java.awt.Canvas() {
    init {
        background = java.awt.Color.BLACK
        isFocusable = false
    }

    override fun addNotify() {
        super.addNotify()
        onReady(Win32.hwndOf(this))
    }
}

private val blankCursor: Cursor by lazy {
    Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "blank")
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VideoPane(app: AppState, ui: PlaybackUi) {
    val item = ui.current ?: return
    val pb = app.playback
    val control = app.picture
    val playing by pb.state.collectAsState()
    val error = ui.error
    val st = if (error != null) playing.copy(paused = true) else playing
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var lastMove by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var controlsShown by remember { mutableStateOf(true) }
    // 全屏和小窗：控制栏浮在画面上，不占画面的位置，显示或隐藏时画面大小不变
    val full = app.nav.fullscreen || app.nav.mini
    /** 打开着的菜单数量、鼠标是否停在控制栏上：这时不隐藏 */
    var menus by remember { mutableIntStateOf(0) }
    var onBar by remember { mutableStateOf(false) }

    // 3 秒不动鼠标就隐藏控制栏（暂停、开着菜单、鼠标在控制栏上时一直显示）
    LaunchedEffect(lastMove, full, st.paused, menus, onBar) {
        controlsShown = true
        if (full && !st.paused && menus == 0 && !onBar) {
            delay(3000)
            controlsShown = false
        }
    }
    val canvas = remember {
        VideoCanvas { hwnd ->
            pb.attach(hwnd)
            // mpv 的画面子窗口建立后把它禁用，鼠标事件才会交给我们的 Canvas
            app.scope.launch { for (d in listOf(0L, 300L, 1000L, 2500L)) { delay(d); runCatching { Win32.disableChildren(hwnd) } } }
        }.apply {
            val m = object : MouseAdapter() {
                var down: java.awt.Point? = null
                var wasHold = false
                /** 在列表里双击打开视频时，第二下会落在刚出现的画面上：这么久以内的点击不算 */
                val openedAt = System.currentTimeMillis()
                val doubleMs = (Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval") as? Int ?: 500).coerceIn(300, 900)
                /** 单击已经暂停（或继续）过的时间 */
                var toggledAt = 0L
                /** 这次按下不当作点画面：只是为了叫出控制栏，或者是打开视频那次双击的第二下 */
                var revealing = false
                override fun mousePressed(e: MouseEvent) {
                    if (e.button != MouseEvent.BUTTON1) return
                    if (System.currentTimeMillis() - openedAt < doubleMs) { revealing = true; return }
                    // 控制栏藏起来时点它原来的位置，是想点按钮，不是想暂停：只把控制栏叫出来
                    revealing = (app.nav.fullscreen || app.nav.mini) && !controlsShown && e.y > height - 96
                    if (revealing) { lastMove = System.currentTimeMillis(); return }
                    down = e.point; wasHold = false
                    control.mouseDown()
                }
                override fun mouseDragged(e: MouseEvent) {
                    val d = down ?: return
                    lastMove = System.currentTimeMillis()
                    control.mouseDrag((e.x - d.x).toFloat(), (e.y - d.y).toFloat())
                }
                override fun mouseReleased(e: MouseEvent) {
                    if (e.button != MouseEvent.BUTTON1 || revealing) return
                    down = null
                    wasHold = control.mouseUp()
                }
                // 单击暂停要等一下，确认不是双击（双击只切全屏，不让画面先停一下再走）
                val single = javax.swing.Timer(230) { pb.togglePause(); toggledAt = System.currentTimeMillis() }.apply { isRepeats = false }
                override fun mouseClicked(e: MouseEvent) {
                    if (e.button != MouseEvent.BUTTON1 || wasHold || revealing) return
                    if (e.clickCount >= 2) {
                        single.stop()
                        // 双击得慢，第一下已经当成单击暂停了：放回去
                        if (e.clickCount == 2 && System.currentTimeMillis() - toggledAt < doubleMs) pb.togglePause()
                        toggledAt = 0
                        app.nav.mini = false; app.nav.fullscreen = !app.nav.fullscreen
                    } else single.restart()
                }
                override fun mouseMoved(e: MouseEvent) { lastMove = System.currentTimeMillis() }
                override fun mouseWheelMoved(e: MouseWheelEvent) { control.volumeBy(if (e.wheelRotation < 0) 5 else -5) }
            }
            addMouseListener(m); addMouseMotionListener(m); addMouseWheelListener(m)
            // 画面是原生窗口，拖放要单独接
            java.awt.dnd.DropTarget(this, object : java.awt.dnd.DropTargetAdapter() {
                override fun drop(e: java.awt.dnd.DropTargetDropEvent) {
                    e.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
                    val files = runCatching { e.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<*> }.getOrNull()
                    e.dropComplete(files != null)
                    files?.let { app.openFiles(it.filterIsInstance<java.io.File>()) }
                }
            })
        }
    }
    LaunchedEffect(controlsShown, full) { canvas.cursor = if (full && !controlsShown) blankCursor else Cursor.getDefaultCursor() }

    // 每换一个文件 mpv 可能重建画面子窗口
    LaunchedEffect(item.uid) { for (d in listOf(300L, 1000L, 2500L)) { delay(d); runCatching { if (canvas.isDisplayable) Win32.disableChildren(Win32.hwndOf(canvas)) } } }
    DisposableEffect(Unit) {
        val keys: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { e -> handleKey(app, e) }
        app.keyHandler = keys
        onDispose { if (app.keyHandler === keys) app.keyHandler = null; app.picture.releaseHold(); pb.detach() }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // 底是黑的，浅色主题里也得用浅色的字
        if (!full) MaterialTheme(remember { schemeOf(Style.dark, true) }) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                TopBar(Format.videoTitle(item.file.title), onBack = app.nav::back, subtitle = listOf("${ui.queue.index + 1} / ${ui.queue.size}", ui.queueName).filter { it.isNotEmpty() }.joinToString(" · "))
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            // 画面是原生控件，永远盖在界面上面：有对话框或错误提示时缩成一个点（不能移除，移除后 mpv 就没有窗口可画了）
            val covered = error != null || dialogs.isNotEmpty()
            SwingPanel(factory = { canvas }, modifier = if (covered) Modifier.size(1.dp) else Modifier.fillMaxSize())
            val osd by control.osd.collectAsState()
            val boostNow by control.boost.collectAsState()
            if (boostNow == null) osd?.let { n ->
                // 弹层窗口的大小在第一次显示时就定了，内容变长会被截掉，所以按内容重建
                key(n.text, n.action) { Popup(alignment = Alignment.TopStart, offset = IntOffset(24, 24)) {
                    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xCC000000)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(n.text, Modifier.padding(vertical = 10.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
                        n.action?.let { a -> MaterialTheme(remember { schemeOf(Style.dark, true) }) { TextButton({ control.act(n) }, Modifier.padding(start = Dimens.sm)) { Text(a) } } }
                    }
                } }
            }
            val boost by control.boost.collectAsState()
            boost?.let { text ->
                key(text) { Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, 24)) {
                    Text(
                        text, color = Color.White, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                } }
            }
            error?.let { msg ->
                // 底是黑的，浅色主题里也用深色的按钮
                MaterialTheme(remember { schemeOf(Style.dark, true) }) {
                    EmptyState(tr(MR.strings.cant_play_this_video), Icons.Rounded.ErrorOutline, msg) {
                        QuietButton({ app.nav.back() }) { Text(tr(MR.strings.back)) }
                        QuietButton({ pb.retry() }) { Text(tr(MR.strings.retry)) }
                        if (ui.queue.size > 1) QuietButton({ pb.next() }) { Text(tr(MR.strings.play_the_next_one)) }
                    }
                }
            }
            if (full && controlsShown && !covered) BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = maxWidth
                // 窗口大小变了要重建：弹层不会自己跟着变宽
                key(w) { Popup(alignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.width(w).onPointerEvent(PointerEventType.Enter) { onBar = true }.onPointerEvent(PointerEventType.Exit) { onBar = false },
                    ) {
                        Controls(app, ui, st, small = app.nav.mini, showQueue = null, onMenu = { menus += it }) { lastMove = System.currentTimeMillis() }
                    }
                }
                }
                DisposableEffect(Unit) { onDispose { onBar = false } }
            }
        }
        if (showQueue && !full) QueuePane(app, ui, Modifier.width(320.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(horizontal = Dimens.md))
        }
        if (!full) Controls(app, ui, st, small = false, showQueue = { showQueue = !showQueue }, onMenu = { menus += it }) { lastMove = System.currentTimeMillis() }
    }
}

private fun handleKey(app: AppState, e: androidx.compose.ui.input.key.KeyEvent): Boolean {
    val s = app.picture; val pb = app.playback
    if (e.isCtrlPressed) return false // Ctrl+方向键是公共的切换和音量
    val big = e.isShiftPressed
    // ← →：按下 / 松开分开处理（按住 → 是倍速播放，不是连续跳）；Shift 时一次跳 30 秒
    if (!big && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
        return if (e.type == KeyEventType.KeyDown) s.keyDown(e.key) else s.keyUp(e.key)
    }
    if (e.type != KeyEventType.KeyDown) return false
    when (e.key) {
        Key.Spacebar, Key.K -> pb.togglePause()
        Key.DirectionLeft -> s.seekBy(-30_000) // 只有 Shift+← 会走到这里
        Key.DirectionRight -> s.seekBy(30_000)
        Key.J -> s.seekBy(-5_000)
        Key.L -> s.seekBy(5_000)
        Key.DirectionUp -> s.volumeBy(5)
        Key.DirectionDown -> s.volumeBy(-5)
        Key.F, Key.Enter -> { app.nav.mini = false; app.nav.fullscreen = !app.nav.fullscreen }
        Key.T -> app.nav.toggleMini()
        Key.LeftBracket -> s.subScaleBy(-0.1f)
        Key.RightBracket -> s.subScaleBy(0.1f)
        Key.F1 -> app.showShortcuts = true
        // Esc 只退出全屏；窗口模式下不处理，免得误触直接离开播放页（返回用 Backspace 或左上角按钮）
        Key.Escape -> if (app.nav.fullscreen) app.nav.fullscreen = false else if (app.nav.mini) app.nav.mini = false else return false
        Key.Backspace -> if (app.nav.fullscreen) app.nav.fullscreen = false else app.nav.back()
        Key.M -> s.toggleMute()
        Key.PageDown, Key.N -> pb.next()
        Key.PageUp, Key.P -> pb.previous()
        Key.Z -> s.subDelayBy(-100)
        Key.X -> s.subDelayBy(100)
        else -> return false
    }
    return true
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Controls(
    app: AppState,
    ui: PlaybackUi,
    st: MpvState,
    /** 小窗：只留最常用的按钮 */
    small: Boolean,
    /** 打开或关上右边的播放队列；全屏和小窗时没有 */
    showQueue: (() -> Unit)?,
    /** 菜单打开 +1，关上 -1 */
    onMenu: (Int) -> Unit,
    onActivity: () -> Unit,
) {
    val s = app.picture; val pb = app.playback
    val item = ui.current ?: return
    val many = ui.queue.size > 1
    val dur = st.durMs.coerceAtLeast(1)
    var dragging by remember { mutableStateOf<Float?>(null) }
    var hoverX by remember { mutableStateOf<Float?>(null) }
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .onPointerEvent(PointerEventType.Move) { onActivity() }
            .padding(horizontal = Dimens.lg, vertical = Dimens.xs),
    ) {
        Box(
            Modifier.fillMaxWidth().onSizeChanged { barSize = it }
                .onPointerEvent(PointerEventType.Move) { hoverX = it.changes.first().position.x }
                .onPointerEvent(PointerEventType.Exit) { hoverX = null },
        ) {
            ThinSlider(
                value = dragging ?: (st.posMs.toFloat() / dur),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { pb.seekTo((it * dur).toLong()) }; dragging = null },
                modifier = Modifier.fillMaxWidth().height(28.dp),
            )
            // 滑块的圆心离两端各有半个圆点，按同样的算法换算，预览图和松手后跳到的地方才一致
            val pad = with(androidx.compose.ui.platform.LocalDensity.current) { THIN_THUMB.toPx() / 2 }
            val x = hoverX ?: dragging?.let { pad + it * (barSize.width - 2 * pad) }
            if (x != null && st.durMs > 0 && barSize.width > 0) {
                val ms = (((x - pad) / (barSize.width - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f) * st.durMs).toLong()
                SeekPreview(app, item.root, ui.storyboard, item.file.path, ms, x.roundToInt())
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TipButton(Icons.Rounded.SkipPrevious, tr(MR.strings.previous_p), enabled = many, onClick = pb::previous)
            TipButton(if (st.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (st.paused) tr(MR.strings.play_space) else tr(MR.strings.pause_space), Modifier.size(52.dp), iconSize = 34.dp, onClick = pb::togglePause)
            TipButton(Icons.Rounded.SkipNext, tr(MR.strings.next_n), enabled = many, onClick = pb::next)
            Text(
                "${Format.time(dragging?.let { (it * dur).toLong() } ?: st.posMs)} / ${Format.time(st.durMs)}",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = Dimens.sm),
            )
            Spacer(Modifier.weight(1f))
            if (!small) {
                ModeButtons(app, ui)
                TrackMenu(app, st, onMenu)
                SubtitleMenu(app, st, onMenu)
                SpeedMenu(s, st, onMenu)
                showQueue?.let { TipButton(Icons.AutoMirrored.Rounded.QueueMusic, tr(MR.strings.queue), onClick = it) }
            }
            TipButton(if (st.volume == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (st.volume == 0) tr(MR.strings.unmute_m) else tr(MR.strings.mute_m), onClick = s::toggleMute)
            if (!small) VolumeSlider(st.volume, Modifier.width(100.dp).padding(end = Dimens.sm), pb::setVolume)
            TipButton(Icons.Rounded.PictureInPictureAlt, if (app.nav.mini) tr(MR.strings.exit_mini_window_t) else tr(MR.strings.mini_window_on_top_t)) { app.nav.toggleMini() }
            TipButton(if (app.nav.fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (app.nav.fullscreen) tr(MR.strings.exit_full_screen_f) else tr(MR.strings.full_screen_f)) { app.nav.mini = false; app.nav.fullscreen = !app.nav.fullscreen }
        }
    }
}

/** 进度条上方的预览图（窗口型弹层，能盖在 mpv 画面上） */
@Composable
private fun SeekPreview(app: AppState, root: Root, board: StoryboardInfo?, path: String, ms: Long, x: Int) {
    val tile = board?.let { StoryboardMath.locate(it, ms) }
    val img by produceState<ImageBitmap?>(null, tile?.image, path) {
        value = tile?.let { Images.load(app.api, app.api.storyboardImageUrl(root, path, it.image)) }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val wDp = 200.dp
    val hDp = board?.let { wDp * it.tileH / it.tileW.coerceAtLeast(1) } ?: 0.dp
    val wPx = with(density) { wDp.roundToPx() }
    val hPx = with(density) { (hDp + 36.dp).roundToPx() }
    // 大小先按有图时留好；弹层窗口第一次显示后不会再变大
    key(hDp) { Popup(offset = IntOffset(x - wPx / 2, -hPx), alignment = Alignment.TopStart) {
        Column(
            Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xE6000000)).padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val b = img
            if (board != null && tile != null && b != null) {
                Canvas(Modifier.size(wDp, hDp)) {
                    drawImage(
                        b,
                        srcOffset = IntOffset(tile.col * board.tileW, tile.row * board.tileH),
                        srcSize = IntSize(board.tileW, board.tileH),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    )
                }
            } else if (board != null) Spacer(Modifier.size(wDp, hDp))
            Text(Format.time(ms), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(2.dp))
        }
    } }
}

@Composable
private fun TrackOpen(open: Boolean, onMenu: (Int) -> Unit) = DisposableEffect(open) {
    if (open) onMenu(1)
    onDispose { if (open) onMenu(-1) }
}

@Composable
private fun TrackMenu(app: AppState, st: MpvState, onMenu: (Int) -> Unit) {
    val audios = st.tracks.filter { it.type == "audio" }
    if (audios.size < 2) return
    var open by remember { mutableStateOf(false) }
    TrackOpen(open, onMenu)
    Box {
        TipButton(Icons.Rounded.Audiotrack, tr(MR.strings.audio), tip = !open) { open = true }
        DropdownMenu(open, { open = false }) {
            audios.forEach { t ->
                PickItem(t.label, st.aid == t.id.toString()) { app.playback.setAudio(t.id.toString()); open = false }
            }
        }
    }
}

@Composable
private fun SubtitleMenu(app: AppState, st: MpvState, onMenu: (Int) -> Unit) {
    val s = app.picture
    val subs = st.tracks.filter { it.type == "sub" }
    var open by remember { mutableStateOf(false) }
    TrackOpen(open, onMenu)
    Box {
        TipButton(Icons.Rounded.Subtitles, tr(MR.strings.subtitles_2), tip = !open) { open = true }
        DropdownMenu(open, { open = false }) {
            PickItem(tr(MR.strings.turn_off_subtitles), st.sid == "no") { app.playback.setSub("no"); open = false }
            subs.forEach { t ->
                PickItem(t.label, st.sid == t.id.toString()) { app.playback.setSub(t.id.toString()); open = false }
            }
            PickItem(tr(MR.strings.load_subtitle_file), false) { open = false; s.chooseSub() }
            HorizontalDivider()
            PickItem(tr(MR.strings.larger_subtitles), false) { s.subScaleBy(0.1f) }
            PickItem(tr(MR.strings.smaller_subtitles), false) { s.subScaleBy(-0.1f) }
            PickItem(tr(MR.strings.move_subtitles_up), false) { s.subPosBy(-5) }
            PickItem(tr(MR.strings.move_subtitles_down), false) { s.subPosBy(5) }
            HorizontalDivider()
            PickItem(tr(MR.strings.subtitles_0_1_s_earlier_z), false) { s.subDelayBy(-100) }
            PickItem(tr(MR.strings.subtitles_0_1_s_later_x), false) { s.subDelayBy(100) }
            PickItem(tr(MR.strings.reset_subtitle_delay_now_s, "%+.1f".format(st.subDelayMs / 1000.0)), false) { s.resetSubDelay() }
        }
    }
}

@Composable
private fun SpeedMenu(s: PictureControl, st: MpvState, onMenu: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TrackOpen(open, onMenu)
    Box {
        TipButton(Icons.Rounded.Speed, tr(MR.strings.speed), tint = if (kotlin.math.abs(st.speed - 1) < 0.01) Color.Unspecified else MaterialTheme.colorScheme.primary, tip = !open) { open = true }
        DropdownMenu(open, { open = false }) {
            listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0).forEach { v ->
                PickItem("${v}×", kotlin.math.abs(st.speed - v) < 0.01) { s.setSpeed(v); open = false }
            }
        }
    }
}
