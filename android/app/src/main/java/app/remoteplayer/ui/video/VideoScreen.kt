package app.remoteplayer.ui.video

import app.remoteplayer.i18n.*
import app.remoteplayer.playback.MIXED_QUEUE
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.areStatusBarsVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.remoteplayer.App
import app.remoteplayer.playback.folder
import app.remoteplayer.playback.Storyboard
import app.remoteplayer.storage.PlayMode
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.storage.VideoOrientation
import app.remoteplayer.playback.SleepTimer
import app.remoteplayer.ui.QueueSheet
import app.remoteplayer.ui.SleepDialog
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.OverlayCard
import app.remoteplayer.ui.components.OverlayPill
import app.remoteplayer.ui.components.OverlayTextButton
import app.remoteplayer.ui.components.SeekBar
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.components.modeIcon
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.Motion
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.util.Format
import app.remoteplayer.util.Notice
import app.remoteplayer.util.SpeedGesture
import dev.icerock.moko.resources.StringResource
import kotlin.math.abs
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private enum class Fit(val mode: Int, private val titleText: StringResource) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, MR.strings.fit),
    FILL(AspectRatioFrameLayout.RESIZE_MODE_FILL, MR.strings.stretch),
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, MR.strings.crop_to_fill);

    val title get() = tr(titleText)
}

/** 手势过程中显示在屏幕中间的提示 */
internal sealed interface Feedback {
    data class Speed(val state: SpeedGesture.State) : Feedback
    data class Seek(val targetMs: Long, val deltaMs: Long, val durationMs: Long) : Feedback
    /** 双击两侧：一共跳了多少（往回为负）；[atStart]：已经退到开头 */
    data class Skip(val totalMs: Long, val atStart: Boolean) : Feedback
    data class Level(val brightness: Boolean, val value: Float) : Feedback
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoScreen(onBack: () -> Unit) {
    val app = App.get()
    val s = app.playback
    val activity = LocalActivity.current ?: return
    val ui by s.ui.collectAsState()
    val ctx = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val stepDp by app.settings.speedStepDp.state.collectAsState()
    val lockDp by app.settings.speedLockDp.state.collectAsState()
    val seekSec by app.settings.seekStepSec.state.collectAsState()
    val bgAudio by app.settings.videoBackgroundAudio.state.collectAsState()

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var fit by remember { mutableStateOf(Fit.FIT) }
    val feedbackState = remember { mutableStateOf<Feedback?>(null) }
    var feedback by feedbackState
    var orientMenu by remember { mutableStateOf(false) }
    var fitMenu by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    val sleep by s.sleep.collectAsState()
    var queueSheet by remember { mutableStateOf(false) }
    val item = ui.current
    val file = item?.file

    // 锁着时队列里还有私密库的：列表名可能就是它们那个文件夹的，不显示
    val priv = privateNow()
    val queueName = if (ui.queue.items.any { priv.hidden(it.root.key, it.file.path) }) "" else if (ui.folderName == MIXED_QUEUE) tr(MR.strings.queue) else ui.folderName

    // ---- 画中画小窗（见 Pip.kt）：小窗里只显示画面 ----
    val inPip = rememberInPip()
    val autoPip by app.settings.videoAutoPip.state.collectAsState()
    // 私密库的视频默认不能开小窗：小窗浮在其他 App 上面，旁边的人看得到（隐私设置里可以放开）
    val pipOk = remember(item, priv) { Pip.supported(ctx) && (item == null || !priv.blocks(item.root.key, item.file.path, PrivateAllow.PIP)) }
    val wantAutoPip = pipOk && autoPip && ui.isPlaying
    val vs = ui.videoSize
    /** 播放器在窗口里的位置，变小窗的动画用 */
    var viewBounds by remember { mutableStateOf<IntArray?>(null) }
    fun pipParams() = Pip.params(ctx, vs.width, vs.height, vs.pixelWidthHeightRatio, ui.isPlaying, seekSec, wantAutoPip, viewBounds)
    if (Pip.supported(ctx)) {
        // 比例、按钮图标（播放 / 暂停）、自动进小窗都挂在窗口参数上，变了就更新
        LaunchedEffect(pipOk, wantAutoPip, ui.isPlaying, vs, seekSec, viewBounds?.toList()) {
            if (pipOk) runCatching { activity.setPictureInPictureParams(pipParams()) } else Pip.disableAuto(activity)
        }
        // 小窗的设置是全局的：新的播放页可能比旧的先出现，旧的离开时只清自己设的（小窗里的按钮在 PlayerScreen 接收）
        val token = remember { Any() }
        SideEffect { Pip.owner = token; Pip.onLeave = if (wantAutoPip) ({ Pip.enter(activity, pipParams()) }) else null }
        DisposableEffect(activity) {
            onDispose { if (Pip.owner === token) { Pip.owner = null; Pip.onLeave = null; Pip.disableAuto(activity) } }
        }
    }
    fun touch() { lastInteraction = System.currentTimeMillis() }
    val orientation by app.settings.videoOrientation.state.collectAsState()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    VideoWindow(activity, orientation, ui.videoSize)
    val gesture = remember { SpeedGesture(stepPx = 1f, lockPx = 1f) }
    val lockedSpeedState = remember { mutableFloatStateOf(1f) }
    var lockedSpeed by lockedSpeedState
    var speedHint by remember { mutableStateOf(false) }
    var doubleTapFlash by remember { mutableIntStateOf(0) }
    val sb by s.storyboard.collectAsState()
    val subSize by app.settings.subSize.state.collectAsState()
    val subColor by app.settings.subColor.state.collectAsState()
    val subBack by app.settings.subBack.state.collectAsState()
    val subBottom by app.settings.subBottomPct.state.collectAsState()
    val subEmbedded by app.settings.subEmbedded.state.collectAsState()
    // 防误触锁：锁定后隐藏控制、关闭手势，点屏幕只出现解锁按钮（3 秒后隐藏）
    var locked by remember { mutableStateOf(false) }
    var unlockVisible by remember { mutableStateOf(false) }
    var unlockTick by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<VideoPanel?>(null) }
    // 双指缩放 1–4 倍，可平移
    val zoomState = remember { mutableFloatStateOf(1f) }
    var zoom by zoomState
    val panState = remember { mutableStateOf(Offset.Zero) }
    var pan by panState
    LaunchedEffect(unlockTick) { if (unlockVisible) { delay(3000); unlockVisible = false } }
    gesture.stepPx = with(density) { stepDp.dp.toPx() }
    gesture.lockPx = with(density) { lockDp.dp.toPx() }

    // 播放时控制栏 4 秒无操作自动隐藏
    LaunchedEffect(controlsVisible, lastInteraction, ui.isPlaying, panel != null || orientMenu || fitMenu || queueSheet) {
        if (controlsVisible && ui.isPlaying && panel == null && !orientMenu && !fitMenu && !queueSheet) {
            delay(4000)
            controlsVisible = false
        }
    }
    // 换了一个视频：画面缩放还原，按住锁定的倍速沿用
    LaunchedEffect(item?.uid) { zoom = 1f; pan = Offset.Zero }
    BackHandler(panel != null) { panel = null; touch() }
    BackHandler(locked) { AppMessages.show(tr(MR.strings.the_screen_is_locked_tap_the_lock_icon)); unlockVisible = true; unlockTick++ }

    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    val gestures = remember {
        VideoGestureEnv(
            playback = s, speed = gesture, view = view, activity = activity, audio = audio, maxVol = maxVol,
            zoom = zoomState, pan = panState, feedback = feedbackState, lockedSpeed = lockedSpeedState,
            blocked = { locked || panel != null },
            onBlockedTap = { if (locked) { unlockVisible = true; unlockTick++ } else { panel = null; lastInteraction = System.currentTimeMillis() } },
            onSpeedStart = {
                speedHint = app.settings.speedHintShown.value < 3
                if (speedHint) app.settings.speedHintShown.set(app.settings.speedHintShown.value + 1)
            },
            skipStepMs = { app.settings.seekStepSec.value * 1000L },
            onDoubleTap = { s.togglePlay(); doubleTapFlash++ },
            onTap = { controlsVisible = !controlsVisible; lastInteraction = System.currentTimeMillis() },
            onSought = { from, to ->
                // 滑错了一下就是好几分钟：几秒内可以回去（换了一集就不回了）
                val item = s.current
                if (kotlin.math.abs(to - from) >= 5_000) AppMessages.show(Notice(tr(MR.strings.jumped_to, Format.time(to)), tr(MR.strings.back_to, Format.time(from))) { if (s.current == item) s.seekTo(from) })
            },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize().tag("video").background(Color.Black)) {
        val narrow = maxWidth < 600.dp
        // 控制栏出现时，浮在上面的提示往下让
        val topGap = when { !controlsVisible || locked -> Dimens.md; else -> 64.dp }
        val lockAt = if (narrow) Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(end = Dimens.md, bottom = 136.dp)
        else Modifier.align(Alignment.CenterStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = Dimens.md)
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    player = s.player
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            onRelease = { it.player = null },
            update = { pv ->
                pv.keepScreenOn = ui.isPlaying
                pv.resizeMode = if (inPip) Fit.FIT.mode else fit.mode
                pv.subtitleView?.let { applySubtitleStyle(it, subSize, subColor, subBack, subBottom, subEmbedded) }
            },
            modifier = Modifier.fillMaxSize().onGloballyPositioned { c ->
                if (!inPip) c.boundsInWindow().let { b -> viewBounds = intArrayOf(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()) }
            }.graphicsLayer {
                val z = if (inPip) 1f else zoom
                scaleX = z; scaleY = z; translationX = if (inPip) 0f else pan.x; translationY = if (inPip) 0f else pan.y
            },
        )

        if (inPip) {
            if (!pipOk) {
                // 小窗里放到了不许开小窗的私密视频：遮住画面并暂停
                LaunchedEffect(Unit) { s.pause() }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Text(tr(MR.strings.private_content), color = Overlay.contentDim, style = MaterialTheme.typography.labelLarge)
                }
            }
            return@BoxWithConstraints
        }

        // ---------------- 手势层（见 VideoGestures.kt） ----------------
        Box(Modifier.fillMaxSize().pointerInput(Unit) { videoGestures(gestures) })

        // 控制栏开着时转圈画在播放按钮的位置上，不和按钮叠在一起
        val controls = controlsVisible && !locked && panel == null
        if (ui.buffering && feedback == null && !controls && ui.error == null) Buffering(Modifier.align(Alignment.Center))

        // 锁定的倍速标记：点一下恢复 1×
        if (lockedSpeed != 1f && feedback == null) {
            OverlayPill(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = topGap),
                onClick = { gesture.reset(); lockedSpeed = 1f; s.setSpeed(1f) },
            ) {
                Icon(Icons.Rounded.Lock, null, Modifier.size(Dimens.iconSm), tint = Overlay.content)
                Text(tr(MR.strings.locked_tap_to_go_back_to_normal, SpeedGesture.label(lockedSpeed)), color = Overlay.content, style = MaterialTheme.typography.labelLarge)
            }
        }

        // 按住倍速的提示放在顶部，小而不挡画面；其他手势提示仍在中间
        (feedback as? Feedback.Speed)?.let { SpeedIndicator(it.state, speedHint, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = topGap)) }
        feedback?.takeIf { it !is Feedback.Speed && it !is Feedback.Skip }?.let { FeedbackOverlay(it, sb, Modifier.align(Alignment.Center)) }
        // 双击两侧的提示出在点的那一侧，中间的画面不挡
        (feedback as? Feedback.Skip)?.let { f ->
            LaunchedEffect(f) { delay(GestureMath.SKIP_AGAIN_MS); if (feedback === f) feedback = null }
            val back = f.totalMs < 0
            OverlayPill(Modifier.align(if (back) Alignment.CenterStart else Alignment.CenterEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = Dimens.xl).tag("video-skip")) {
                Icon(if (back) Icons.Rounded.FastRewind else Icons.Rounded.FastForward, null, Modifier.size(Dimens.iconMd), tint = Overlay.content)
                Text(if (f.atStart) tr(MR.strings.at_the_start) else (abs(f.totalMs) / 1000).let { n -> if (back) tr(MR.strings.s_2, n) else tr(MR.strings.s_3, n) }, color = Overlay.content, style = MaterialTheme.typography.labelLarge)
            }
        }

        // 缩放后的「还原」
        if (zoom > 1f && !locked) {
            OverlayPill(
                Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = topGap, end = Dimens.lg),
                onClick = { zoom = 1f; pan = Offset.Zero },
            ) {
                Icon(Icons.Rounded.ZoomOutMap, null, Modifier.size(Dimens.iconSm), tint = Overlay.content)
                Text(tr(MR.strings.reset_2, "%.1f".format(zoom)), color = Overlay.content, style = MaterialTheme.typography.labelLarge)
            }
        }

        if (ui.error != null) Box(Modifier.fillMaxSize().background(Overlay.scrimMedium))

        // ---------------- 控制栏 ----------------
        AnimatedVisibility(controls, enter = Motion.overlayIn(LocalTiming.current), exit = Motion.overlayOut(LocalTiming.current), modifier = Modifier.fillMaxSize()) {
            // 整个画面压暗一点，雪景、白底的画面上白色按钮也看得清
            Box(Modifier.fillMaxSize().background(Overlay.scrimPicture)) {
                // 常用的几个带名字，放在进度条下面，拇指够得着；其余的收在「更多」里
                val actions: @Composable RowScope.() -> Unit = {
                    val m = if (narrow) Modifier.weight(1f) else Modifier
                    VideoAction(null, if (ui.speed == 1f) tr(MR.strings.speed) else tr(MR.strings.speed_2, SpeedGesture.label(ui.speed)), m, narrow, mark = SpeedGesture.label(ui.speed), on = ui.speed != 1f) { panel = VideoPanel.SPEED }
                    // 有外挂/内封字幕或多条音轨时显示：面板里可换音轨、选字幕、调延迟
                    val hasSubs = file?.subs?.isNotEmpty() == true || ui.textTracks.isNotEmpty()
                    if (hasSubs || ui.audioTracks.size > 1) {
                        VideoAction(if (ui.subtitlesOn && hasSubs) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff, if (hasSubs) tr(MR.strings.subtitles_2) else tr(MR.strings.audio), m, narrow, desc = tr(MR.strings.audio_and_subtitles)) { panel = VideoPanel.TRACKS }
                    }
                    Box(m, contentAlignment = Alignment.Center) {
                        VideoAction(Icons.Rounded.AspectRatio, tr(MR.strings.picture_2), if (narrow) Modifier.fillMaxWidth() else Modifier, narrow, desc = tr(MR.strings.picture_size), on = fit != Fit.FIT) { fitMenu = true }
                        DropdownMenu(fitMenu, { fitMenu = false; touch() }) {
                            Fit.entries.forEach { o ->
                                DropdownMenuItem(
                                    text = { Text(o.title) },
                                    leadingIcon = { if (o == fit) Icon(Icons.Rounded.Check, null) },
                                    onClick = { fit = o; zoom = 1f; pan = Offset.Zero; fitMenu = false; touch() },
                                )
                            }
                        }
                    }
                    Box(m, contentAlignment = Alignment.Center) {
                        val fixed = orientation == VideoOrientation.PORTRAIT || orientation == VideoOrientation.LANDSCAPE
                        VideoAction(if (fixed) Icons.Rounded.ScreenLockRotation else Icons.Rounded.ScreenRotation, if (landscape) tr(MR.strings.portrait) else tr(MR.strings.landscape), if (narrow) Modifier.fillMaxWidth() else Modifier, narrow, desc = tr(MR.strings.screen_direction, orientation.title), onLongClick = { orientMenu = true }) {
                            touch()
                            val to = if (landscape) VideoOrientation.PORTRAIT else VideoOrientation.LANDSCAPE
                            app.settings.videoOrientation.set(to)
                            AppMessages.show(tr(MR.strings.press_and_hold_the_button_to_change_it, to.title))
                        }
                        DropdownMenu(orientMenu, { orientMenu = false; touch() }) {
                            VideoOrientation.entries.forEach { o ->
                                DropdownMenuItem(
                                    text = { Text(o.title) },
                                    leadingIcon = { if (o == orientation) Icon(Icons.Rounded.Check, null) },
                                    onClick = { app.settings.videoOrientation.set(o); orientMenu = false; touch() },
                                )
                            }
                        }
                    }
                    if (ui.queue.size > 1) VideoAction(Icons.AutoMirrored.Rounded.QueueMusic, tr(MR.strings.queue_2), m, narrow, desc = tr(MR.strings.queue)) { queueSheet = true }
                }
                // 顶部
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Overlay.scrimMedium, Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = Dimens.xs, vertical = Dimens.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OverlayIcon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back), onClick = onBack)
                    Column(Modifier.weight(1f).padding(horizontal = Dimens.xs)) {
                        Text(file?.let { Format.videoTitle(it.title) } ?: "", color = Overlay.content, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        val left = sleepLabel(sleep)
                        Text(
                            listOfNotNull(
                                queueName.ifEmpty { item?.folder ?: "" }.ifEmpty { null },
                                if (ui.queue.size > 1) "${ui.queue.index + 1}/${ui.queue.size}" else null,
                                when { ui.quality > 0 -> "${if (ui.autoQuality) tr(MR.strings.auto) else tr(MR.strings.data_saver)} ${if (ui.quality == 1) "720p" else "480p"}"; ui.transcoding -> tr(MR.strings.pc_is_converting); else -> null },
                                left,
                            ).joinToString(" · "),
                            color = Overlay.contentDim, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (pipOk) OverlayIcon(Icons.Rounded.PictureInPictureAlt, tr(MR.strings.mini_player)) { touch(); Pip.enter(activity, pipParams()) }
                    OverlayIcon(Icons.Rounded.MoreVert, tr(MR.strings.more)) { panel = VideoPanel.MORE }
                }
                // 锁屏：横屏在左侧中间；竖屏那里会压住中间的按钮，放右下
                Box(lockAt) {
                    OverlayIcon(Icons.Rounded.LockOpen, tr(MR.strings.lock_screen)) {
                        locked = true; panel = null; unlockVisible = true; unlockTick++
                        AppMessages.show(tr(MR.strings.locked_touches_are_ignored))
                    }
                }
                // 中间；手势提示出来时让位
                if ((feedback == null || feedback is Feedback.Skip) && ui.error == null) Row(
                    Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) Dimens.md else Dimens.xl),
                ) {
                    // 只有一个视频时，上一个 / 下一个没有用
                    val many = ui.queue.size > 1
                    // 离后退、快进远一点：按偏了会换掉正在看的这一个
                    val apart = if (narrow) ((this@BoxWithConstraints.maxWidth - 360.dp) / 2).coerceIn(0.dp, 24.dp) else Dimens.xl
                    if (many) Box(Modifier.padding(end = apart)) { CenterButton(Icons.Rounded.SkipPrevious, tr(MR.strings.previous), 36.dp) { s.previous(); touch() } }
                    CenterButton(when (seekSec) { 5 -> Icons.Rounded.Replay5; 10 -> Icons.Rounded.Replay10; 30 -> Icons.Rounded.Replay30; else -> Icons.Rounded.Replay }, trn(MR.plurals.back_seconds, seekSec, seekSec), 38.dp) { s.seekBy(-seekSec * 1000L); touch() }
                    if (ui.buffering) Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) { Buffering() }
                    else CenterButton(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ui.isPlaying) tr(MR.strings.pause) else tr(MR.strings.play), 64.dp, 80.dp) { s.togglePlay(); touch() }
                    CenterButton(when (seekSec) { 5 -> Icons.Rounded.Forward5; 10 -> Icons.Rounded.Forward10; 30 -> Icons.Rounded.Forward30; else -> Icons.Rounded.FastForward }, trn(MR.plurals.forward_seconds_2, seekSec, seekSec), 38.dp) { s.seekBy(seekSec * 1000L); touch() }
                    if (many) Box(Modifier.padding(start = apart)) { CenterButton(Icons.Rounded.SkipNext, tr(MR.strings.next), 36.dp) { s.next(); touch() } }
                }
                // 底部：进度条，下面一排常用功能
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Overlay.scrimStrong)))
                        .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = Dimens.lg).padding(bottom = Dimens.xs),
                ) {
                    val time by s.time.collectAsState()
                    SeekBar(
                        time.positionMs, time.durationMs, onSeek = { s.seekTo(it) }, overlay = true, inline = true,
                        onDrag = { touch() },
                        preview = { ms ->
                            Column(
                                Modifier.clip(MaterialTheme.shapes.small).background(Overlay.scrimStrong).padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                StoryboardFrame(sb, ms, Modifier.width(176.dp).clip(MaterialTheme.shapes.extraSmall))
                                Text(Format.time(ms), color = Overlay.content, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = Dimens.sm, vertical = 2.dp))
                            }
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (narrow) Arrangement.Start else Arrangement.spacedBy(Dimens.xs, Alignment.End), content = actions,
                    )
                }
            }
        }

        // 锁定时的解锁按钮
        AnimatedVisibility(locked && unlockVisible, enter = Motion.overlayIn(LocalTiming.current), exit = Motion.overlayOut(LocalTiming.current), modifier = lockAt) {
            Box(Modifier.clip(CircleShape).background(Overlay.scrimMedium)) {
                OverlayIcon(Icons.Rounded.Lock, tr(MR.strings.unlock)) {
                    locked = false; unlockVisible = false; controlsVisible = true; lastInteraction = System.currentTimeMillis()
                }
            }
        }

        if (showSleep) SleepDialog(onDismiss = { showSleep = false })
        // 收起的动画里还要画着刚才那块
        var shown by remember { mutableStateOf(VideoPanel.MORE) }
        panel?.let { shown = it }
        // 倍速、字幕、更多：竖屏从底部出来，横屏从右边出来
        val slide = LocalTiming.current.nav
        AnimatedVisibility(
            panel != null && !locked, Modifier.align(if (narrow) Alignment.BottomCenter else Alignment.CenterEnd),
            enter = if (slide == 0) EnterTransition.None else if (narrow) slideInVertically(tween(slide, easing = Motion.decelerate)) { it } else slideInHorizontally(tween(slide, easing = Motion.decelerate)) { it },
            exit = if (slide == 0) ExitTransition.None else if (narrow) slideOutVertically(tween(slide)) { it } else slideOutHorizontally(tween(slide)) { it },
        ) {
            PanelShell(shown.title, narrow, onClose = { panel = null; touch() }) {
                when (shown) {
                    VideoPanel.SPEED -> SpeedChoices(ui.speed) { sp -> gesture.reset(); lockedSpeed = sp; s.setSpeed(sp); panel = null; touch() }
                    VideoPanel.TRACKS -> TrackSettings(
                        ui, subSize, canDelay = file?.subs?.isNotEmpty() == true,
                        onToggle = { s.setSubtitles(!ui.subtitlesOn) },
                        onOffset = { s.setSubOffset(it) },
                        onSize = { app.settings.subSize.set(it) },
                        onTrack = { type, t -> s.selectTrack(type, t) },
                    )
                    VideoPanel.MORE -> {
                        PanelRow(tr(MR.strings.sleep_timer), Icons.Rounded.Bedtime, onClick = { showSleep = true }) { PanelValue(sleepLabel(sleep) ?: tr(MR.strings.off_2), sleep.active) }
                        PanelRow(tr(MR.strings.play_mode), modeIcon(ui.mode), onClick = { s.cycleMode() }) { PanelValue(ui.mode.title, ui.mode != PlayMode.SEQUENTIAL) }
                        PanelSwitch(tr(MR.strings.play_the_next_one_automatically), ui.autoNext, { s.setAutoNext(!ui.autoNext) }, Icons.AutoMirrored.Rounded.PlaylistPlay)
                        PanelSwitch(tr(MR.strings.keep_playing_sound_after_leaving), bgAudio, { app.settings.videoBackgroundAudio.set(!bgAudio) }, if (bgAudio) Icons.Rounded.Headphones else Icons.Rounded.HeadsetOff, tr(MR.strings.when_you_go_to_the_home_screen_lock_the))
                    }
                }
            }
        }

        // 断点续播提示（可点击）
        if (!locked && panel == null) ui.resume?.let { r ->
            OverlayPill(
                Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = Dimens.lg, bottom = if (controlsVisible) (if (narrow) 136.dp else 104.dp) else Dimens.xl).tag("video-resume"),
                scrim = Overlay.scrimStrong,
            ) {
                Text(
                    if (r.ask) tr(MR.strings.you_stopped_at, Format.time(r.positionMs)) else tr(MR.strings.playing_from_2, Format.time(r.positionMs)),
                    color = Overlay.content, style = MaterialTheme.typography.bodyMedium,
                )
                if (r.ask) OverlayTextButton(tr(MR.strings.continue__3)) { s.continueFromSaved() }
                OverlayTextButton(tr(MR.strings.from_the_start)) { s.restartFromBeginning() }
            }
        }

        // 轻提示，和画面上别的浮层一个样子；锁定时按钮不给点
        AppMessages.current?.let { n ->
            OverlayPill(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = topGap + if (lockedSpeed != 1f) 44.dp else 0.dp),
                scrim = if (n.action != null) Overlay.scrimStrong else Overlay.scrimMedium,
            ) {
                Text(n.text, color = Overlay.content, style = MaterialTheme.typography.bodyMedium)
                if (n.action != null && !locked) OverlayTextButton(n.action!!) { AppMessages.act(n) }
            }
        }

        ui.error?.let { e ->
            Column(
                Modifier.align(Alignment.Center).tag("video-error").padding(horizontal = Dimens.xxl), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(Dimens.iconLg), tint = Overlay.contentDim)
                Text(tr(MR.strings.cant_play_this), Modifier.padding(top = Dimens.md), color = Overlay.content, style = MaterialTheme.typography.titleMedium)
                Text(e, Modifier.padding(top = Dimens.xs).widthIn(max = 420.dp), color = Overlay.contentDim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Row(Modifier.padding(top = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    Button(onClick = { s.retry() }) { Text(tr(MR.strings.retry)) }
                    if (ui.queue.size > 1) FilledTonalButton(onClick = { s.next() }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Overlay.chip, contentColor = Overlay.content)) { Text(tr(MR.strings.next)) }
                    FilledTonalButton(onClick = onBack, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Overlay.chip, contentColor = Overlay.content)) { Text(tr(MR.strings.exit)) }
                }
            }
        }
    }
    if (queueSheet) QueueSheet(onDismiss = { queueSheet = false })
}

internal fun currentBrightness(activity: Activity): Float = runCatching {
    android.provider.Settings.System.getInt(activity.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
}.getOrDefault(0.5f)

@Composable
private fun OverlayIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, desc, tint = Overlay.content) }
}

/** 进度条下面的一个功能：图标（或一小段字，如倍速）配名字。竖屏名字在下面，横屏在右边；[on] 时高亮 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoAction(
    icon: ImageVector?, label: String, modifier: Modifier, stacked: Boolean, desc: String = label, mark: String? = null,
    on: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val tint = if (on) Overlay.accent else Overlay.content
    val base = modifier.clip(MaterialTheme.shapes.medium).combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = desc)
    if (stacked) Column(base.padding(vertical = Dimens.sm), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(Dimens.icon), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, desc, Modifier.size(22.dp), tint = tint)
            else Text(mark.orEmpty(), color = tint, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        Text(if (icon == null) tr(MR.strings.speed) else label, Modifier.padding(top = 2.dp), color = Overlay.contentDim, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    } else Row(base.heightIn(min = 44.dp).padding(horizontal = Dimens.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, desc, Modifier.size(Dimens.iconMd), tint = tint)
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** 画面中间的按钮：不垫圆底，图标够大，画面已经压暗 */
@Composable
private fun CenterButton(icon: ImageVector, desc: String, size: Dp, touch: Dp = 56.dp, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(touch)) { Icon(icon, desc, tint = Overlay.content, modifier = Modifier.size(size)) }
}

@Composable
private fun Buffering(modifier: Modifier = Modifier) = CircularProgressIndicator(modifier.size(44.dp), color = Overlay.content, strokeWidth = 3.dp)

/** 睡眠定时还剩多久；没开为 null */
@Composable
internal fun sleepLabel(sleep: SleepTimer): String? {
    if (!sleep.active) return null
    val end = sleep.endAt ?: return tr(MR.strings.stops_after_this_one)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return tr(MR.strings.stops_in, Format.time((end - now).coerceAtLeast(0)))
}

/** 放视频时的窗口：藏起系统栏、按设置转屏幕；离开时都恢复 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoWindow(activity: Activity, orientation: VideoOrientation, size: VideoSize) {
    val bars = remember { WindowCompat.getInsetsController(activity.window, activity.window.decorView) }
    val focused = LocalWindowInfo.current.isWindowFocused
    val barsShown = WindowInsets.areStatusBarsVisible
    LaunchedEffect(focused, barsShown) { // 弹出过菜单、从看图页切过来时，系统栏会被放出来
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    LaunchedEffect(orientation, size) {
        when (orientation) {
            VideoOrientation.FOLLOW -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            VideoOrientation.PORTRAIT -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            VideoOrientation.LANDSCAPE -> activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            VideoOrientation.AUTO -> if (size.width > 0 && size.height > 0) activity.requestedOrientation =
                if (size.width * size.pixelWidthHeightRatio >= size.height) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }
    DisposableEffect(Unit) {
        AppMessages.immersive = true
        // 系统栏、方向、亮度在离开整个播放页时才恢复（见 [restoreVideoWindow]），
        // 这样「视频、歌、视频」连着放时，中间的歌不会把方向锁和亮度弄丢
        onDispose { AppMessages.immersive = false }
    }
}

/** 离开播放页时调用：放出系统栏、解除方向锁、亮度交还系统 */
fun restoreVideoWindow(activity: Activity) {
    WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    activity.window.attributes = activity.window.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
}

@Composable
private fun SpeedIndicator(st: SpeedGesture.State, hint: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.clip(Pill).background(Overlay.scrimMedium).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (st.lockArmed) Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = Overlay.accent)
            else {
                // 两个箭头轮流亮，表示正在快放
                val t = rememberInfiniteTransition(label = "ff")
                val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "ffp")
                Row {
                    repeat(2) { i ->
                        val a = if ((phase * 2).toInt() == i) 1f else 0.35f
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp).offset(x = (-5 * i).dp).graphicsLayer { alpha = a }, tint = Overlay.content)
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Text(SpeedGesture.label(st.speed), color = if (st.lockArmed) Overlay.accent else Overlay.content, style = MaterialTheme.typography.titleSmall)
        }
        AnimatedVisibility(hint || st.lockArmed, enter = fadeIn(), exit = fadeOut()) {
            Text(
                if (st.lockArmed) tr(MR.strings.release_to_keep_this_speed) else tr(MR.strings.slide_sideways_to_change_slide_up_to),
                Modifier.padding(top = 4.dp), color = Overlay.contentDim,
                style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 4f)),
            )
        }
    }
}

@Composable
private fun FeedbackOverlay(f: Feedback, sb: Storyboard?, modifier: Modifier) {
    OverlayCard(modifier) {
        when (f) {
            is Feedback.Speed, is Feedback.Skip -> {}
            is Feedback.Seek -> {
                if (StoryboardFrame(sb, f.targetMs, Modifier.width(220.dp).clip(MaterialTheme.shapes.small))) Spacer(Modifier.height(Dimens.sm))
                Text("${Format.time(f.targetMs)} / ${Format.time(f.durationMs)}", color = Overlay.content, style = MaterialTheme.typography.titleLarge)
                Text((if (f.deltaMs >= 0) "+" else "-") + Format.time(abs(f.deltaMs)), color = Overlay.contentDim, style = MaterialTheme.typography.bodyMedium)
            }
            is Feedback.Level -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (f.brightness) Icons.Rounded.Brightness6 else Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Overlay.content)
                    LinearProgressIndicator(
                        progress = { f.value }, Modifier.width(140.dp).padding(start = Dimens.md),
                        color = Overlay.accent, trackColor = Overlay.contentFaint, drawStopIndicator = {},
                    )
                    Text(" ${(f.value * 100).toInt()}%", color = Overlay.content, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
