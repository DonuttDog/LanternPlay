package app.remoteplayer.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.i18n.*
import app.remoteplayer.playback.folder
import app.remoteplayer.storage.PlayMode
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.Motion
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.ui.theme.sharedCover
import app.remoteplayer.util.Format
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * 本层播放按钮行：「顺序播放」「随机播放」作用于当前这一层、按筛选显示出来的文件。
 * [resume] 是连续剧该接着看的那一集（「第 5 集」）：有它时主按钮是继续看，从头播放放旁边
 */
@Composable
fun LevelActions(resume: String?, onResume: () -> Unit, onPlayAll: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm),
        horizontalArrangement = Arrangement.spacedBy(Dimens.md), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (resume != null) {
            // 一行三个，英文比中文长：两边少留点空，免得把第几集挤没了
            val tight = PaddingValues(horizontal = Dimens.md)
            Button(onResume, Modifier.weight(1.3f).tag("folder-resume"), contentPadding = tight) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.padding(end = 6.dp)); Text(tr(MR.strings.continue__2, resume), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            QuietButton(onPlayAll, Modifier.weight(1f), contentPadding = tight) { Text(tr(MR.strings.from_the_start), maxLines = 1) }
            FilledTonalIconButton(
                onShuffle, colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Icon(Icons.Rounded.Shuffle, tr(MR.strings.shuffle), Modifier.size(Dimens.iconMd)) }
            return@Row
        }
        Button(onClick = onPlayAll, Modifier.weight(1f)) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.padding(end = 6.dp)); Text(tr(MR.strings.play_in_order))
        }
        QuietButton(onShuffle, Modifier.weight(1f)) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.padding(end = 6.dp).size(Dimens.iconMd)); Text(tr(MR.strings.shuffle))
        }
    }
}

/** 次要的按钮：灰底。橙色只留给主要的那一个 */
@Composable
fun QuietButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = androidx.compose.material3.ButtonDefaults.ContentPadding, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = FilledTonalButton(
    onClick, modifier, enabled = enabled, contentPadding = contentPadding, content = content,
    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
)

fun modeIcon(m: PlayMode): ImageVector = when (m) {
    PlayMode.SEQUENTIAL -> Icons.AutoMirrored.Rounded.TrendingFlat
    PlayMode.LOOP_ALL -> Icons.Rounded.Repeat
    PlayMode.LOOP_ONE -> Icons.Rounded.RepeatOne
    PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
}

/**
 * 左滑下一个、右滑上一个：[content] 跟着手指走，滑够四分之一（或甩一下）就换，不够就弹回。
 * [content] 收到的 Modifier 要加在跟着移动的那部分上。
 */
@Composable
fun SwipeToSkip(enabled: Boolean, modifier: Modifier = Modifier, content: @Composable (Modifier) -> Unit) {
    val playback = App.get().playback
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    val fling = with(LocalDensity.current) { 500.dp.toPx() }
    val far = with(LocalDensity.current) { 96.dp.toPx() } // 横屏很宽，四分之一太远
    Box(
        modifier.clipToBounds().onSizeChanged { width = it.width.coerceAtLeast(1) }.draggable(
            rememberDraggableState { d -> scope.launch { offset.snapTo(offset.value + d) } }, Orientation.Horizontal, enabled,
            onDragStopped = { v ->
                val x = offset.value
                if (abs(x) > minOf(width / 4f, far) || abs(v) > fling && x * v > 0) {
                    val dir = if (x < 0) -1 else 1
                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    offset.animateTo(dir * width.toFloat(), tween(120))
                    if (dir < 0) playback.next() else playback.previous(restart = false)
                    offset.snapTo(-dir * width * 0.6f)
                }
                offset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
            },
        ),
    ) {
        content(Modifier.graphicsLayer { translationX = offset.value; alpha = 1f - 0.5f * (abs(offset.value) / width).coerceIn(0f, 1f) })
    }
}

/** 播放条的封面：歌是封面，视频是缩略图；私密库锁着时只显示「私」 */
@Composable
fun BarCover(cur: app.remoteplayer.playback.QueueItem, artwork: Any?, masked: Boolean, size: androidx.compose.ui.unit.Dp, shape: androidx.compose.ui.graphics.Shape) {
    val app = App.get()
    when {
        masked -> CoverArt(tr(MR.strings.p), null, size, shape = shape)
        cur.isVideo -> VideoThumb(cur.root, cur.file.path, null, Modifier.width(size * 16 / 9), shape = shape)
        else -> CoverArt(cur.title, artwork ?: app.repo.coverModel(cur.root, cur.file.path), size, shape = shape)
    }
}

/**
 * 底部播放条：正在放的歌或视频。点开是播放页，左右滑动换上一个 / 下一个。
 * 首页（[showPrivate] = false）从不显示私密库的；开了「藏起私密库」且锁着时，别的页面也不显示。
 * 浮在底部的胶囊，两端叫法、颜色都一样；封面取色只用在放歌页。
 */
@Composable
fun MiniPlayer(showPrivate: Boolean = true, onOpen: () -> Unit) {
    val app = App.get()
    val playback = app.playback
    val s by playback.ui.collectAsState()
    val t = LocalTiming.current
    // 记住最后一项，播放条收起的动画里还能画出来
    val priv = privateNow()
    val now = s.current?.takeUnless { priv.isPrivate(it.root.key, it.file.path) && (!showPrivate || priv.concealed) }
    var last by remember { mutableStateOf(now) }
    if (now != null) last = now
    AnimatedVisibility(
        now != null,
        enter = if (t.hero == 0) EnterTransition.None else slideInVertically(tween(t.hero, easing = Motion.decelerate)) { it } + fadeIn(tween(t.quick)),
        exit = if (t.hero == 0) ExitTransition.None else slideOutVertically(tween(t.nav)) { it } + fadeOut(tween(t.nav)),
    ) {
        val cur = last ?: return@AnimatedVisibility
        // 锁上以后，播放条上也不露出名字和画面
        val masked = priv.hidden(cur.root.key, cur.file.path)
        if (priv.isPrivate(cur.root.key, cur.file.path) && !masked) ShieldScreen()
        Bar(cur, s, masked, onOpen)
    }
}

@Composable
private fun Bar(cur: app.remoteplayer.playback.QueueItem, s: app.remoteplayer.playback.PlaybackUi, masked: Boolean, onOpen: () -> Unit) {
    val app = App.get()
    val playback = app.playback
    val time = playback.time.collectAsState()
    val bg by app.settings.videoBackgroundAudio.state.collectAsState()
    val store by app.store.data.collectAsState()
    val watched = store.history.watched
    val cs = MaterialTheme.colorScheme
    val progress = { time.value.let { if (it.durationMs > 0) (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) else 0f } }
    Surface(
        color = cs.surfaceContainerHigh, shape = Pill, shadowElevation = 10.dp,
        modifier = Modifier.navigationBarsPadding().padding(start = Dimens.md, end = Dimens.md, bottom = Dimens.sm).fillMaxWidth().tag("mini-player"),
    ) {
        Column {
            SwipeToSkip(enabled = s.queue.size > 1, Modifier.fillMaxWidth().clickable(onClickLabel = tr(MR.strings.open_the_player), onClick = onOpen)) { moving ->
                Row(
                    Modifier.fillMaxWidth().padding(start = Dimens.sm, end = Dimens.xs, top = Dimens.sm, bottom = Dimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.weight(1f).clipToBounds().then(moving), verticalAlignment = Alignment.CenterVertically) {
                        val coverShape = if (cur.isVideo) MaterialTheme.shapes.small else Pill
                        Box(Modifier.sharedCover(cur.uid.takeIf { !masked && !cur.isVideo })) {
                            BarCover(cur, s.artwork, masked, 46.dp, coverShape)
                        }
                        Column(Modifier.padding(start = Dimens.md).weight(1f)) {
                            Text(if (masked) tr(MR.strings.private_content) else if (cur.isVideo) Format.videoTitle(cur.title) else cur.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val line by playback.currentLyricLine.collectAsState()
                            Text(
                                when {
                                    masked -> tr(MR.strings.tap_to_unlock)
                                    cur.isVideo -> if (s.isPlaying) tr(MR.strings.sound_only_tap_to_watch) else if (cur.itemKey in watched) tr(MR.strings.finished) else tr(MR.strings.tap_to_keep_watching)
                                    // 间奏的空行显示 ♪（和桌面歌词一样），没有歌词时显示文件夹
                                    else -> line?.let { l -> l.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() } ?: "♪" } ?: cur.folder
                                },
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (!masked && !cur.isVideo && line != null) cs.primary else cs.onSurfaceVariant,
                            )
                        }
                    }
                    // 不许后台放声音时，视频只能回到画面里继续
                    val toggle = { if (cur.isVideo && !s.isPlaying && !bg) { playback.playWhenShown(); onOpen() } else playback.togglePlay() }
                    val icon = if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
                    val label = if (s.isPlaying) tr(MR.strings.pause) else tr(MR.strings.play)
                    FilledIconButton(onClick = toggle, Modifier.size(46.dp)) { Icon(icon, label) }
                    Spacer(Modifier.width(Dimens.sm)) // 想暂停按偏了，不要换掉
                    IconButton(onClick = { playback.next() }) { Icon(Icons.Rounded.SkipNext, tr(MR.strings.next)) }
                    Spacer(Modifier.width(Dimens.xs))
                }
            }
            LinearProgressIndicator(
                progress, Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(2.dp),
                trackColor = cs.primary.copy(alpha = 0.2f), drawStopIndicator = {}, gapSize = 0.dp,
            )
        }
    }
}
