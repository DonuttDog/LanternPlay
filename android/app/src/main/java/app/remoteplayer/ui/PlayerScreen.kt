package app.remoteplayer.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.remoteplayer.App
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.PlayMode
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.playback.folder
import app.remoteplayer.playback.PlaybackUi
import app.remoteplayer.playback.QueueItem
import app.remoteplayer.ui.art.sleeveColor
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.BarCover
import app.remoteplayer.ui.components.CoverArt
import app.remoteplayer.ui.components.EmptyState
import app.remoteplayer.ui.components.PrivateGate
import app.remoteplayer.ui.components.SeekBar
import app.remoteplayer.ui.components.ShieldScreen
import app.remoteplayer.ui.components.SwipeDownState
import app.remoteplayer.ui.components.SwipeToSkip
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.components.modeIcon
import app.remoteplayer.ui.components.rememberSwipeDownState
import app.remoteplayer.ui.components.swipeDownToClose
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.CoverAccent
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalDark
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.Motion
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.ui.theme.RemotePlayerTheme
import app.remoteplayer.ui.theme.rememberCoverColor
import app.remoteplayer.ui.theme.sharedCover
import app.remoteplayer.util.Format
import app.remoteplayer.ui.video.Pip
import app.remoteplayer.ui.video.VideoScreen
import app.remoteplayer.ui.video.rememberInPip
import app.remoteplayer.ui.video.restoreVideoWindow
import app.remoteplayer.ui.video.sleepLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun PlayerScreen(onBack: () -> Unit, onLocked: () -> Unit) {
    val app = App.get()
    val ui by app.playback.ui.collectAsState()
    val cur = ui.current
    val priv = privateNow()
    val hidden = cur != null && priv.hidden(cur.root.key, cur.file.path)
    // 当前这首是普通的，队列里也可能混着私密库的，打开队列会看到名字
    if (remember(ui.queue.items, priv) { ui.queue.items.any { priv.isPrivate(it.root.key, it.file.path) } }) ShieldScreen()
    // 切到后台、锁屏、返回都算离开；锁着的私密内容不算在看
    LifecycleStartEffect(hidden) {
        if (!hidden) app.playback.setPageVisible(true)
        onStopOrDispose { app.playback.setPageVisible(false) }
    }
    val activity = LocalActivity.current
    DisposableEffect(activity) { onDispose { activity?.let(::restoreVideoWindow) } }
    // 小窗里的三个按钮：放在播放页这一层，混合队列在小窗里换到歌曲时也照样能用。
    // 小窗里放到了不许开小窗的私密视频时（画面已遮住）按钮不起作用，免得把它的声音放出来
    if (Pip.supported(LocalContext.current)) {
        val seekSec by app.settings.seekStepSec.state.collectAsState()
        fun blocked() = app.playback.ui.value.current?.let { it.isVideo && app.privacy.blocks(it.root.key, PrivateAllow.PIP) } == true
        Pip.Actions(
            onBack = { if (!blocked()) app.playback.seekBy(-seekSec * 1000L) },
            onToggle = { if (!blocked()) app.playback.togglePlay() },
            onForward = { if (!blocked()) app.playback.seekBy(seekSec * 1000L) },
        )
    }
    // 小窗里放到了歌曲（歌曲和视频混着的列表）：只显示歌名，不把整个歌曲页塞进小窗
    if (rememberInPip() && cur?.isVideo != true) {
        val name = when {
            cur == null -> ""
            app.privacy.blocks(cur.root.key, PrivateAllow.MEDIA_INFO) -> tr(MR.strings.private_content)
            else -> cur.title
        }
        Box(Modifier.fillMaxSize().background(Color.Black).padding(Dimens.sm), contentAlignment = Alignment.Center) {
            Text("♪ $name", color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        return
    }
    PrivateGate(cur?.root, onCancel = onLocked) {
        if (cur?.isVideo == true) RemotePlayerTheme(forceDark = true) { VideoScreen(onBack) } else SongScreen(onBack)
    }
}

@Composable
private fun SongScreen(onBack: () -> Unit) {
    val app = App.get()
    androidx.compose.runtime.DisposableEffect(Unit) {
        AppMessages.onTop = true
        onDispose { AppMessages.onTop = false }
    }
    val music = app.playback
    val s by music.ui.collectAsState()
    val sleep by music.sleep.collectAsState()
    val fontSp by app.settings.lyricFontSp.state.collectAsState()
    val store by app.store.data.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showCover by remember { mutableStateOf(false) }

    val cur = s.current
    val offset = cur?.let { store.lyricOffsets[it.itemKey] } ?: 0L
    // 背景：取封面主色（没有封面时按歌名取一组颜色），换歌时平滑过渡
    val coverModel = cur?.let { cover(s, it) }
    val raw = rememberCoverColor(coverModel)
    val timing = LocalTiming.current
    val tint by animateColorAsState(raw ?: sleeveColor(cur?.title ?: ""), tween(timing.hero.coerceAtLeast(1), easing = Motion.decelerate), label = "bg")
    val surface = MaterialTheme.colorScheme.surface
    val lyricsState by music.lyrics.collectAsState()
    val lyricsShown = !showCover && lyricsState.lyrics != null

    // 往下拖收起；歌词没到顶时归歌词滚
    val sheet = rememberSwipeDownState()
    CoverAccent(coverModel) {
    Box(
        Modifier.fillMaxSize().tag("song").swipeDownToClose(sheet).background(surface)
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = if (LocalDark.current) 0.5f else 0.32f), tint.copy(alpha = 0.12f), surface))),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            topBar = {
                AppTopBar(
                    if (cur == null) tr(MR.strings.now_playing) else "", onBack = onBack, backIcon = Icons.Rounded.KeyboardArrowDown, backLabel = tr(MR.strings.collapse), transparent = true,
                    subtitle = sleepLabel(sleep),
                ) {
                    // 只有歌词才有得调，没有歌词就不放
                    if (lyricsState.lyrics != null) IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.Tune, tr(MR.strings.adjust_lyrics)) }
                }
            },
        ) { pad ->
            if (cur == null) {
                EmptyState(Icons.Rounded.MusicOff, tr(MR.strings.nothing_is_playing_yet), tr(MR.strings.tap_a_song_or_video_in_a_folder_or_play), Modifier.padding(pad).fillMaxSize())
                return@Scaffold
            }
            BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
                val wide = maxWidth > maxHeight && maxWidth >= 600.dp
                val controls = @Composable { m: Modifier ->
                    Controls(
                        s, m, sleeping = sleep.active, lyrics = when { lyricsState.lyrics == null -> null; else -> lyricsShown },
                        onLyrics = {
                            if (lyricsState.lyrics != null) showCover = !showCover
                            else if (!lyricsState.loading) AppMessages.show(if (cur.file.lyrics == null) tr(MR.strings.no_lyrics_put_an_lrc_file_with_the_same) else tr(MR.strings.couldnt_read_the_lyrics_2))
                        },
                        onSleep = { showSleep = true }, onQueue = { showQueue = true },
                    )
                }
                val content = @Composable { m: Modifier ->
                    SwipeToSkip(enabled = s.queue.size > 1, m) { moving -> LyricsOrCover(s, cur, offset, fontSp, sheet, showCover, { showCover = it }, moving.fillMaxSize()) }
                }
                if (wide) {
                    // 横屏：左侧封面 + 控制，右侧歌词
                    Row(Modifier.fillMaxSize().padding(horizontal = Dimens.xl)) {
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 右边显示大封面时，飞过来的是大封面，这里不再放一张小的
                                if (lyricsShown) Box(Modifier.padding(end = Dimens.lg).sharedCover(cur.uid)) { CoverArt(cur.title, cover(s, cur), 88.dp) }
                                TitleBlock(cur)
                            }
                            controls(Modifier.padding(top = Dimens.md))
                        }
                        content(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        content(Modifier.weight(1f).fillMaxWidth())
                        Column(Modifier.padding(horizontal = Dimens.xl).padding(bottom = Dimens.sm)) {
                            // 显示歌词时，标题旁边放一个小封面（从播放条飞过来的就是它）
                            TitleBlock(cur, cover = if (lyricsShown) ({ Box(Modifier.padding(end = Dimens.md).sharedCover(cur.uid)) { CoverArt(cur.title, cover(s, cur), 56.dp) } }) else null)
                            controls(Modifier.padding(top = Dimens.md))
                        }
                    }
                }
            }
        }
    }

    }
    if (showQueue) QueueSheet(onDismiss = { showQueue = false })
    if (menu) LyricSheet(cur, offset, fontSp, onDismiss = { menu = false })
    if (showSleep) SleepDialog(onDismiss = { showSleep = false })
}

/** 封面：文件内嵌的优先，没有就用旁边的封面图 */
private fun cover(s: PlaybackUi, cur: QueueItem): Any? = s.artwork ?: App.get().repo.coverModel(cur.root, cur.file.path)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LyricsOrCover(s: PlaybackUi, cur: QueueItem, offset: Long, fontSp: Int, sheet: SwipeDownState, showCover: Boolean, setShowCover: (Boolean) -> Unit, modifier: Modifier) {
    val music = App.get().playback
    val ly by music.lyrics.collectAsState()
    val lyrics = ly.lyrics
    val editEnabled by App.get().settings.lyricEditEnabled.state.collectAsState()
    LaunchedEffect(editEnabled) {
        if (editEnabled && !lyricHintShown) { lyricHintShown = true; AppMessages.show(tr(MR.strings.press_and_hold_a_line_of_lyrics_for_1)) }
    }
    var editing by remember { mutableStateOf<app.remoteplayer.util.LyricLine?>(null) }
    Box(modifier) {
        when {
            showCover || (lyrics == null && !ly.loading) -> BigCover(cur.title, cover(s, cur), key = cur.uid) {
                if (lyrics != null) setShowCover(false)
            }
            ly.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            else -> LyricsView(
                lyrics!!, { music.time.value.positionMs + offset }, fontSp, sheet,
                onSeek = { t -> music.seekTo((t - offset).coerceAtLeast(0)) },
                onTapBlank = { setShowCover(true) },
                editEnabled = editEnabled,
                onEdit = { editing = it },
            )
        }
    }
    editing?.let { line -> LyricEditDialog(cur, line, onDismiss = { editing = null }) }
}

/** 修改某一句歌词（只改文字，时间不变），保存到电脑上的 .lrc */
@Composable
private fun LyricEditDialog(track: QueueItem, line: app.remoteplayer.util.LyricLine, onDismiss: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(line.text) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val multi = line.text.contains('\n')
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Rounded.Edit, null) },
        title = { Text(tr(MR.strings.edit_lyrics, Format.time(line.timeMs))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(
                    (if (track.root.isLocal) tr(MR.strings.this_changes_the_lyrics_file_on_your) else tr(MR.strings.this_changes_the_lyrics_file_on_your_pc)) +
                        if (multi) "\n" + tr(MR.strings.several_lines_share_this_time_such_as) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    text, { text = it; error = null }, Modifier.fillMaxWidth(),
                    singleLine = !multi, minLines = if (multi) 2 else 1,
                    isError = error != null, supportingText = error?.let { { Text(it) } },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && text.isNotBlank() && text.trim() != line.text, onClick = {
                scope.launch {
                    busy = true
                    try {
                        app.repo.editLyricLine(track.root, track.file.path, track.file.lyrics, line.timeMs, line.text, text.trim())
                        app.playback.reloadLyrics()
                        AppMessages.show(if (track.root.isLocal) tr(MR.strings.lyrics_saved) else tr(MR.strings.lyrics_saved_to_the_pc))
                        onDismiss()
                    } catch (e: Exception) {
                        error = e.message ?: tr(MR.strings.couldnt_save)
                    }
                    busy = false
                }
            }) { Text(if (busy) tr(MR.strings.saving) else tr(MR.strings.save)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

/** 歌名和文件夹；换歌时按前进 / 后退方向滑动交替 */
@Composable
private fun TitleBlock(cur: QueueItem, modifier: Modifier = Modifier, cover: (@Composable () -> Unit)? = null) {
    val t = LocalTiming.current
    val index = App.get().playback.ui.collectAsState().value.queue.index
    var lastIndex by remember { mutableIntStateOf(index) }
    val forward = index >= lastIndex
    SideEffect { lastIndex = index }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        cover?.invoke()
        androidx.compose.animation.AnimatedContent(
            cur, Modifier.weight(1f),
            transitionSpec = {
                if (t.hero == 0) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                else {
                    val d = if (forward) 1 else -1
                    (slideInHorizontally(tween(t.hero, easing = Motion.decelerate)) { d * it / 4 } + fadeIn(tween(t.hero))) togetherWith
                        (slideOutHorizontally(tween(t.nav, easing = Motion.accelerate)) { -d * it / 4 } + fadeOut(tween(t.nav)))
                }
            },
            contentKey = { it.uid }, label = "title",
        ) { c ->
            Column {
                Text(c.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(c.folder, Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 进度条、播放键，下面一排是模式、歌词、定时和队列。[lyrics]：正在显示歌词 / 有歌词但显示着封面 / null 没有歌词 */
@Composable
private fun Controls(s: PlaybackUi, modifier: Modifier, sleeping: Boolean, lyrics: Boolean?, onLyrics: () -> Unit, onSleep: () -> Unit, onQueue: () -> Unit) {
    val music = App.get().playback
    val time by music.time.collectAsState()
    val cs = MaterialTheme.colorScheme
    Column(modifier) {
        SeekBar(time.positionMs, time.durationMs, onSeek = { music.seekTo(it) })
        Row(Modifier.fillMaxWidth().padding(top = Dimens.xs), horizontalArrangement = Arrangement.spacedBy(Dimens.xl, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { music.previous() }, Modifier.size(64.dp)) { Icon(Icons.Rounded.SkipPrevious, tr(MR.strings.previous), Modifier.size(42.dp)) }
            FilledIconButton(onClick = { music.togglePlay() }, Modifier.size(72.dp), shape = CircleShape) {
                Icon(if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (s.isPlaying) tr(MR.strings.pause) else tr(MR.strings.play), Modifier.size(42.dp))
            }
            IconButton(onClick = { music.next() }, Modifier.size(64.dp).tag("song-next")) { Icon(Icons.Rounded.SkipNext, tr(MR.strings.next), Modifier.size(42.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = Dimens.sm), horizontalArrangement = Arrangement.SpaceBetween) {
            val small = @Composable { icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, act: () -> Unit ->
                IconButton(onClick = act) { Icon(icon, label, tint = tint) }
            }
            small(modeIcon(s.mode), s.mode.title, if (s.mode == PlayMode.SEQUENTIAL) cs.onSurfaceVariant else cs.primary) { music.cycleMode() }
            small(Icons.Rounded.Lyrics, if (lyrics == true) tr(MR.strings.show_cover) else tr(MR.strings.show_lyrics), when (lyrics) { true -> cs.primary; false -> cs.onSurfaceVariant; null -> cs.onSurfaceVariant.copy(alpha = 0.38f) }, onLyrics)
            small(Icons.Rounded.Bedtime, tr(MR.strings.sleep_timer), if (sleeping) cs.primary else cs.onSurfaceVariant, onSleep)
            small(Icons.AutoMirrored.Rounded.QueueMusic, tr(MR.strings.queue), cs.onSurfaceVariant, onQueue)
        }
    }
}

@Composable
private fun BigCover(title: String, art: Any?, key: Any? = null, onTap: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onTap).padding(Dimens.xl), contentAlignment = Alignment.Center) {
        val shape = MaterialTheme.shapes.large
        val side = minOf(maxWidth, maxHeight, 400.dp)
        Box(Modifier.sharedCover(key).shadow(18.dp, shape)) { CoverArt(title, art, side, shape = shape) }
    }
}

/** 调歌词：时间早晚（每首歌单独记）和字号 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricSheet(cur: QueueItem?, offset: Long, fontSp: Int, onDismiss: () -> Unit) {
    val app = App.get()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = Dimens.xl).padding(bottom = Dimens.xl)) {
            Text(tr(MR.strings.adjust_lyrics), style = MaterialTheme.typography.titleLarge)
            if (cur != null) Stepper(
                tr(MR.strings.timing), when { offset == 0L -> tr(MR.strings.not_adjusted); offset > 0 -> tr(MR.strings.s_earlier, "%.1f".format(offset / 1000.0)); else -> tr(MR.strings.s_later, "%.1f".format(-offset / 1000.0)) },
                tr(MR.strings.lyrics_0_5_s_later), { app.playback.adjustLyricOffset(cur.itemKey, -500) }, tr(MR.strings.lyrics_0_5_s_earlier), { app.playback.adjustLyricOffset(cur.itemKey, 500) },
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                Text(tr(MR.strings.tap_if_the_lyrics_lag_behind_saved_for), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = quiet)
                if (offset != 0L && cur != null) TextButton(onClick = { app.playback.resetLyricOffset(cur.itemKey) }) { Text(tr(MR.strings.reset), color = quiet) }
            }
            Stepper(
                tr(MR.strings.text_size), "$fontSp", tr(MR.strings.smaller_lyrics), { app.settings.lyricFontSp.set((fontSp - 2).coerceAtLeast(12)) },
                tr(MR.strings.larger_lyrics), { app.settings.lyricFontSp.set((fontSp + 2).coerceAtMost(32)) }, lessOn = fontSp > 12, moreOn = fontSp < 32,
            )
        }
    }
}

/** 名字、减号、现在的值、加号 */
@Composable
private fun Stepper(name: String, value: String, less: String, onLess: () -> Unit, more: String, onMore: () -> Unit, lessOn: Boolean = true, moreOn: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(top = Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton(onLess, enabled = lessOn, colors = greyButton()) { Icon(Icons.Rounded.Remove, less) }
        Text(value, Modifier.width(112.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        FilledTonalIconButton(onMore, enabled = moreOn, colors = greyButton()) { Icon(Icons.Rounded.Add, more) }
    }
}

@Composable
private fun greyButton() = IconButtonDefaults.filledTonalIconButtonColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface,
)

/** 滚动歌词：靠左排的大字，当前行最亮，停在上面三分之一处（下面留给还没唱到的）；上下边缘渐隐；用户手动滑动后 3 秒内不自动滚动；点某行跳到该处。 */
@Composable
private fun LyricsView(
    lyrics: app.remoteplayer.util.Lyrics, position: () -> Long, fontSp: Int, sheet: SwipeDownState,
    onSeek: (Long) -> Unit, onTapBlank: () -> Unit,
    editEnabled: Boolean, onEdit: (app.remoteplayer.util.LyricLine) -> Unit,
) {
    val listState = rememberLazyListState()
    // 只在换行时重画，不跟着每一跳重画
    val time = App.get().playback.time.collectAsState()
    val pos by rememberUpdatedState(position)
    val current by remember(lyrics) { derivedStateOf { time.value; lyrics.indexAt(pos()) } }
    var userScrollAt by remember { mutableLongStateOf(0L) }
    /** 上次真的滚动了（包括惯性）的时间：一连几下往回翻到顶，多出来的那一下不算要收起 */
    val movedAt = remember { longArrayOf(0L) }
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f) movedAt[0] = System.currentTimeMillis()
                return Offset.Zero
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) userScrollAt = System.currentTimeMillis()
                return Offset.Zero
            }
        }
    }
    val top = remember(sheet) { sheet.scrollable { !listState.canScrollBackward && !listState.isScrollInProgress && System.currentTimeMillis() - movedAt[0] > 1500 } }
    BoxWithConstraints(Modifier.fillMaxSize().then(top).pointerInput(Unit) { detectTapGestures(onTap = { onTapBlank() }) }) {
        // 顶部留白就是当前行该停的高度，滚到该行即可
        LaunchedEffect(current) {
            if (current >= 0 && System.currentTimeMillis() - userScrollAt > 3000) listState.animateScrollToItem(current)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(nested)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent { drawContent(); drawRect(edgeFade, blendMode = BlendMode.DstIn) },
            contentPadding = PaddingValues(top = maxHeight * 0.32f, bottom = maxHeight * 0.6f, start = Dimens.xl),
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                val active = i == current
                val lt = LocalTiming.current
                val color by animateColorAsState(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (active) 1f else if (lyrics.synced) 0.36f else 0.86f),
                    tween(lt.hero.coerceAtLeast(1)), label = "lyric",
                )
                // 当前句放大一点（缩放而不是换字号，避免整段歌词跟着跳）
                val scale by androidx.compose.animation.core.animateFloatAsState(if (active) 1f else 0.94f, tween(lt.hero.coerceAtLeast(1), easing = Motion.decelerate), label = "ls")
                val canEdit = editEnabled && lyrics.synced && line.text.isNotEmpty()
                val hold = remember { Animatable(0f) }
                val primary = MaterialTheme.colorScheme.primary
                val haptic = LocalHapticFeedback.current
                val scope = rememberCoroutineScope()
                Text(
                    line.text.ifEmpty { "···" },
                    color = color,
                    fontSize = (fontSp + 8).sp,
                    lineHeight = ((fontSp + 8) * 1.35f).sp,
                    // 字重不变，免得唱到时换行位置跟着跳
                    fontWeight = FontWeight.Bold,
                    // 只有字和右边一点余量算这一句，再往右的空白是「点空白切换封面」
                    modifier = Modifier
                        .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) }
                        .clip(MaterialTheme.shapes.small)
                        .drawBehind {
                            // 长按进度：从左往右填满一条底色
                            if (hold.value > 0f) drawRect(primary.copy(alpha = 0.18f), size = size.copy(width = size.width * hold.value))
                        }
                        .pointerInput(line, canEdit, lyrics.synced) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val holdJob = if (canEdit) scope.launch {
                                    delay(250)
                                    hold.animateTo(1f, tween(LYRIC_HOLD_MS.toInt() - 250, easing = LinearEasing))
                                } else null
                                // true = 点击；false = 滑动/取消；null = 按住到时间
                                val result = withTimeoutOrNull(if (canEdit) LYRIC_HOLD_MS else Long.MAX_VALUE) {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                                        if (!c.pressed) {
                                            c.consume(); return@withTimeoutOrNull true
                                        }
                                        if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
                                    }
                                    @Suppress("UNREACHABLE_CODE") false
                                }
                                holdJob?.cancel()
                                scope.launch { hold.snapTo(0f) }
                                when (result) {
                                    true -> if (lyrics.synced) onSeek(line.timeMs)
                                    null -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onEdit(line)
                                        // 吃掉这次抬起，避免同时触发“点空白切换封面”
                                        do {
                                            val ev = awaitPointerEvent()
                                            ev.changes.forEach { it.consume() }
                                        } while (ev.changes.any { it.pressed })
                                    }
                                    false -> {}
                                }
                            }
                        }
                        .padding(vertical = 10.dp).padding(end = Dimens.xl),
                )
            }
        }
    }
}

/** 播放队列：点一个跳过去，拖动排序，移出，清空。视频和歌曲在同一个队列里 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(onDismiss: () -> Unit) {
    val playback = App.get().playback
    val s by playback.ui.collectAsState()
    val items = remember { mutableStateListOf<QueueItem>().apply { addAll(s.queue.items) } }
    LaunchedEffect(s.queue.items) { if (s.queue.items != items.toList()) { items.clear(); items.addAll(s.queue.items) } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (s.queue.index - 2).coerceAtLeast(0))
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        items.add(to.index, items.removeAt(from.index))
        playback.move(from.index, to.index)
    }
    val priv = privateNow()
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) app.remoteplayer.ui.components.ConfirmDialog(
        tr(MR.strings.clear_the_queue), tr(MR.strings.playback_will_stop_your_files_arent), tr(MR.strings.clear_2),
        onConfirm = { confirmClear = false; playback.clear(); onDismiss() }, onDismiss = { confirmClear = false },
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Box {
            Column {
                Row(Modifier.alpha(if (app.remoteplayer.util.AppMessages.current == null) 1f else 0f).padding(start = Dimens.xl, end = Dimens.md), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(bottom = Dimens.sm)) {
                        Text(tr(MR.strings.queue), style = MaterialTheme.typography.titleLarge)
                        // 随机播放时拖动只改列表、不改播放顺序，所以不给拖
                        Text(
                            trn(MR.plurals.items, items.size, items.size) + " · " + if (s.queue.shuffle) tr(MR.strings.shuffled_so_the_list_isnt_in_playing) else s.mode.title,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { confirmClear = true }) { Text(tr(MR.strings.clear_2), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().fillMaxHeight(0.7f)) {
                    itemsIndexed(items, key = { _, t -> t.uid }) { i, t ->
                        ReorderableItem(reorder, key = t.uid) { isDragging ->
                            Surface(color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent) {
                                val playing = t.uid == s.current?.uid
                                Row(
                                    Modifier.fillMaxWidth().clickable { if (playing) { if (!s.isPlaying) playback.play() } else playback.jumpTo(i) }.heightIn(min = 56.dp).padding(start = Dimens.xl, end = Dimens.sm, top = Dimens.xs, bottom = Dimens.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        val shape = MaterialTheme.shapes.small
                                        BarCover(t, null, priv.hidden(t.root.key, t.file.path), 40.dp, shape)
                                        if (playing) Box(Modifier.matchParentSize().background(Overlay.scrimMedium, shape), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.GraphicEq, tr(MR.strings.now_playing), tint = Overlay.content, modifier = Modifier.size(Dimens.iconMd))
                                        }
                                    }
                                    Text(
                                        if (priv.hidden(t.root.key, t.file.path)) tr(MR.strings.private_content) else if (t.isVideo) Format.videoTitle(t.title) else t.title, Modifier.padding(start = Dimens.md).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = if (playing) FontWeight.SemiBold else null,
                                    )
                                    IconButton(onClick = { playback.remove(i) }, Modifier.tag("queue-remove")) { Icon(Icons.Rounded.Close, tr(MR.strings.remove_from_queue), Modifier.size(Dimens.iconMd), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    if (!s.queue.shuffle) Icon(Icons.Rounded.DragHandle, tr(MR.strings.drag_to_reorder), Modifier.draggableHandle().padding(Dimens.md), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            // 面板盖住了主界面底部的提示，移出后的「撤销」放在这里。盖在标题上，不占地方：列表被推走的话，接着点会点到别的歌
            app.remoteplayer.ui.components.NoticeBar(Modifier.align(Alignment.TopCenter))
        }
    }
}

private val edgeFade = Brush.verticalGradient(0f to Color.Transparent, 0.1f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent)

/** 长按多久进入修改歌词（毫秒） */
private const val LYRIC_HOLD_MS = 1000L

/** 本次运行是否已提示过“长按歌词可修改” */
private var lyricHintShown = false

/** 睡眠定时：点一个时长就开始，也可以拖到别的分钟数 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepDialog(onDismiss: () -> Unit) {
    val music = App.get().playback
    val sleep by music.sleep.collectAsState()
    /** 自己拖的分钟数；没拖过为 null */
    var minutes by remember { mutableStateOf<Float?>(null) }
    fun set(m: Int) { music.setSleepMinutes(m); onDismiss() }
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Dimens.xl).padding(bottom = Dimens.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr(MR.strings.sleep_timer), style = MaterialTheme.typography.titleLarge)
                    Text(sleepLabel(sleep) ?: tr(MR.strings.stops_playback_when_the_time_is_up), style = MaterialTheme.typography.bodySmall, color = if (sleep.active) MaterialTheme.colorScheme.primary else grey)
                }
                if (sleep.active) TextButton(onClick = { music.cancelSleep(); onDismiss() }) { Text(tr(MR.strings.cancel_timer), color = grey) }
            }
            Row(Modifier.fillMaxWidth().padding(top = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                // 点哪个就定哪个，不用再按一次确定；也不预先选中一个，免得以为已经定好了
                listOf(15, 30, 45, 60, 90).forEach { m ->
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest).tag("sleep-$m").clickable { set(m) },
                        contentAlignment = Alignment.Center,
                    ) { Text(tr(MR.strings.min, m), style = MaterialTheme.typography.bodyMedium) }
                }
            }
            Text(minutes?.let { tr(MR.strings.release_to_stop_in_min, it.toInt()) } ?: tr(MR.strings.or_drag_to_any_other_time), Modifier.padding(top = Dimens.lg), style = MaterialTheme.typography.bodySmall, color = grey)
            ThinSlider(minutes ?: 5f, { minutes = it }, Modifier.padding(top = Dimens.xs).semantics { contentDescription = tr(MR.strings.minutes_until_playback_stops) }, valueRange = 5f..120f, steps = 22, onValueChangeFinished = { minutes?.let { set(it.toInt()) } })
            TextButton(onClick = { music.setSleepAfterCurrent(); onDismiss() }, Modifier.fillMaxWidth()) { Text(tr(MR.strings.stop_after_the_current_one), color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}
