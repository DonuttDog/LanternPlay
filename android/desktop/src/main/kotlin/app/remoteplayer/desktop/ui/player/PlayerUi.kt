package app.remoteplayer.desktop.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import app.remoteplayer.desktop.playback.PlaybackUi
import app.remoteplayer.i18n.*
import app.remoteplayer.playback.QueueItem
import app.remoteplayer.desktop.ui.theme.LocalTiming
import app.remoteplayer.desktop.ui.theme.Motion
import androidx.compose.foundation.clickable
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.remoteplayer.desktop.ui.components.Images
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.sp
import app.remoteplayer.desktop.ui.theme.LocalDark
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.Tip
import app.remoteplayer.desktop.ui.components.VolumeSlider
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.ui.art.backdropColor
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.mpv.MpvState
import app.remoteplayer.playback.Repeat
import app.remoteplayer.desktop.ui.video.VideoPane
import app.remoteplayer.desktop.ui.components.EmptyState
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.AppDialog
import app.remoteplayer.desktop.ui.components.autoFocus
import androidx.compose.ui.focus.focusRequester
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.components.RemoteImage
import app.remoteplayer.desktop.ui.Screen
import app.remoteplayer.desktop.ui.components.SeekSlider
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.components.TopBar
import app.remoteplayer.util.Format

/** 封面：歌曲是专辑封面，视频是画面缩略图 */
@Composable
private fun Cover(app: AppState, item: QueueItem, modifier: Modifier, iconSize: Int = 24) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        // 没有封面的歌画一张唱片，和首页一样
        if (item.isVideo) Icon(Icons.Rounded.Movie, null, Modifier.size(iconSize.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) else SongSleeve(item.file.title, Modifier.fillMaxSize())
        androidx.compose.runtime.key(item.uid) { RemoteImage(app.api, if (item.isVideo) app.api.thumbUrl(item.root, item.file.path) else app.api.coverUrl(item.root, item.file.path), Modifier.fillMaxSize()) }
    }
}

/** 底部常驻播放条（队列里有东西时显示；播放页自己有这些按钮，那里不显示）：左边在放什么，中间控制，右边其他 */
@Composable
fun MiniPlayer(app: AppState) {
    val ui by app.playback.ui.collectAsState()
    val st by app.playback.state.collectAsState()
    val item = ui.current ?: return
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        var dragTo by remember { mutableStateOf<Long?>(null) }
        SeekSlider(st.posMs, st.durMs, Modifier.fillMaxWidth().height(14.dp), onDrag = { dragTo = it }) { app.playback.seekTo(it) }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = Dimens.md, end = Dimens.md, bottom = Dimens.sm)) {
            // 够宽时控制按钮在正中间；窄窗口里把地方让给名字
            val centered = maxWidth >= 1000.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable { app.nav.open(Screen.Player) }, verticalAlignment = Alignment.CenterVertically) {
                    Cover(app, item, Modifier.size(48.dp).clip(MaterialTheme.shapes.small))
                    Column(Modifier.padding(horizontal = Dimens.md)) {
                        Text(titleOf(item), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        val line = ui.lyrics?.let { l -> l.lines.getOrNull(l.indexAt(st.posMs))?.text }
                        val time = "${Format.time(dragTo ?: st.posMs)} / ${if (st.durMs > 0) Format.time(st.durMs) else "--:--"}"
                        Text(
                            "$time · ${line?.takeIf { it.isNotBlank() }?.replace('\n', ' ') ?: ui.queueName}",
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Transport(app, ui, st, small = true)
                Row(if (centered) Modifier.weight(1f) else Modifier.padding(start = Dimens.md), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    DeskLyricsButtons(app, item)
                    TipButton(
                        if (item.isVideo) Icons.Rounded.Movie else Icons.AutoMirrored.Rounded.QueueMusic, if (item.isVideo) tr(MR.strings.watch_the_video) else tr(MR.strings.queue_and_lyrics),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) { app.nav.open(Screen.Player) }
                    SleepButton(app)
                    MuteButton(app)
                    val desk by app.store.data.collectAsState()
                    VolumeSlider(desk.volume, Modifier.width(100.dp), app.playback::setVolume)
                }
            }
        }
    }
}

private fun titleOf(item: QueueItem) = if (item.isVideo) Format.videoTitle(item.file.title) else item.file.title

@Composable
private fun MuteButton(app: AppState) {
    val volume = app.store.data.collectAsState().value.volume
    TipButton(
        if (volume == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (volume == 0) tr(MR.strings.unmute) else tr(MR.strings.mute),
        tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = app.playback::toggleMute,
    )
}

/** 桌面歌词的开关和移动 */
@Composable
private fun DeskLyricsButtons(app: AppState, item: QueueItem) {
    val desk = app.store.data.collectAsState().value.desk
    // 歌词关着时用不上，不画出来，但一直在左边占着位置，免得开关歌词时其他按钮跟着移动
    if (desk.enabled) TipButton(Icons.Rounded.OpenWith, if (desk.locked) tr(MR.strings.move_desktop_lyrics) else tr(MR.strings.lock_desktop_lyrics), tint = if (desk.locked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary) { app.toggleLyricsLock() }
    else Spacer(Modifier.width(48.dp))
    TipButton(
        Icons.Rounded.Lyrics, if (desk.enabled) tr(MR.strings.turn_off_desktop_lyrics) else tr(MR.strings.turn_on_desktop_lyrics),
        tint = if (desk.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        app.store.update { it.copy(desk = it.desk.copy(enabled = !it.desk.enabled, locked = true)) }
        if (!desk.enabled && item.isVideo) app.toast(tr(MR.strings.desktop_lyrics_show_when_a_song_is))
    }
}

/** 睡眠定时：点开选时间，开着时图标高亮 */
@Composable
fun SleepButton(app: AppState) {
    val timer by app.playback.sleep.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        val left = timer?.let { t -> if (t.afterCurrent) tr(MR.strings.stops_after_this_one_2) else trn(MR.plurals.stops_in_minutes, ((t.atMs - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1).toInt(), ((t.atMs - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)) }
        TipButton(
            Icons.Rounded.Bedtime, left?.let { tr(MR.strings.sleep_timer_2, it) } ?: tr(MR.strings.sleep_timer),
            tint = if (timer != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        ) { open = true }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            listOf(15, 30, 45, 60, 90).forEach { m ->
                androidx.compose.material3.DropdownMenuItem({ Text(tr(MR.strings.min_2, m)) }, { app.playback.setSleep(m); open = false })
            }
            androidx.compose.material3.DropdownMenuItem({ Text(tr(MR.strings.after_this_one)) }, { app.playback.setSleep(0); open = false })
            if (timer != null) androidx.compose.material3.DropdownMenuItem({ Text(tr(MR.strings.cancel_timer)) }, { app.playback.setSleep(null); open = false })
        }
    }
}

/** 随机和循环。两种播放页、播放条共用 */
@Composable
fun ModeButtons(app: AppState, ui: PlaybackUi, shuffle: Boolean = true, repeat: Boolean = true) {
    val on = MaterialTheme.colorScheme.primary; val off = MaterialTheme.colorScheme.onSurfaceVariant
    val q = ui.queue
    if (shuffle) TipButton(Icons.Rounded.Shuffle, if (q.shuffle) tr(MR.strings.shuffle_on) else tr(MR.strings.shuffle_off), tint = if (q.shuffle) on else off, onClick = app.playback::toggleShuffle)
    if (repeat) TipButton(
        if (q.repeat == Repeat.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
        when (q.repeat) { Repeat.OFF -> tr(MR.strings.stop_at_the_end_of_the_list); Repeat.ALL -> tr(MR.strings.repeat_all); Repeat.ONE -> tr(MR.strings.repeat_one) },
        tint = if (q.repeat == Repeat.OFF) off else on, onClick = app.playback::cycleRepeat,
    )
}

@Composable
private fun Transport(app: AppState, ui: PlaybackUi, st: MpvState, small: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (small) 0.dp else Dimens.xs)) {
        val icon = if (small) 26.dp else 36.dp; val box = if (small) 44.dp else 56.dp
        ModeButtons(app, ui, repeat = false)
        TransportButton(Icons.Rounded.SkipPrevious, tr(MR.strings.previous_ctrl), box, icon, app.playback::previous)
        TransportButton(if (st.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (st.paused) tr(MR.strings.play) else tr(MR.strings.pause), if (small) 48.dp else 72.dp, if (small) 36.dp else 56.dp, app::togglePlay)
        TransportButton(Icons.Rounded.SkipNext, tr(MR.strings.next_ctrl), box, icon, app.playback::next)
        ModeButtons(app, ui, shuffle = false)
    }
}

@Composable
private fun TransportButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, box: androidx.compose.ui.unit.Dp, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) =
    Tip(label) { IconButton(onClick, Modifier.size(box)) { Icon(icon, label, Modifier.size(size)) } }

/** 正在播放：轮到视频显示画面，轮到歌曲显示封面和歌词 */
@Composable
fun PlayerScreen(app: AppState) {
    val ui by app.playback.ui.collectAsState()
    if (ui.current?.isVideo == true) VideoPane(app, ui) else SongPane(app, ui)
}

/** 歌曲：左边封面与控制，中间滚动歌词，右边播放队列；背景是虚化的封面。小窗里只有封面和控制 */
@Composable
private fun SongPane(app: AppState, ui: PlaybackUi) {
    val st by app.playback.state.collectAsState()
    val item = ui.current
    if (app.nav.mini) { MiniSong(app, ui, st); return }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (item != null) SongBackdrop(app, item)
        Column(Modifier.fillMaxSize()) {
            TopBar(tr(MR.strings.now_playing), onBack = app.nav::back, subtitle = ui.queueName) {
                if (item != null) TipButton(Icons.Rounded.PictureInPictureAlt, tr(MR.strings.mini_window_on_top_t), onClick = app.nav::toggleMini)
            }
            if (item == null) { EmptyState(tr(MR.strings.the_queue_is_empty), Icons.AutoMirrored.Rounded.QueueMusic, tr(MR.strings.click_a_song_in_a_folder_or_play_in)); return@Column }
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = Dimens.xl, end = Dimens.lg)) {
                val narrow = maxWidth < 1100.dp
                val left = if (narrow) 280.dp else 360.dp
                // 封面下面的名字和控制大约要 270
                val cover = (maxHeight - 290.dp).coerceIn(96.dp, left)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (narrow) Dimens.lg else 40.dp)) {
                    Column(Modifier.width(left).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(top = Dimens.sm, bottom = Dimens.lg)) {
                        Cover(app, item, Modifier.size(cover).clip(MaterialTheme.shapes.medium), iconSize = 72)
                        Text(item.file.title, Modifier.padding(top = Dimens.xl), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(Dimens.sm))
                        var dragTo by remember { mutableStateOf<Long?>(null) }
                        SeekSlider(st.posMs, st.durMs, Modifier.height(28.dp), onDrag = { dragTo = it }) { app.playback.seekTo(it) }
                        Times(dragTo ?: st.posMs, st.durMs)
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Transport(app, ui, st, small = false) }
                        Row(Modifier.fillMaxWidth().padding(top = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                            // 图标四周有留白，往外挪一点才和封面、进度条的边对齐
                            Box(Modifier.offset(x = (-12).dp)) { MuteButton(app) }
                            VolumeSlider(app.store.data.collectAsState().value.volume, Modifier.weight(1f).offset(x = (-12).dp), app.playback::setVolume)
                            DeskLyricsButtons(app, item)
                            Box(Modifier.offset(x = 12.dp)) { SleepButton(app) }
                        }
                    }
                    LyricsPane(app, ui, st, Modifier.weight(1f).fillMaxHeight(), if (narrow) 19 else 24)
                    QueuePane(app, ui, Modifier.width(if (narrow) 250.dp else 300.dp).fillMaxHeight())
                }
            }
        }
    }
}

/** 歌曲页的背景：封面放大虚化，再盖一层底色，字在上面看得清；没有封面时用按歌名定的颜色，和首页一样 */
@Composable
private fun SongBackdrop(app: AppState, item: QueueItem) {
    val url = app.api.coverUrl(item.root, item.file.path)
    // 等新封面取好了再换，同一张专辑连着放时不会闪一下。只剩一团颜色，看不出是哪张图，所以可以多留这一会儿
    var shown by remember { mutableStateOf<Pair<ImageBitmap?, Color>?>(null) }
    LaunchedEffect(url) { shown = url?.let { Images.load(app.api, it) }?.let { Images.soft(it) } to backdropColor(item.file.title) }
    val quick = LocalTiming.current.hero
    androidx.compose.animation.Crossfade(shown, animationSpec = androidx.compose.animation.core.tween(quick), label = "backdrop") { s ->
        Box(Modifier.fillMaxSize().background(s?.second ?: Color.Transparent)) {
            s?.first?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High) }
        }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = if (LocalDark.current) 0.72f else 0.82f)))
}

/** 进度条下面：放到哪、总长 */
@Composable
private fun Times(pos: Long, dur: Long) = Row(Modifier.fillMaxWidth()) {
    Text(Format.time(pos), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.weight(1f))
    Text(if (dur > 0) Format.time(dur) else "--:--", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MiniSong(app: AppState, ui: PlaybackUi, st: MpvState) {
    val item = ui.current ?: return
    Column(Modifier.fillMaxSize().padding(Dimens.md), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(app, item, Modifier.size(96.dp).clip(MaterialTheme.shapes.medium), iconSize = 40)
            Column(Modifier.weight(1f).padding(start = Dimens.md)) {
                Text(item.file.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(ui.queueName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TipButton(Icons.Rounded.OpenInFull, tr(MR.strings.back_to_the_large_window_t), onClick = app.nav::toggleMini)
        }
        // 当前这句歌词，没有歌词就不占位置
        val line = ui.lyrics?.takeIf { it.synced }?.let { l -> l.lines.getOrNull(l.indexAt(st.posMs))?.text?.replace('\n', ' ')?.takeIf { it.isNotBlank() } }
        if (line != null) Text(
            line, Modifier.fillMaxWidth().padding(top = Dimens.sm), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        var dragTo by remember { mutableStateOf<Long?>(null) }
        SeekSlider(st.posMs, st.durMs, Modifier.height(28.dp), onDrag = { dragTo = it }) { app.playback.seekTo(it) }
        Times(dragTo ?: st.posMs, st.durMs)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Transport(app, ui, st, small = true) }
    }
}

/** 播放队列：点一下播放；鼠标移到一行上可以上移、下移、移出 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun QueuePane(app: AppState, ui: PlaybackUi, modifier: Modifier) {
    val items = ui.queue.items; val cur = ui.queue.index
    var confirmClear by remember { mutableStateOf(false) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr(MR.strings.queue_3, ui.queue.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = Dimens.md))
            QuietText({ confirmClear = true }) { Text(tr(MR.strings.clear_2)) }
        }
        val mixed = remember(items) { items.any { it.isVideo } && items.any { !it.isVideo } }
        val titles = remember(items) { Format.videoTitles(items.filter { it.isVideo }.map { it.file.title }) }
        val qState = rememberLazyListState()
        LaunchedEffect(cur) {
            // 当前这首已经看得见就不动，免得整理队列时列表乱跳
            if (cur >= 0 && qState.layoutInfo.visibleItemsInfo.none { it.index == cur }) qState.animateScrollToItem((cur - 2).coerceAtLeast(0))
        }
        // 移出一个后下面的会顶上来：连着点叉时，差一点点偏了不能当成点了那一行（会换歌）
        var removedAt by remember { mutableStateOf(0L) }
        LazyColumn(state = qState) {
            itemsIndexed(items, key = { _, s -> s.uid }) { i, s ->
                var hover by remember { mutableStateOf(false) }
                val playing = i == cur
                Row(
                    Modifier.fillMaxWidth().height(44.dp).clip(MaterialTheme.shapes.small)
                        .background(if (hover) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f) else Color.Transparent)
                        .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Enter) { hover = true }
                        .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Exit) { hover = false }
                        .clickable { if (System.currentTimeMillis() - removedAt > 600) app.playback.jumpTo(i) }.padding(start = Dimens.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (mixed) Icon(if (s.isVideo) Icons.Rounded.Movie else Icons.Rounded.MusicNote, null, Modifier.padding(end = Dimens.sm).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        titles[s.file.title] ?: s.file.title, Modifier.weight(1f).padding(end = Dimens.sm), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    if (playing && !hover) Icon(Icons.Rounded.GraphicEq, tr(MR.strings.now_playing), Modifier.padding(end = Dimens.md).size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    if (hover) {
                        // 随机播放时顺序是打乱的，移动只改列表不改播放顺序，所以不给移动
                        if (!ui.queue.shuffle) {
                            TipButton(Icons.Rounded.KeyboardArrowUp, tr(MR.strings.move_up), Modifier.size(32.dp), enabled = i > 0) { app.playback.move(i, i - 1) }
                            TipButton(Icons.Rounded.KeyboardArrowDown, tr(MR.strings.move_down), Modifier.size(32.dp), enabled = i < items.lastIndex) { app.playback.move(i, i + 1) }
                        }
                        TipButton(Icons.Rounded.Close, tr(MR.strings.remove_from_queue), Modifier.size(32.dp)) { removedAt = System.currentTimeMillis(); app.playback.remove(i) }
                    }
                }
            }
        }
    }
    if (confirmClear) Confirm(tr(MR.strings.clear_the_queue), tr(MR.strings.playback_will_stop_your_files_arent), tr(MR.strings.clear_2), { confirmClear = false }) { app.playback.clear(); app.nav.back() }
}

private val LyricFade = Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun LyricsPane(app: AppState, ui: PlaybackUi, st: MpvState, modifier: Modifier, fontSp: Int) {
    val lyrics = ui.lyrics
    if (lyrics == null || lyrics.lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(tr(MR.strings.no_lyrics), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        return
    }
    val cur = if (lyrics.synced) lyrics.indexAt(st.posMs) else -1
    val list = rememberLazyListState()
    var userScrolledAt by remember { mutableStateOf(0L) }
    // 自己滚动看别的句子时，停手 5 秒后才回到当前句
    LaunchedEffect(cur, userScrolledAt) {
        val wait = userScrolledAt + 5000 - System.currentTimeMillis()
        if (wait > 0) kotlinx.coroutines.delay(wait)
        if (cur >= 0) list.animateScrollToItem(cur)
    }
    var editing by remember { mutableStateOf<app.remoteplayer.util.LyricLine?>(null) }
    // 大字、靠左、不居中：每一句从同一条线开始，换句时眼睛不用左右找。上下两头淡出
    BoxWithConstraints(modifier) {
    LazyColumn(
        Modifier.fillMaxSize().onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll) { userScrolledAt = System.currentTimeMillis() }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(LyricFade, blendMode = BlendMode.DstIn) },
        // 上面留的空就是当前句停的高度，滚到那一句正好
        state = list, contentPadding = PaddingValues(top = if (lyrics.synced) maxHeight * 0.3f else maxHeight * 0.08f, bottom = maxHeight * 0.5f),
    ) {
        itemsIndexed(lyrics.lines) { i, line ->
            val active = i == cur
            val lt = LocalTiming.current
            val scale by animateFloatAsState(if (active || !lyrics.synced) 1f else 0.94f, androidx.compose.animation.core.tween(lt.hero.coerceAtLeast(1), easing = Motion.decelerate))
            val alpha by animateFloatAsState(if (active) 1f else if (lyrics.synced) 0.36f else 0.86f, androidx.compose.animation.core.tween(lt.hero.coerceAtLeast(1)))
            // 右键修改这一句（只改文字，不改时间）
            androidx.compose.foundation.ContextMenuArea(items = {
                if (lyrics.synced && line.text.isNotBlank()) listOf(androidx.compose.foundation.ContextMenuItem(tr(MR.strings.edit_this_line)) { editing = line }) else emptyList()
            }) {
            Text(
                line.text.ifBlank { "♪" },
                Modifier.fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) }
                    .clip(MaterialTheme.shapes.small).clickable(enabled = lyrics.synced) { app.playback.seekTo(line.timeMs) }.padding(horizontal = Dimens.sm, vertical = if (lyrics.synced) 10.dp else 6.dp),
                fontSize = fontSp.sp, lineHeight = (fontSp * 1.35f).sp,
                // 字重不变，免得唱到时换行的位置跟着跳
                fontWeight = if (lyrics.synced) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            )
            }
        }
    }
    }
    editing?.let { line -> LyricEditDialog(app, ui, line) { editing = null } }
}

@Composable
private fun LyricEditDialog(app: AppState, ui: PlaybackUi, line: app.remoteplayer.util.LyricLine, onDismiss: () -> Unit) {
    val item = ui.current ?: return
    var text by remember(line) { mutableStateOf(line.text) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val multi = line.text.contains('\n')
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(MR.strings.edit_lyrics, Format.time(line.timeMs))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(
                    tr(MR.strings.this_changes_the_songs_lrc_file_a) +
                        if (multi) "\n" + tr(MR.strings.several_lines_share_this_time_such_as) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it; error = null }, Modifier.fillMaxWidth().focusRequester(autoFocus()), singleLine = !multi,
                    isError = error != null, supportingText = error?.let { { Text(it) } },
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = !busy && text.isNotBlank() && text.trim() != line.text, onClick = {
                scope.launch {
                    busy = true
                    runCatching { app.api.editLyricLine(item.root, item.file.path, line.timeMs, line.text, text.trim()) }
                        .onSuccess { app.playback.reloadLyrics(); app.toast(tr(MR.strings.lyrics_saved)); onDismiss() }
                        .onFailure { error = it.message ?: tr(MR.strings.couldnt_save) }
                    busy = false
                }
            }) { Text(tr(MR.strings.save)) }
        },
        dismissButton = { QuietText(onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}
