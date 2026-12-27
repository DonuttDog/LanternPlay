package app.remoteplayer.desktop.ui.image

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.components.TopBar
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format
import app.remoteplayer.util.Reader
import app.remoteplayer.util.WheelPager
import app.remoteplayer.util.ZoomPan
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val SLIDE_MS = 4000L
/** 放大后滚轮一格移动窗口的多少 */
private const val PAN_STEP = 0.15f

internal val hiddenCursor by lazy {
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "blank"))
}

/** 看图：左右切换，滚轮缩放（漫画是翻页，放大后是移动画面），拖动平移，双击放大 / 还原，旋转，全屏，幻灯片 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ImageScreen(app: AppState, root: Root, files: List<FileEntry>, start: Int) {
    val session = remember { ImageSession(app, root, files, start, app.scope) }
    val i = session.index
    val pic = session.current
    // 一个文件夹里有好几张时记住看到哪张；私密库的另外进专页的「最近」
    val folder = remember { Format.parentOf(files[0].path) }
    val many = files.size > 1 && files.all { Format.parentOf(it.path) == folder }
    LaunchedEffect(Unit) { app.events.pictureOpened(root, files.getOrNull(start)?.path, folder.takeIf { many }) }
    /** 漫画：滚轮翻页，按住 Ctrl 才是缩放。照片和其他图片照旧。看中间那张的名字来认，封面常常不叫数字 */
    val comic = remember { many && Reader.isComic(files[files.size / 2].path, files.size) }
    val wheel = remember { WheelPager() }
    /** 点开这张之前看到第几张，-1 表示没有：给「回到第 N 张」，往后翻过几张就收起来 */
    var before by remember { mutableIntStateOf(if (many) Reader.before(app.store.records.readSpot(root, folder), start) else -1) }
    val turned = remember { intArrayOf(0, start) }
    LaunchedEffect(i) {
        if (i != turned[1]) { turned[1] = i; if (++turned[0] > Reader.SETTLED || i == before) before = -1 }
        if (many) app.store.records.saveReadSpot(root, folder, files[i].path, i, files.size, before)
    }
    val full = app.nav.fullscreen
    var box by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(i) { mutableStateOf(ZoomPan()) }
    /** 顺时针转了几个 90 度，只影响显示 */
    var turns by remember(i) { mutableIntStateOf(0) }
    var slide by remember { mutableStateOf(false) }
    var lastMove by remember { mutableLongStateOf(0L) }
    var onBar by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }

    val iw = if (turns % 2 == 0) pic?.width ?: 0 else pic?.height ?: 0
    val ih = if (turns % 2 == 0) pic?.height ?: 0 else pic?.width ?: 0
    val bw = box.width.toFloat(); val bh = box.height.toFloat()
    val (fw, fh) = ZoomPan.fit(iw, ih, bw, bh)
    /** 一个图片像素对应一个屏幕像素时的倍数 */
    val actual = if (fw > 0) iw / fw else 1f
    val max = maxOf(4f, actual * 4)
    LaunchedEffect(box, turns) { if (fw > 0) zoom = zoom.clamp(fw, fh, bw, bh) }

    fun zoomBy(k: Float, at: Offset = Offset.Zero) { if (fw > 0) zoom = zoom.zoom(k, at.x, at.y, fw, fh, bw, bh, max) }
    fun toggleZoom(at: Offset = Offset.Zero) {
        if (zoom.zoomed) zoom = ZoomPan() else zoomBy(if (actual > 1.2f) actual else 2f, at)
    }
    fun go(n: Int, byUser: Boolean = true) {
        if (files.size < 2) return
        if (n !in files.indices) {
            if (!byUser) session.show(0) else app.toast(if (n < 0) tr(MR.strings.this_is_the_first_picture) else tr(MR.strings.this_is_the_last_picture))
        } else session.show(n)
    }

    /** 漫画里滚一下（[x]、[y] 往右、往下为正，一格是 1）：放大着就移动画面，否则翻页 */
    fun scrolled(x: Float, y: Float) {
        if (zoom.zoomed) {
            // 上下放得下、只有左右超出时，滚轮就左右移
            val side = x == 0f && fh * zoom.scale <= bh
            zoom = zoom.pan(-(if (side) y else x) * bw * PAN_STEP, if (side) 0f else -y * bh * PAN_STEP, fw, fh, bw, bh)
            return
        }
        val d = wheel.scroll(if (abs(x) > abs(y)) x else y, System.currentTimeMillis())
        if (d == 0) return
        if (!app.store.data.value.wheelHintShown) {
            app.store.update { it.copy(wheelHintShown = true) }
            app.toast(tr(MR.strings.in_comics_the_wheel_turns_pages_hold))
        }
        go(i + d)
    }

    // 幻灯片：图片出来后停 4 秒，最后一张之后从头开始。动图至少放完一遍
    LaunchedEffect(slide, i, pic) {
        if (slide && pic != null) {
            delay(maxOf(SLIDE_MS, pic.anim?.framesInfo?.sumOf { it.duration }?.toLong()?.coerceAtMost(30_000) ?: 0))
            go(i + 1, byUser = false)
        }
    }
    LaunchedEffect(lastMove, full, onBar) {
        controls = true
        if (full && !onBar) { delay(2500); controls = false }
    }
    // 动图
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(pic) {
        if (pic?.anim != null) {
            var f = 0
            val n = pic.anim.frameCount
            while (true) { val wait = pic.frame(f); tick++; delay(wait.toLong()); f = (f + 1) % n }
        }
    }
    var slow by remember(i) { mutableStateOf(false) }
    LaunchedEffect(i) { delay(400); slow = true }

    val keys by rememberUpdatedState { e: KeyEvent ->
        if (e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isAltPressed) false
        else when (e.key) {
            Key.DirectionRight, Key.PageDown, Key.N -> { go(i + 1); true }
            Key.DirectionLeft, Key.PageUp, Key.P -> { go(i - 1); true }
            Key.MoveHome -> { go(0); true }
            Key.MoveEnd -> { go(files.lastIndex); true }
            Key.DirectionUp, Key.Plus, Key.Equals, Key.NumPadAdd -> { zoomBy(1.25f); true }
            Key.DirectionDown, Key.Minus, Key.NumPadSubtract -> { zoomBy(0.8f); true }
            Key.Zero, Key.NumPad0 -> { zoom = ZoomPan(); true }
            Key.One, Key.NumPad1 -> { zoomBy(actual / zoom.scale); true }
            Key.R -> { turns = (turns + if (e.isShiftPressed) 3 else 1) % 4; true }
            Key.F, Key.Enter, Key.NumPadEnter -> { app.nav.fullscreen = !app.nav.fullscreen; true }
            // 只有一张图时空格留给播放/暂停
            Key.Spacebar -> if (files.size > 1) { slide = !slide; true } else false
            Key.Escape -> { if (app.nav.fullscreen) app.nav.fullscreen = false else app.nav.back(); true }
            Key.Backspace -> { app.nav.back(); true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        val h: (KeyEvent) -> Boolean = { keys(it) }
        app.keyHandler = h
        onDispose { if (app.keyHandler === h) app.keyHandler = null; session.close() }
    }

    val file = files[i]
    val info = listOfNotNull(
        "${i + 1} / ${files.size}", pic?.takeIf { it.width > 0 }?.let { "${it.width} × ${it.height}" }, Format.size(file.size),
        if (fw > 0) "${(zoom.scale / actual * 100).roundToInt()}%" else null,
    ).joinToString(" · ")
    val buttons: @Composable () -> Unit = {
        TipButton(Icons.Rounded.FitScreen, if (zoom.zoomed) tr(MR.strings.fit_window_0) else tr(MR.strings.actual_size_1), enabled = fw > 0) { if (zoom.zoomed) zoom = ZoomPan() else zoomBy(actual / zoom.scale) }
        TipButton(Icons.AutoMirrored.Rounded.RotateRight, tr(MR.strings.rotate_r_the_file_isnt_changed)) { turns = (turns + 1) % 4 }
        if (files.size > 1) TipButton(if (slide) Icons.Rounded.Pause else Icons.Rounded.Slideshow, if (slide) tr(MR.strings.stop_slideshow_space) else tr(MR.strings.slideshow_space)) { slide = !slide }
        TipButton(Icons.Rounded.Folder, tr(MR.strings.show_in_folder)) { app.nav.fullscreen = false; app.reveal(root, file.path) }
        TipButton(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (full) tr(MR.strings.exit_full_screen_f) else tr(MR.strings.full_screen_f)) { app.nav.fullscreen = !app.nav.fullscreen }
    }

    Column(Modifier.fillMaxSize().background(if (full) Color.Black else MaterialTheme.colorScheme.surfaceContainerLowest)) {
        if (!full) TopBar(file.name, onBack = app.nav::back, subtitle = info) { buttons() }
        // 界面变化时系统也会补发“移动”事件，位置真的变了才算动了鼠标，否则控制栏永远藏不起来
        val lastPos = remember { arrayOf(Offset.Unspecified) }
        var press by remember { mutableStateOf<Offset?>(null) }
        var lastClick by remember { mutableStateOf(0L to Offset.Zero) }
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { box = it }
                .pointerHoverIcon(if (full && !controls) hiddenCursor else PointerIcon.Default)
                .onPointerEvent(PointerEventType.Move) { e ->
                    val c = e.changes.first()
                    if (c.position != lastPos[0]) { lastPos[0] = c.position; lastMove = System.currentTimeMillis() }
                    val p = press
                    if (p != null && e.buttons.isPrimaryPressed) { zoom = zoom.pan(c.position.x - p.x, c.position.y - p.y, fw, fh, bw, bh); press = c.position }
                }
                .onPointerEvent(PointerEventType.Press) { e ->
                    val c = e.changes.first()
                    if (c.isConsumed || !e.buttons.isPrimaryPressed) return@onPointerEvent // 点的是按钮
                    press = c.position
                    val now = System.currentTimeMillis()
                    val (t, at) = lastClick
                    if (now - t < 350 && abs(at.x - c.position.x) < 12 && abs(at.y - c.position.y) < 12) {
                        lastClick = 0L to Offset.Zero
                        toggleZoom(c.position - Offset(bw / 2, bh / 2))
                    } else lastClick = now to c.position
                }
                .onPointerEvent(PointerEventType.Release) { press = null }
                .onPointerEvent(PointerEventType.Scroll) { e ->
                    val c = e.changes.first()
                    if (comic && !e.keyboardModifiers.isCtrlPressed) scrolled(c.scrollDelta.x, c.scrollDelta.y)
                    else zoomBy(1.2f.pow(-c.scrollDelta.y), c.position - Offset(bw / 2, bh / 2))
                },
            contentAlignment = Alignment.Center,
        ) {
            val bmp = pic?.bitmap
            if (bmp != null) Canvas(Modifier.fillMaxSize()) {
                tick // 动图换帧时重画
                val img = bmp.asComposeImageBitmap()
                val w = fw * zoom.scale; val h = fh * zoom.scale
                // 旋转后的框对应到没转时的宽高
                val dw = if (turns % 2 == 0) w else h; val dh = if (turns % 2 == 0) h else w
                translate(size.width / 2 + zoom.x, size.height / 2 + zoom.y) {
                    rotate(turns * 90f, Offset.Zero) {
                        translate(-dw / 2, -dh / 2) {
                            drawImage(
                                img, dstOffset = IntOffset.Zero, dstSize = IntSize(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1)),
                                filterQuality = if (dw < bmp.width) FilterQuality.Medium else FilterQuality.High,
                            )
                        }
                    }
                }
            }
            else if (pic?.error != null) Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(Dimens.xxl)) {
                val fg = if (full) Color.White else MaterialTheme.colorScheme.onSurface
                Text(tr(MR.strings.cant_open_2, file.name), color = fg, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(pic.error, Modifier.padding(vertical = Dimens.md), color = fg.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                QuietButton({ session.retry() }) { Text(tr(MR.strings.retry)) }
            }
            else if (slow) CircularProgressIndicator()

            if (files.size > 1 && (!full || controls)) {
                @Composable
                fun side(next: Boolean) {
                    val on = if (next) i < files.lastIndex else i > 0
                    if (on) Box(
                        Modifier.align(if (next) Alignment.CenterEnd else Alignment.CenterStart).padding(Dimens.md).clip(CircleShape).background(Color(0x80000000))
                            .onPointerEvent(PointerEventType.Enter) { onBar = true }.onPointerEvent(PointerEventType.Exit) { onBar = false },
                    ) {
                        TipButton(
                            if (next) Icons.AutoMirrored.Rounded.KeyboardArrowRight else Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            if (next) tr(MR.strings.next_2) else tr(MR.strings.previous_2), Modifier.size(48.dp), tint = Color.White,
                        ) { go(if (next) i + 1 else i - 1) }
                    }
                    // 到头时按钮消失，鼠标离开的事件也就收不到了
                    else LaunchedEffect(Unit) { onBar = false }
                }
                side(false); side(true)
                if (before in files.indices) FilledTonalButton(
                    { go(before) },
                    Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.xl).onPointerEvent(PointerEventType.Enter) { onBar = true }.onPointerEvent(PointerEventType.Exit) { onBar = false },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xCC000000), contentColor = Color.White),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.padding(end = Dimens.sm).size(18.dp))
                    Text(tr(MR.strings.back_to_picture, before + 1))
                    DisposableEffect(Unit) { onDispose { onBar = false } }
                }
            }
            androidx.compose.animation.AnimatedVisibility(full && controls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xB0000000)).padding(horizontal = Dimens.md, vertical = Dimens.xs)
                        .onPointerEvent(PointerEventType.Enter) { onBar = true }.onPointerEvent(PointerEventType.Exit) { onBar = false },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TipButton(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.exit_full_screen_esc), tint = Color.White) { app.nav.fullscreen = false }
                    Column(Modifier.weight(1f).padding(start = Dimens.sm)) {
                        Text(file.name, color = Color.White, maxLines = 1)
                        Text(info, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) { buttons() }
                }
            }
        }
    }
}
