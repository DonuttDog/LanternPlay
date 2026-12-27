package app.remoteplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import app.remoteplayer.desktop.win.Win32
import app.remoteplayer.i18n.*
import app.remoteplayer.music.lyricbar.Presets
import app.remoteplayer.util.Format
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import java.awt.GraphicsEnvironment
import app.remoteplayer.data.PrivateAllow

/**
 * 桌面歌词：透明、无边框、置顶、不出现在任务栏、不抢焦点。
 * 平时锁定（鼠标穿透，不挡下面的窗口和游戏）；要移动时解锁，15 秒没动它就自动锁回去。
 * 暂停、轮到视频、别的程序全屏时自动隐藏。
 */
@OptIn(ExperimentalComposeUiApi::class, FlowPreview::class)
@Composable
fun DesktopLyrics(app: AppState) {
    val data by app.store.data.collectAsState()
    val prefs = data.desk
    val ui by app.playback.ui.collectAsState()
    val st by app.playback.state.collectAsState()
    if (!prefs.enabled || (ui.current == null && prefs.locked)) return
    // 私密库的歌默认不显示桌面歌词
    val priv by app.privacy.state.collectAsState()
    if (ui.current?.let { priv.blocks(it.root.key, it.file.path, PrivateAllow.DESKTOP_LYRICS) } == true) return

    val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val size = DpSize(prefs.width.dp, (prefs.sizeSp * (if (prefs.twoLines) 2 else 1) * 1.6 + 40).dp)
    val state = rememberWindowState(
        // 记住的位置不在任何屏幕上（拔了副屏、改了分辨率）时回到默认位置，免得找不回来
        position = if (prefs.placed && onSomeScreen(prefs.x, prefs.y))
            WindowPosition(prefs.x.dp, prefs.y.dp)
        else WindowPosition(((screen.width - prefs.width) / 2).dp, (screen.height - 180).dp),
        size = size,
    )
    LaunchedEffect(size) { state.size = size }
    LaunchedEffect(state) {
        snapshotFlow { state.position }.debounce(500).collect { p ->
            if (p is WindowPosition.Absolute) {
                app.store.update { it.copy(desk = it.desk.copy(x = p.x.value.toInt(), y = p.y.value.toInt())) }
            }
        }
    }

    var awt by remember { mutableStateOf<java.awt.Component?>(null) }
    // 别的程序全屏时隐藏；这时按快捷键说明用户就是想看，于是一直显示到退出全屏
    var full by remember { mutableStateOf(false) }
    LaunchedEffect(prefs.hideOnFullscreen) {
        full = false
        while (prefs.hideOnFullscreen) {
            full = runCatching { Win32.foreignFullscreen(awt) }.getOrDefault(false)
            if (!full) app.lyricsForced = false
            delay(1000)
        }
    }
    var paused by remember { mutableStateOf(st.paused) }
    LaunchedEffect(st.paused, prefs.hideWhenPaused) {
        if (st.paused) delay(1500) // 切歌瞬间不闪
        paused = st.paused && prefs.hideWhenPaused
    }
    val show = !prefs.locked || (!paused && ui.current?.isVideo != true && (!full || app.lyricsForced))
    LaunchedEffect(show) { app.lyricsShowing = show }
    DisposableEffect(Unit) { onDispose { app.lyricsShowing = false } }

    fun lock() = app.store.update { it.copy(desk = it.desk.copy(locked = true)) }

    Window(
        onCloseRequest = { app.store.update { it.copy(desk = it.desk.copy(enabled = false)) } },
        state = state, title = tr(MR.strings.desktop_lyrics), undecorated = true, transparent = true, visible = show,
        resizable = false, alwaysOnTop = true, focusable = false,
    ) {
        LaunchedEffect(Unit) { awt = window }
        LaunchedEffect(prefs.locked, show) { if (window.isDisplayable) runCatching { Win32.setClickThrough(window, prefs.locked) } }
        var hover by remember { mutableStateOf(false) }
        LaunchedEffect(prefs.locked, hover, state.position, prefs.sizeSp) {
            if (!prefs.locked && !hover) { delay(15_000); lock() }
        }
        val preset = Presets.all.firstOrNull { it.id == prefs.presetId } ?: Presets.CLASSIC
        val editing = !prefs.locked
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        editing -> Color(0xB0101320)
                        preset.bgAlpha > 0 -> Color.Black.copy(alpha = preset.bgAlpha / 100f)
                        else -> Color.Transparent
                    },
                )
                .then(if (editing) Modifier.border(2.dp, Color(0xFFB8C3FF), RoundedCornerShape(12.dp)) else Modifier)
                .onPointerEvent(PointerEventType.Enter) { hover = true }
                .onPointerEvent(PointerEventType.Exit) { hover = false },
        ) {
            WindowDraggableArea(Modifier.fillMaxSize()) {
                val lyrics = ui.lyrics
                val idx = lyrics?.takeIf { it.synced }?.indexAt(st.posMs) ?: -1
                // 间奏的空行显示 ♪，不跳回歌名；还没到第一句或没有歌词时显示歌名
                val cur = lyrics?.lines?.getOrNull(idx)?.text?.let { it.ifBlank { "♪" } }
                    ?: ui.current?.let { it.file.title } ?: tr(MR.strings.desktop_lyrics_will_show_here)
                val next = lyrics?.lines?.getOrNull(idx + 1)?.text.orEmpty()
                Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    OutlinedLine(cur, prefs.sizeSp, Color(preset.fill), Color(preset.stroke), preset.strokeDp, alpha = 1f)
                    if (prefs.twoLines && next.isNotBlank()) {
                        OutlinedLine(next, (prefs.sizeSp * 0.78f).toInt(), Color(preset.fill), Color(preset.stroke), preset.strokeDp, alpha = 0.7f)
                    }
                }
            }
            if (editing) {
                Text(tr(MR.strings.drag_to_where_you_want_it_then_click), Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 6.dp), color = Color.White, fontSize = 12.sp)
                Row(Modifier.align(Alignment.TopEnd), verticalAlignment = Alignment.CenterVertically) {
                    fun desk(f: (app.remoteplayer.desktop.storage.DeskLyricsPrefs) -> app.remoteplayer.desktop.storage.DeskLyricsPrefs) = app.store.update { it.copy(desk = f(it.desk)) }
                    IconButton({ desk { it.copy(sizeSp = (it.sizeSp - 2).coerceAtLeast(16)) } }, Modifier.size(32.dp)) { Icon(Icons.Rounded.TextDecrease, tr(MR.strings.smaller), tint = Color.White) }
                    IconButton({ desk { it.copy(sizeSp = (it.sizeSp + 2).coerceAtMost(64)) } }, Modifier.size(32.dp)) { Icon(Icons.Rounded.TextIncrease, tr(MR.strings.larger), tint = Color.White) }
                    IconButton({
                        val i = Presets.all.indexOfFirst { it.id == preset.id }
                        desk { it.copy(presetId = Presets.all[(i + 1) % Presets.all.size].id) }
                    }, Modifier.size(32.dp)) { Icon(Icons.Rounded.Palette, tr(MR.strings.change_colors), tint = Color.White) }
                    TextButton({ lock() }) { Text(tr(MR.strings.done_3), color = Color.White) }
                }
            }
        }
    }
}

/** 带描边的一行歌词：先画轮廓再画填充 */
@Composable
private fun OutlinedLine(text: String, sizeSp: Int, fill: Color, stroke: Color, strokeDp: Int, alpha: Float) {
    val base = TextStyle(fontSize = sizeSp.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Box(Modifier.fillMaxWidth()) {
        if (strokeDp > 0) {
            Text(
                text, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = base.copy(color = stroke.copy(alpha = alpha), drawStyle = Stroke(width = strokeDp * 2.5f)),
            )
        }
        Text(text, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = base.copy(color = fill.copy(alpha = alpha)))
    }
}
