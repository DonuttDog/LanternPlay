package app.remoteplayer.playback

import app.remoteplayer.i18n.*
import app.remoteplayer.text.wordsLocale
import app.remoteplayer.data.ProgressSync
import app.remoteplayer.data.MediaEvents
import app.remoteplayer.storage.Privacy
import app.remoteplayer.storage.LocalStore
import app.remoteplayer.storage.Settings
import app.remoteplayer.library.MediaRepo
import app.remoteplayer.net.Api
import android.content.Context
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.LongAudio
import app.remoteplayer.data.ProgressPolicy
import app.remoteplayer.data.Root
import app.remoteplayer.net.ApiException
import app.remoteplayer.net.Route
import app.remoteplayer.storage.External
import app.remoteplayer.storage.PlayMode
import app.remoteplayer.storage.RemoteQuality
import app.remoteplayer.storage.ResumeMode
import app.remoteplayer.playback.SavedItem
import app.remoteplayer.util.Format
import app.remoteplayer.util.Lyrics
import app.remoteplayer.util.Notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** 所在文件夹的名字 */
val QueueItem.folder: String get() = if (External.isExternal(root.key)) root.title else Format.nameOf(Format.parentOf(file.path)).ifEmpty { root.title }

/** 一条可选的音轨或字幕轨（group/track 是在 player.currentTracks 里的位置） */
data class TrackOpt(val group: Int, val track: Int, val label: String, val selected: Boolean)

/** 断点续播提示 */
data class ResumePrompt(val positionMs: Long, val ask: Boolean)

/** 不常变化的部分；播放进度在 [Playback.time] 里，免得每一跳都重画整个页面 */
data class PlaybackUi(
    val queue: PlayQueue<QueueItem> = PlayQueue(),
    val folderName: String = "",
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    /** 歌曲文件里内嵌的封面 */
    val artwork: ByteArray? = null,
    // 以下只对视频有意义
    val speed: Float = 1f,
    val autoNext: Boolean = true,
    val transcoding: Boolean = false,
    /** 不在局域网时降低画质（电脑转码）：0 原画，1 720p，2 480p */
    val quality: Int = 0,
    /** [quality] 是「自动」根据卡顿选的，不是固定省流 */
    val autoQuality: Boolean = false,
    val subtitlesOn: Boolean = true,
    val subOffsetMs: Long = 0,
    val resume: ResumePrompt? = null,
    val error: String? = null,
    val videoSize: VideoSize = VideoSize.UNKNOWN,
    val audioTracks: List<TrackOpt> = emptyList(),
    val textTracks: List<TrackOpt> = emptyList(),
) {
    val current: QueueItem? get() = queue.current
    val mode: PlayMode get() = PlayMode.of(queue)
}

data class PlayTime(val positionMs: Long = 0, val durationMs: Long = 0)
data class LyricsState(val loading: Boolean = false, val lyrics: Lyrics? = null)
data class SleepTimer(val endAt: Long? = null, val afterCurrent: Boolean = false) {
    val active get() = endAt != null || afterCurrent
}

/**
 * 手机上的播放：全 App 只有这一个播放器、一个队列，视频和歌曲混在一起放。
 *
 * 队列以 [PlaybackUi.queue] 为准，播放器里只放当前这一个，外加预先加载的下一首歌（歌曲之间无缝衔接）。
 * 播放页把画面接到 [player] 上；离开页面就只剩声音，回来继续看，不用重新加载。
 * 通知栏、锁屏、耳机通过 [PlaybackService] 的会话控制，最后也都调用这里。
 */
@OptIn(UnstableApi::class)
class Playback(
    private val context: Context, private val api: Api, private val repo: MediaRepo, private val settings: Settings, private val store: LocalStore, private val privacy: Privacy,
    private val events: MediaEvents, private val progress: ProgressSync, private val cache: () -> StreamCache?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 播放器一共从电脑收到了多少字节（看是网慢还是网断） */
    private val received = AtomicLong()
    val player: ExoPlayer = PlayerFactory.create(context, api, onBytes = { received.addAndGet(it.toLong()) }, cache = cache)
    /** 交给系统会话用的那一层 */
    val sessionPlayer = SessionPlayer(this)

    private val _ui = MutableStateFlow(PlaybackUi(autoNext = settings.videoAutoNext.value))
    val ui: StateFlow<PlaybackUi> = _ui.asStateFlow()
    private val _time = MutableStateFlow(PlayTime())
    val time: StateFlow<PlayTime> = _time.asStateFlow()
    private val _storyboard = MutableStateFlow<Storyboard?>(null)
    /** 当前视频的进度预览图（可能还没生成好） */
    val storyboard: StateFlow<Storyboard?> = _storyboard.asStateFlow()
    private val _lyrics = MutableStateFlow(LyricsState())
    val lyrics: StateFlow<LyricsState> = _lyrics.asStateFlow()
    private val _line = MutableStateFlow<String?>(null)
    /** 当前这一句歌词（播放条、桌面歌词、状态栏用） */
    val currentLyricLine: StateFlow<String?> = _line.asStateFlow()
    private val _nextLine = MutableStateFlow<String?>(null)
    /** 下一句歌词（桌面歌词两行显示用） */
    val nextLyricLine: StateFlow<String?> = _nextLine.asStateFlow()
    private val _sleep = MutableStateFlow(SleepTimer())
    val sleep: StateFlow<SleepTimer> = _sleep.asStateFlow()
    private val _messages = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val messages: SharedFlow<Notice> = _messages.asSharedFlow()
    private fun say(text: String) { _messages.tryEmit(Notice(text)) }

    /** 播放器里真正装着的那一项；切换途中为 null，这时播放器报的位置不能记到新文件上 */
    private var loaded: QueueItem? = null
    private var loadedAt = 0L
    /** 刚清过记录、还在放的那一项：这一次不再记，不然又写回来。换成别的以后就作废（见 [begin]） */
    private var unrecorded: Long? = null
    /** 已经预先加载了下一首时，自动接过去之后的队列 */
    private var upcoming: PlayQueue<QueueItem>? = null
    /** 转码流从这里开始：对外的进度 = offsetMs + 播放器的进度 */
    private var offsetMs = 0L
    private var transcodeDurationMs = 0L
    private var subOffsetMs = 0L
    private var videoSpeed = 1f
    private var netRetries = 0
    /** 连续放不了的次数：都放不了时停下来，不一直往下跳 */
    private var failures = 0

    // ---- 外网自动画质（规则见 AutoQuality） ----
    private val autoQuality = AutoQuality()
    /** 这个视频已经正常放起来过（之后的缓冲才算卡顿）；拖动进度引起的缓冲不算 */
    private var readyOnce = false
    private var seeking = false
    private var stallJob: Job? = null
    /** 现在这次缓冲是因为断网，不是网慢 */
    private var outage = false

    /** 断网停下了，等网络回来接着放 */
    private var waitJob: Job? = null
    private var waitSince = 0L
    /** 现在没有声音，但一会儿会自己接着放：在等网络，或者来电话临时让出了声音 */
    val willResume: Boolean
        get() = waitJob?.isActive == true || player.playWhenReady && player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE

    /** 播放页正显示着 */
    private var pageVisible = false
    /** 刚点了视频，播放页马上会打开 */
    private var opening = false
    /** 因为离开播放页而停下的，回来时接着放 */
    private var pausedByLeaving = false

    private var controller: MediaController? = null
    private var connecting = false
    private var loadJob: Job? = null
    private var preloadJob: Job? = null
    private var subJob: Job? = null
    private var lyricsJob: Job? = null
    private var tickJob: Job? = null
    private var lastSave = 0L

    val current: QueueItem? get() = _ui.value.current
    val position: Long get() = if (loaded != null) offsetMs + player.currentPosition.coerceAtLeast(0) else _time.value.positionMs
    val duration: Long
        get() = when {
            loaded == null -> _time.value.durationMs
            _ui.value.transcoding -> transcodeDurationMs
            else -> player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        }

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) = tick()
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) onAdvanced(mediaItem)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) onReady() else if (state == Player.STATE_ENDED) onEnded()
                watchStalls(state)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { netRetries = 0; failures = 0; waitSince = 0; startTicker(); tellOpened() } else { saveProgress(); saveQueuePosition() }
            }
            override fun onMediaMetadataChanged(m: MediaMetadata) {
                if (loaded?.isVideo == false) _ui.update { it.copy(artwork = m.artworkData) }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0) _ui.update { it.copy(videoSize = videoSize) }
            }
            override fun onPlayerError(error: PlaybackException) = onError(error)
            override fun onTracksChanged(tracks: Tracks) = updateTracks(tracks)
        })
        // 后台走得慢（见 TickRules）：回到前台马上按前台的节奏刷新
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { if (tickJob?.isActive == true) { tickJob?.cancel(); tickJob = null; startTicker() } }
        })
        restore()
    }

    /** 连上后台服务：系统里的播放控制由它显示，连着它也不会被系统回收 */
    fun connect() {
        if (controller?.isConnected == true || connecting) return
        connecting = true
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        future.addListener({ connecting = false; controller = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(context))
    }

    // ---------- 开始播放 ----------

    private fun modePref(video: Boolean) = if (video) settings.videoMode else settings.musicMode

    /**
     * 播放一份列表（图片会被去掉）。[start] 是点的那个；null 表示「顺序播放 / 随机播放」按钮，由 [shuffle] 说明是哪个。
     * 播放方式歌曲和视频各记各的，免得追剧时被听歌的随机打乱。
     */
    fun play(root: Root, files: List<FileEntry>, start: FileEntry?, folderName: String, shuffle: Boolean? = null) {
        val list = files.filter { it.playable }
        if (list.isEmpty()) return
        val video = (start ?: list.first()).isVideo
        val pref = modePref(video)
        // 「顺序播放」「随机播放」按钮只管这一次，不改记住的方式；顺序播放也不沿用单个循环
        val mode = when {
            shuffle == true -> PlayMode.SHUFFLE
            shuffle == false && (pref.value == PlayMode.SHUFFLE || pref.value == PlayMode.LOOP_ONE) -> if (video) PlayMode.SEQUENTIAL else PlayMode.LOOP_ALL
            else -> pref.value
        }
        saveProgress()
        // 自己排过的队列被换掉时，给几秒钟反悔；没排过的照旧直接换
        val before = if (_ui.value.queue.edited) snapshot() else null
        failures = 0; videoSpeed = 1f
        val q = PlayQueue.of(list.map { QueueItem(root, it) }, start?.let { s -> list.indexOfFirst { it.path == s.path } }, mode.shuffle, mode.repeat)
        _ui.update { it.copy(queue = q, folderName = folderName) }
        val first = q.current ?: return
        opening = first.isVideo
        if (!first.isVideo) {
            val folder = Format.parentOf(first.file.path)
            events.heard(root, folder, Format.nameOf(folder).ifEmpty { root.title })
        }
        begin()
        saveQueue()
        if (before != null) _messages.tryEmit(undo(tr(MR.strings.switched_to_a_new_list)) { bringBack(before) })
    }

    private fun snapshot() = _ui.value.let { QueueSnapshot(it.queue, it.folderName, position, duration, it.isPlaying) }

    /** 移除过几次媒体库 */
    private var removals = 0

    /** 带「撤销」的提示。中间移除过媒体库就不能撤销了：那个库的文件会带着名字回来，再存进手机里 */
    private fun undo(text: String, back: () -> Unit): Notice {
        val at = removals
        return Notice.undo(text) { if (removals == at) back() else say(tr(MR.strings.this_cant_be_undone_anymore)) }
    }

    /** 回到 [s] 那时候：原来在放就从原来的位置接着放，停着的还停着 */
    private fun bringBack(s: QueueSnapshot) {
        saveProgress()
        failures = 0
        if (s.playing && audible(s.queue.current)) {
            _ui.update { it.copy(queue = s.queue, folderName = s.folderName) }
            begin(s.posMs)
        } else {
            standBy(s.posMs)
            _ui.update { it.copy(queue = s.queue, folderName = s.folderName) }
            _time.value = PlayTime(s.posMs, s.durMs)
            loadExtras(s.queue.current)
        }
        saveQueue()
    }

    /**
     * 开始放队列里的当前项。[fromMs] 为 null：视频按「断点续播」的设置，长音频从上次听到的地方，歌曲从头。
     * [auto] 是自己接上的下一个：看过一半的视频直接从上次的位置接着放，不弹询问。
     */
    private fun begin(fromMs: Long? = null, play: Boolean = true, auto: Boolean = false) {
        val item = current ?: return
        connect()
        listOf(loadJob, preloadJob, subJob, waitJob).forEach { it?.cancel() }
        if (item.uid != unrecorded) unrecorded = null
        loaded = null; upcoming = null; waitSince = 0
        offsetMs = 0; transcodeDurationMs = 0; netRetries = 0
        pausedByLeaving = false
        subOffsetMs = store.subOffset(item.itemKey)

        val saved = if (item.isVideo && fromMs == null) store.records.position(item.root, item.file.path)?.positionMs else null
        val plan = StartRules.plan(item.isVideo, fromMs, play, auto, watching = pageVisible || opening, settings.resumeMode.value, saved)
        val (mode, canResume, prompt, videoFrom, start) = plan
        val heard = if (item.isVideo || fromMs != null) null else store.records.listening(item.root, item.file.path)?.positionMs
        val from = heard ?: videoFrom
        val link = api.connection.link.value
        // 下载到手机上的不走网络，也就不用降画质
        val remote = item.isVideo && !item.root.isLocal && link != null && link.route != Route.LAN && !repo.isDownloaded(item.root, item.file.path)
        val autoQ = remote && settings.remoteQuality.value == RemoteQuality.AUTO
        val quality = StartRules.quality(remote, settings.remoteQuality.value) { autoQuality.startLevel(link!!.route) }
        val saver = quality > 0

        _ui.update {
            it.copy(
                error = null, transcoding = false, quality = quality, autoQuality = autoQ, resume = prompt, subOffsetMs = subOffsetMs, artwork = null, isPlaying = start,
                buffering = start, speed = if (item.isVideo) videoSpeed else 1f, videoSize = VideoSize.UNKNOWN, audioTracks = emptyList(), textTracks = emptyList(),
            )
        }
        _time.value = PlayTime(from, 0)
        if (!item.isVideo) store.heard(item.root, item.file.path)
        if (heard != null) _messages.tryEmit(Notice(tr(MR.strings.playing_from, Format.time(heard)), tr(MR.strings.start_over)) { if (current?.uid == item.uid) seekTo(0) })
        loadExtras(item)
        loadJob = scope.launch {
            if (saver) { // 省流：一开始就由电脑转码成 720p / 480p
                transcodeDurationMs = probeDuration(item, orElse = 0L)
                transcode(item, from, start)
            } else {
                val m = try { mediaItem(item, repo.streamUri(item.root, item.file.path)) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    fail(item, tr(MR.strings.cant_open, e.message), gone = e is ApiException); return@launch
                }
                commit(item, m, from, start)
            }
            if (prompt != null && !prompt.ask) hidePromptLater(item)
            if (canResume) syncProgress(item, from, mode)
        }
        if (loaded == null) player.pause() // 还在准备（转码、等字幕）：先让上一个停下
    }

    /** 装进播放器 */
    private fun commit(item: QueueItem, m: MediaItem, posMs: Long, play: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !(pageVisible || opening)).build()
        player.setPlaybackSpeed(if (item.isVideo) videoSpeed else 1f)
        player.setMediaItem(m, posMs)
        player.prepare()
        player.playWhenReady = play
        readyOnce = false; seeking = false; outage = false; autoQuality.newItem()
        loaded = item; loadedAt = System.currentTimeMillis()
        preload()
        tick()
    }

    /** 转码流不带总长，要问电脑；问不到用 [orElse]。等的时候换了别的就停在这里，不能接着把旧的装进播放器 */
    private suspend fun probeDuration(item: QueueItem, orElse: Long): Long =
        try { api.probeDuration(item.root, item.file.path) } catch (e: CancellationException) { throw e } catch (_: Exception) { orElse }

    private suspend fun transcode(item: QueueItem, atMs: Long, play: Boolean) {
        offsetMs = atMs
        val m = mediaItem(item, api.transcodeUrl(item.root, item.file.path, atMs, _ui.value.quality))
        _ui.update { it.copy(transcoding = true, error = null) }
        commit(item, m, 0, play)
    }

    /** 在别的设备上看过的话，电脑上有更新的进度：已经开始放了也跳过去 */
    private suspend fun syncProgress(item: QueueItem, startedAt: Long, mode: ResumeMode) {
        val changed = progress.pull(item.root, item.file.path)
        if (loaded?.uid != item.uid) return
        when (val d = ResumeRules.afterRemote(changed, store.records.position(item.root, item.file.path)?.positionMs, mode, startedAt)) {
            AfterRemote.Nothing -> {}
            is AfterRemote.Ask -> { player.pause(); _ui.update { it.copy(resume = ResumePrompt(d.atMs, true)) } }
            is AfterRemote.Seek -> {
                seekTo(d.atMs)
                _ui.update { it.copy(resume = if (d.showPrompt) ResumePrompt(d.atMs, false) else null) }
                hidePromptLater(item)
            }
        }
    }

    private fun hidePromptLater(item: QueueItem) = scope.launch {
        delay(7000)
        if (current?.uid == item.uid) _ui.update { it.copy(resume = it.resume?.takeIf { r -> r.ask }) }
    }

    private suspend fun mediaItem(item: QueueItem, url: String): MediaItem {
        val subs = item.file.subs.mapIndexedNotNull { i, p ->
            val mime = when (Format.ext(p)) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                else -> MimeTypes.TEXT_SSA
            }
            // 转码流从 offsetMs 开始计时，字幕要一起前移，再叠加用户设置的延迟
            val uri = try { repo.subtitleUri(item.root, p, subOffsetMs - offsetMs) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@mapIndexedNotNull null }
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri)).setMimeType(mime).setLabel(Format.nameOf(p))
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0).build()
        }
        val art = when {
            item.root.isLocal -> if (item.isVideo) null else repo.coverModel(item.root, item.file.path)
            // 这个地址会经系统媒体信息给到有通知权限的 App 和车机，不能带令牌；取图时由 [Api.client] 放进请求头。
            // 下载了的用手机上的缩略图 / 封面，离线时通知栏也有图
            else -> repo.downloads.artOf(item.root, item.file.path)?.let { Uri.fromFile(it).toString() }
                ?: if (item.isVideo) api.thumbUrl(item.root, item.file.path, token = false) else api.coverUrl(item.root, item.file.path, token = false)
        }
        // 不在家时直接读电脑原文件的，存进手机上的播放缓存（见 StreamCache）
        val cacheKey = StreamCache.keyFor(
            item.root, item.file, url, api.connection.link.value?.route, repo.isPrivate(item.root), settings.streamCacheMb.value * 1024L * 1024,
        )
        return MediaItem.Builder()
            .setMediaId(item.file.path).setTag(item.uid).setUri(url).setSubtitleConfigurations(subs).setCustomCacheKey(cacheKey)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title).setDisplayTitle(item.title).setArtist(item.folder).setAlbumTitle(item.folder)
                    .setArtworkUri(art?.let(Uri::parse))
                    .setIsPlayable(true).setIsBrowsable(false)
                    .setExtras(Bundle().apply { putString("root", item.root.key) })
                    .build(),
            ).build()
    }

    /** 下一个也是歌时先装进播放器，接上时没有停顿 */
    private fun preload() {
        preloadJob?.cancel()
        upcoming = null
        val i = player.currentMediaItemIndex
        if (player.mediaItemCount > i + 1) player.removeMediaItems(i + 1, player.mediaItemCount)
        val cur = loaded ?: return
        if (cur.isVideo || _ui.value.transcoding || _sleep.value.afterCurrent) return
        val q = _ui.value.queue.afterEnd() ?: return
        val n = q.current ?: return
        if (n.isVideo || n.uid == cur.uid) return
        // 听到一半的长音频要从那里接着放；无缝接上的只能从头开始
        if (store.records.listening(n.root, n.file.path) != null) return
        preloadJob = scope.launch {
            val m = runCatching { mediaItem(n, repo.streamUri(n.root, n.file.path)) }.getOrNull() ?: return@launch
            if (isActive && loaded?.uid == cur.uid) { player.addMediaItem(m); upcoming = q }
        }
    }

    // ---------- 播放器的事件 ----------

    /** 播放器自己接到了预先加载的下一首 */
    private fun onAdvanced(m: MediaItem?) {
        val q = upcoming ?: return
        val item = q.current ?: return
        if (m?.localConfiguration?.tag != item.uid) return
        upcoming = null
        loaded?.let { store.records.saveListening(it.root, it.file.path, 0, 0) } // 上一个放完了
        loaded = item; loadedAt = System.currentTimeMillis()
        unrecorded = null
        netRetries = 0
        player.removeMediaItems(0, player.currentMediaItemIndex)
        _ui.update { it.copy(queue = q, artwork = player.mediaMetadata.artworkData, error = null, resume = null) }
        tellOpened()
        loadExtras(item)
        preload()
        saveQueue()
    }

    private var told: QueueItem? = null
    /** 真的放起来了，就不再是「新加的」；只是备好、停在开头的不算（睡眠定时停下后的下一集）。一个只报一次 */
    private fun tellOpened() {
        val item = loaded?.takeIf { it !== told && player.playWhenReady } ?: return
        told = item
        events.started(item.root, item.file.path)
    }

    private fun onReady() {
        val item = loaded ?: return
        checkPicture(player.currentTracks)
        tellOpened()
        if (item.isVideo) events.videoReady(item.root, item.file.path, item.file.name, record = item.uid != unrecorded)
    }

    private fun onEnded() {
        val item = loaded ?: return
        saveProgress(ended = true)
        val q = _ui.value.queue
        val n = q.afterEnd()
        when {
            _sleep.value.afterCurrent -> {
                stopBySleep()
                if (n != null && n.current?.uid != item.uid) { _ui.update { it.copy(queue = n) }; begin(play = false, auto = true); saveQueue() }
            }
            item.isVideo && !_ui.value.autoNext && q.repeat != Repeat.ONE -> player.pause()
            n == null -> { player.pause(); say(tr(MR.strings.reached_the_end_of_the_list)) }
            // 单个循环：重放当作刚打开，不然紧跟着又报一次「看到 0」，把刚报的「看完」盖掉
            n.current?.uid == item.uid -> { loadedAt = System.currentTimeMillis(); seekTo(0); player.play() }
            else -> go(n, auto = true)
        }
    }

    private fun onError(e: PlaybackException) {
        val item = loaded ?: return
        val at = position
        _time.value = PlayTime(at, duration)
        val transcoding = _ui.value.transcoding
        val http = generateSequence(e.cause) { it.cause }.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode ?: 0
        when (val d = ErrorRules.decide(e.errorCode, e.errorCodeName, item.root.isLocal, repo.isDownloaded(item.root, item.file.path), transcoding, netRetries, http)) {
            is OnError.Fail -> fail(item, d.reason, network = d.network, wait = WaitRules.worth(item.root.isLocal, d.network, http))
            OnError.Reconnect -> {
                netRetries++
                val play = player.playWhenReady // 停着的时候断了，重新连上也还停着
                loadJob = scope.launch {
                    api.connection.invalidate()
                    delay(500)
                    if (api.connection.probe() == null) fail(item, tr(MR.strings.cant_connect_to_the_pc_2, api.connection.lastError.value ?: tr(MR.strings.network_unavailable)), network = true, wait = true)
                    else if (_ui.value.transcoding) transcode(item, at, play)
                    else restart(item, at, play)
                }
            }
            OnError.Transcode -> useTranscode(item, at)
        }
    }

    private fun useTranscode(item: QueueItem, at: Long) {
        say(tr(MR.strings.this_phone_cant_play_it_directly_so_the))
        transcodeDurationMs = duration
        _ui.update { it.copy(transcoding = true) }
        loadJob?.cancel()
        loadJob = scope.launch {
            transcodeDurationMs = probeDuration(item, orElse = 0L)
            transcode(item, at, true)
        }
    }

    /** 手机认不出画面的编码时不报错，只是没有画面（常见于老的 avi、mpg）：也改由电脑转码 */
    private fun checkPicture(tracks: Tracks) {
        val item = loaded?.takeIf { it.isVideo } ?: return
        if (_ui.value.transcoding || tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) return
        // 现代容器里没有画面轨的，多半本来就只有声音
        if (!tracks.containsType(C.TRACK_TYPE_VIDEO) && Format.ext(item.file.name).lowercase() in setOf("mp4", "m4v", "mov", "mkv", "webm")) return
        if (item.root.isLocal) say(tr(MR.strings.this_phone_cant_show_this_videos)) else useTranscode(item, position)
    }

    /** 放不了：正看着视频就把原因显示出来，否则跳到下一个。断网时不跳，跳了也一样放不了 */
    private fun fail(item: QueueItem, why: String, network: Boolean = false, gone: Boolean = false, wait: Boolean = false) {
        if (current?.uid != item.uid) return
        val told = waitSince > 0
        val waiting = wait && waitForNetwork(item, why)
        val reason = if (waiting) tr(MR.strings.it_will_continue_when_the_network_is, why) else why
        _ui.update { it.copy(isPlaying = false, buffering = false) }
        if (item.isVideo && (pageVisible || opening)) { _ui.update { it.copy(error = reason) }; return }
        if (network) { if (!told) say(reason); return } // 等网络时会反复试，只说一次
        failures++
        val cause = if (gone) tr(MR.strings.file_not_found) else reason
        // 提示可能在锁屏、别的 App 上面弹出来：私密库锁着时不报名字
        val name = if (privacy.hidden(item.root)) tr(MR.strings.this_item) else tr(MR.strings.text, item.title)
        if (PlayRules.shouldStop(failures, _ui.value.queue.size)) {
            failures = 0
            standBy()
            say(tr(MR.strings.cant_play_so_playback_stopped, name, cause))
        } else {
            say(tr(MR.strings.cant_play_skipping_to_the_next, name))
            go(_ui.value.queue.next(), auto = true)
        }
    }

    /**
     * 断网停下后（隧道、电梯、信号差），隔几秒找一次电脑，通了就从停下的地方接着放，最多等 10 分钟。
     * 用户按了暂停、换了别的、离开了不许在后台放的视频，或者在后台时别的 App 正在出声，都不接。返回 false 表示不等了。
     */
    private fun waitForNetwork(item: QueueItem, why: String): Boolean {
        waitJob?.cancel()
        val now = System.currentTimeMillis()
        if (waitSince == 0L) waitSince = now
        val since = waitSince
        if (now - since > WaitRules.GIVE_UP_MS || !player.playWhenReady) return false
        waitJob = scope.launch {
            var n = 0
            while (System.currentTimeMillis() - since < WaitRules.GIVE_UP_MS) {
                delay(WaitRules.nextMs(n++))
                if (!player.playWhenReady) break
                if (!audible(item) || api.connection.reconnect() == null) continue
                if (!player.playWhenReady) break
                if (!audible(item)) continue
                if (!pageVisible && context.getSystemService(android.media.AudioManager::class.java)?.isMusicActive == true) break
                again(item)
                return@launch
            }
            // 不等了：别再写着「会自己接着放」
            _ui.update { if (it.error == null) it else it.copy(error = why) }
        }
        return true
    }

    /** 停在当前项，不占用播放器 */
    private fun standBy(posMs: Long = 0) {
        listOf(loadJob, preloadJob, subJob, waitJob).forEach { it?.cancel() }
        loaded = null; upcoming = null; offsetMs = 0; waitSince = 0
        player.pause(); player.stop(); player.clearMediaItems()
        _time.value = PlayTime(posMs, 0)
        _ui.update { it.copy(isPlaying = false, buffering = false, artwork = null, resume = null, error = null, transcoding = false, quality = 0, autoQuality = false) }
    }

    // ---------- 播放页 ----------

    /** 播放页打开 / 离开（包括切到后台、锁屏） */
    fun setPageVisible(on: Boolean) {
        pageVisible = on; opening = false
        // 没人看画面时不解码视频
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build()
        val item = current ?: return
        if (on) {
            updateStoryboard()
            if (pausedByLeaving) { pausedByLeaving = false; if (item.isVideo) play() }
        } else if (item.isVideo) {
            saveProgress()
            if (!settings.videoBackgroundAudio.value && _ui.value.isPlaying) { pause(); pausedByLeaving = true }
        }
    }

    /** 现在轮到它的话，能不能放出来：没在看画面时，视频要开了「后台播放声音」才放 */
    private fun audible(i: QueueItem?) = i != null && (!i.isVideo || pageVisible || settings.videoBackgroundAudio.value)

    private fun updateStoryboard() {
        val item = current?.takeIf { it.isVideo && !it.root.isLocal && (pageVisible || opening) }
        if (item == null || _storyboard.value?.key != item.itemKey) {
            _storyboard.value?.close()
            _storyboard.value = item?.let { Storyboard(repo, it.root, it.file.path, scope) }
        }
    }

    // ---------- 控制 ----------

    /** 换到队列的另一个位置并播放 */
    private fun go(q: PlayQueue<QueueItem>, auto: Boolean = false) {
        saveProgress()
        val t = if (audible(q.current)) q else q.skipTo { !it.isVideo }
        _ui.update { it.copy(queue = t ?: q) }
        if (t != null) {
            if (t.current?.uid != q.current?.uid) say(tr(MR.strings.skipped_a_video_because_play_video))
            begin(auto = auto)
        } else {
            // 后面只剩视频，又不许在后台放：停在这里，打开播放页时接着放
            standBy()
            loadExtras(q.current)
            pausedByLeaving = true
            say(tr(MR.strings.a_video_is_next_open_the_player_to_keep))
        }
        saveQueue()
    }

    fun next() { if (current != null) go(_ui.value.queue.next()) }

    /** [restart]：歌曲放了一会儿时先回到开头（按钮的习惯）；滑动换歌总是直接到上一个。视频和长音频直接到上一个，不然放到哪就没了。正在放第一个时从头放它，不跳到最后一个 */
    fun previous(restart: Boolean = true) {
        val c = current ?: return
        val at = position
        val keeps = c.isVideo || LongAudio.isLong(duration)
        when (val p = PlayRules.previous(_ui.value.queue, at, keeps, ProgressPolicy.MIN_MS, restart, ::audible)) {
            is Previous.Go -> go(p.queue)
            Previous.Blocked -> say(tr(MR.strings.everything_before_this_is_video_open))
            is Previous.Restart -> {
                seekTo(0)
                if (p.canReturn) _messages.tryEmit(Notice(tr(MR.strings.playing_from_the_start), tr(MR.strings.back_to, Format.time(at))) { if (current?.uid == c.uid) seekTo(at) })
            }
        }
    }

    fun jumpTo(i: Int) = go(_ui.value.queue.jumpTo(i))

    /** 从别的 App「打开方式」打开：插到当前这个后面马上放，原来的队列留着 */
    fun playNow(root: Root, f: FileEntry, folderName: String) {
        val q = _ui.value.queue
        if (q.isEmpty || current == null) { play(root, listOf(f), f, folderName); return }
        if (!f.playable) return
        saveProgress()
        failures = 0; videoSpeed = 1f
        _ui.update { it.copy(queue = q.add(listOf(QueueItem(root, f)), next = true).jumpTo(q.index + 1)) }
        opening = f.isVideo // 播放页马上就打开，视频不要被当成后台跳过
        begin()
        saveQueue()
    }

    fun togglePlay() = if (_ui.value.isPlaying) pause() else play()

    /** 播放条上点了视频的播放键（不许后台放声音）：打开播放页后自动接着放 */
    fun playWhenShown() { if (current?.isVideo == true) pausedByLeaving = true }

    fun pause() {
        pausedByLeaving = false
        waitJob?.cancel(); waitSince = 0
        player.pause()
        if (loaded == null) { loadJob?.cancel(); _ui.update { it.copy(isPlaying = false, buffering = false) } }
        saveQueuePosition()
    }

    fun play() {
        val item = current ?: return
        connect()
        pausedByLeaving = false
        when {
            loaded == null -> begin(_time.value.positionMs.takeIf { it > 0 })
            player.playbackState == Player.STATE_ENDED ->
                if (item.isVideo || _ui.value.queue.size == 1) { seekTo(0); player.play() } else go(_ui.value.queue.next())
            player.playbackState == Player.STATE_IDLE -> retry()
            else -> player.play()
        }
        _ui.update { it.copy(resume = it.resume?.takeIf { r -> r.ask && !player.playWhenReady }) }
    }

    fun seekTo(ms: Long) {
        val d = duration
        val target = ms.coerceIn(0, if (d > 0) (d - 500).coerceAtLeast(0) else maxOf(ms, 0))
        val item = loaded
        if (item != null) {
            if (_ui.value.transcoding) {
                val play = player.playWhenReady
                loadJob?.cancel()
                loadJob = scope.launch { transcode(item, target, play) }
            } else { seeking = true; player.seekTo(target) }
        }
        _time.value = PlayTime(target, d)
        updateLyricLine(target)
    }

    fun seekBy(deltaMs: Long) = seekTo(position + deltaMs)

    /** 视频倍速；歌曲总是原速 */
    fun setSpeed(speed: Float) {
        videoSpeed = speed
        if (current?.isVideo != true) return
        player.setPlaybackSpeed(speed)
        _ui.update { it.copy(speed = speed) }
    }

    /** 出错后重试：重新连接电脑，从出错的位置接着放 */
    fun retry() {
        waitJob?.cancel(); waitSince = 0
        val item = loaded ?: return begin(_time.value.positionMs.takeIf { it > 0 })
        api.connection.invalidate()
        again(item)
    }

    private fun again(item: QueueItem) {
        val at = position
        netRetries = 0
        _ui.update { it.copy(error = null, buffering = true) }
        loadJob?.cancel()
        loadJob = scope.launch {
            // 放的是下载到手机上的：不用找电脑，离线也能重试
            if (!item.root.isLocal && (_ui.value.transcoding || !repo.isDownloaded(item.root, item.file.path))) {
                if (api.connection.probe() == null) { fail(item, tr(MR.strings.cant_connect_to_the_pc_2, api.connection.lastError.value ?: tr(MR.strings.network_unavailable)), network = true, wait = true); return@launch }
            }
            if (_ui.value.transcoding) transcode(item, at, true) else restart(item, at)
        }
    }

    /** 出错后从 [at] 重新放：手机上的副本不见了（放着的时候删了下载）就改从电脑读，刚下载好的改用手机上的，其余照原地址重来 */
    private suspend fun restart(item: QueueItem, at: Long, play: Boolean = true) {
        val uri = player.currentMediaItem?.localConfiguration?.uri
        val stale = if (uri?.scheme == "file") uri.path?.let { java.io.File(it).exists() } != true else repo.isDownloaded(item.root, item.file.path)
        if (stale) {
            val m = try { mediaItem(item, repo.streamUri(item.root, item.file.path)) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                fail(item, tr(MR.strings.cant_open, e.message), gone = e is ApiException); return
            }
            commit(item, m, at, play)
        } else { player.prepare(); player.seekTo(at); player.playWhenReady = play }
    }

    /** 关掉了播放缓存：正在放的这一项如果在往缓存里写，从当前位置重新打开（不再写） */
    fun dropCache() {
        if (player.currentMediaItem?.localConfiguration?.customCacheKey != null) reload()
    }

    /** 服务器地址或令牌变了，旧地址失效：从当前位置重新打开 */
    fun reload() {
        val item = loaded ?: return
        if (!item.root.isLocal) begin(position, play = player.playWhenReady)
    }

    fun cycleMode() = setMode(PlayMode.entries[(_ui.value.mode.ordinal + 1) % PlayMode.entries.size])

    fun setMode(mode: PlayMode) {
        _ui.update { it.copy(queue = it.queue.withShuffle(mode.shuffle).copy(repeat = mode.repeat)) }
        modePref(current?.isVideo == true).set(mode)
        preload()
        saveQueue()
        say(mode.title)
    }

    fun setAutoNext(on: Boolean) {
        settings.videoAutoNext.set(on)
        _ui.update { it.copy(autoNext = on) }
        say(if (on) tr(MR.strings.the_next_one_will_play_automatically) else tr(MR.strings.playback_stops_after_this_one))
    }

    fun restartFromBeginning() { seekTo(0); player.play(); _ui.update { it.copy(resume = null) } }

    /** 续播提示（询问模式）：选择「继续播放」 */
    fun continueFromSaved() {
        val r = _ui.value.resume ?: return
        seekTo(r.positionMs); player.play()
        _ui.update { it.copy(resume = null) }
    }

    // ---------- 音轨与字幕 ----------

    private fun updateTracks(tracks: Tracks) {
        fun list(type: Int): List<TrackOpt> {
            val out = mutableListOf<TrackOpt>()
            tracks.groups.forEachIndexed { gi, g ->
                if (g.type != type) return@forEachIndexed
                for (ti in 0 until g.length) {
                    if (!g.isTrackSupported(ti)) continue
                    val f = g.getTrackFormat(ti)
                    val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }
                        ?.let { Locale.forLanguageTag(it).getDisplayLanguage(wordsLocale()).ifBlank { it } }
                    val extra = if (type == C.TRACK_TYPE_AUDIO) f.channelCount.takeIf { it > 0 }?.let { if (it >= 6) tr(MR.strings.n1_channels, it - 1) else if (it == 2) tr(MR.strings.stereo) else trn(MR.plurals.channels, it, it) } else null
                    val label = listOfNotNull(f.label?.takeIf { it.isNotBlank() }, lang, extra).distinct().joinToString(" · ")
                        .ifEmpty { if (type == C.TRACK_TYPE_AUDIO) tr(MR.strings.audio_track, out.size + 1) else tr(MR.strings.subtitles, out.size + 1) }
                    out += TrackOpt(gi, ti, label, g.isTrackSelected(ti))
                }
            }
            return out
        }
        _ui.update { it.copy(audioTracks = list(C.TRACK_TYPE_AUDIO), textTracks = list(C.TRACK_TYPE_TEXT)) }
    }

    /** 切换音轨或字幕轨（type 是 C.TRACK_TYPE_AUDIO / C.TRACK_TYPE_TEXT） */
    fun selectTrack(type: Int, opt: TrackOpt) {
        val g = player.currentTracks.groups.getOrNull(opt.group) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, opt.track))
            .build()
        if (type == C.TRACK_TYPE_TEXT) _ui.update { it.copy(subtitlesOn = true) }
    }

    fun setSubtitles(on: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on).build()
        _ui.update { it.copy(subtitlesOn = on) }
    }

    /** 调整字幕延迟：换上带新 offset 的字幕地址，回到原位置继续播放。 */
    fun setSubOffset(ms: Long) {
        val item = loaded ?: return
        val v = ms.coerceIn(-600_000, 600_000)
        if (v == subOffsetMs) return
        subOffsetMs = v
        store.setSubOffset(item.itemKey, v)
        _ui.update { it.copy(subOffsetMs = v) }
        if (item.file.subs.isEmpty()) return
        // 连点时只在停下 0.6 秒后重新加载一次
        subJob?.cancel()
        subJob = scope.launch {
            delay(600)
            if (loaded?.uid != item.uid) return@launch
            val play = player.playWhenReady
            if (_ui.value.transcoding) transcode(item, position, play)
            else commit(item, mediaItem(item, repo.streamUri(item.root, item.file.path)), player.currentPosition, play)
        }
    }

    // ---------- 编辑队列 ----------

    /** 加入队列：[next]=true 紧接着当前这个播放，否则放到最后。队列是空的就停在第一个，等按播放 */
    fun enqueue(root: Root, files: List<FileEntry>, next: Boolean) {
        val list = files.filter { it.playable }
        if (list.isEmpty()) return
        if (_ui.value.queue.isEmpty) {
            val old = _ui.value.queue
            standBy()
            _ui.update { it.copy(queue = old.add(list.map { f -> QueueItem(root, f) }, next = false), folderName = MIXED_QUEUE) }
            loadExtras(current)
            saveQueue()
            say(tr(MR.strings.added_to_the_queue_press_play_to_start))
            return
        }
        _ui.update { it.copy(queue = it.queue.add(list.map { f -> QueueItem(root, f) }, next)) }
        preload(); saveQueue()
        say(PlayRules.added(list.map { it.title }, next))
    }

    /** 移出第 [i] 个，几秒内可以撤销；移出的正在放时，撤销会接着放它 */
    fun remove(i: Int) {
        val before = snapshot()
        val gone = before.queue.items.getOrNull(i) ?: return
        val after = before.queue.remove(i)
        edit(after)
        val left = _ui.value.folderName
        _messages.tryEmit(undo(if (privacy.isPrivate(gone.root)) tr(MR.strings.removed_from_the_queue) else tr(MR.strings.removed, gone.title)) {
            val name = _ui.value.folderName
            before.undoRemove(i, after, now = _ui.value.queue)?.let { edit(it, if (name == left) before.folderName else name) } ?: bringBack(before)
        })
    }
    fun move(from: Int, to: Int) = edit(_ui.value.queue.move(from, to))

    /** 媒体库移除后，它的文件也从队列里拿掉 */
    fun dropLibrary(key: String) {
        removals++
        if (_ui.value.queue.items.any { it.root.key == key }) edit(_ui.value.queue.filter { it.root.key != key })
    }

    /** 要清 [key] 这个库的记录：正在放的是它的，接着放，但这一次不再记 */
    fun stopRecording(key: String) { current?.takeIf { it.root.key == key }?.let { unrecorded = it.uid } }

    /** 换成编辑过的队列；正在放的那个被去掉时，接着放（或停在）新的当前项。[name] 是换好以后的列表名 */
    private fun edit(q: PlayQueue<QueueItem>, name: String = PlayRules.nameAfter(_ui.value.folderName, _ui.value.queue, q) { privacy.isPrivate(it.root) }) {
        if (q.isEmpty) { clear(); return }
        _ui.update { it.copy(folderName = name) }
        val old = current?.uid
        if (q.current?.uid == old) { _ui.update { it.copy(queue = q) }; preload(); saveQueue(); return }
        if (_ui.value.isPlaying) go(q) else {
            saveProgress(); standBy()
            _ui.update { it.copy(queue = q) }
            loadExtras(q.current)
            saveQueue()
        }
    }

    /** 清空队列并停止 */
    fun clear() {
        saveProgress(); standBy()
        _ui.update { it.copy(queue = PlayQueue(), folderName = "") }
        loadExtras(null)
        saveQueue()
    }

    // ---------- 歌词 ----------

    private fun loadExtras(item: QueueItem?) {
        updateStoryboard()
        lyricsJob?.cancel()
        _line.value = null; _nextLine.value = null
        val has = item != null && !item.isVideo && item.file.lyrics != null
        _lyrics.value = LyricsState(loading = has)
        if (has) loadLyrics(item)
    }

    private fun loadLyrics(item: QueueItem) {
        lyricsJob = scope.launch {
            val text = runCatching { repo.lyrics(item.root, item.file.path, item.file.lyrics) }.getOrNull()
            if (!isActive) return@launch
            _lyrics.value = LyricsState(false, text?.let { Lyrics.parse(it) })
            updateLyricLine(position)
        }
    }

    /** 修改歌词后重新读取 */
    fun reloadLyrics() { lyricsJob?.cancel(); current?.takeIf { !it.isVideo }?.let(::loadLyrics) }

    fun adjustLyricOffset(key: String, deltaMs: Long) = store.setLyricOffset(key, store.lyricOffset(key) + deltaMs)
    fun resetLyricOffset(key: String) = store.setLyricOffset(key, 0)

    private fun updateLyricLine(pos: Long) {
        val l = _lyrics.value.lyrics ?: return
        val i = l.indexAt(pos + store.lyricOffset(current?.itemKey ?: return))
        _line.value = l.lines.getOrNull(i)?.text
        _nextLine.value = if (l.synced) l.lines.drop(i + 1).firstOrNull { it.text.isNotBlank() }?.text else null
    }

    // ---------- 睡眠定时 ----------

    fun setSleepMinutes(minutes: Int) {
        _sleep.value = SleepTimer(endAt = System.currentTimeMillis() + minutes * 60_000L)
        say(trn(MR.plurals.playback_stops_in_minutes, minutes, minutes))
        preload(); startTicker()
    }

    fun setSleepAfterCurrent() {
        _sleep.value = SleepTimer(afterCurrent = true)
        preload() // 去掉预先加载的下一首，放完才会停
        say(tr(MR.strings.playback_stops_after_this_one_2))
    }

    fun cancelSleep() { _sleep.value = SleepTimer(); preload() }

    private fun stopBySleep() {
        _sleep.value = SleepTimer()
        pause()
        say(tr(MR.strings.stopped_by_the_sleep_timer))
    }

    // ---------- 外网自动画质 ----------

    /**
     * 看缓冲判断网速够不够：放起来之后 2 分钟里卡了 3 次，或者一次卡超过 6 秒（刚打开时等超过 10 秒），就降一档。
     * 只在「自动」时生效；拖动进度后的缓冲不算。
     */
    private fun watchStalls(state: Int) {
        val ui = _ui.value
        val item = loaded ?: return
        if (!ui.autoQuality || !item.isVideo) return
        when (state) {
            Player.STATE_READY -> {
                stallJob?.cancel()
                if (readyOnce && !seeking && !outage && autoQuality.recovered()) lowerQuality(item)
                readyOnce = true; seeking = false; outage = false
            }
            Player.STATE_BUFFERING -> if (player.playWhenReady && ui.quality < 2) {
                val limit = autoQuality.stallLimitMs(readyOnce)
                if (seeking && readyOnce) return
                stallJob?.cancel()
                stallJob = scope.launch {
                    val clock = StallClock(limit, received.get())
                    var slow = false
                    while (!slow) {
                        delay(1000)
                        if (loaded?.uid != item.uid || player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady) return@launch
                        slow = clock.tick(1000, received.get())
                        outage = clock.dead
                    }
                    lowerQuality(item)
                }
            }
            else -> stallJob?.cancel()
        }
    }

    private fun lowerQuality(item: QueueItem) {
        val ui = _ui.value
        if (ui.quality >= 2) return
        val next = ui.quality + 1
        autoQuality.lowered(next)
        stallJob?.cancel()
        say(if (next == 1) tr(MR.strings.the_connection_is_too_slow_so_the_pc_is) else tr(MR.strings.still_too_slow_dropping_to_480p))
        val at = position
        val play = player.playWhenReady
        val wasTranscoding = ui.transcoding
        if (!wasTranscoding) transcodeDurationMs = duration
        _ui.update { it.copy(quality = next) }
        loadJob?.cancel()
        loadJob = scope.launch {
            if (!wasTranscoding) transcodeDurationMs = probeDuration(item, orElse = transcodeDurationMs)
            transcode(item, at, play)
        }
    }

    // ---------- 进度与存盘 ----------

    private fun tick() {
        if (loaded == null) return
        val st = player.playbackState
        val active = st == Player.STATE_READY || st == Player.STATE_BUFFERING
        val playing = player.playWhenReady && active && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        val buffering = st == Player.STATE_BUFFERING || loadJob?.isActive == true && st == Player.STATE_IDLE
        _ui.update { if (it.isPlaying == playing && it.buffering == buffering) it else it.copy(isPlaying = playing, buffering = buffering) }
        if (active || st == Player.STATE_ENDED) {
            _time.value = PlayTime(position, duration)
            updateLyricLine(position)
        }
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                tick()
                val shown = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                val end = _sleep.value.endAt
                if (end != null && System.currentTimeMillis() >= end) stopBySleep()
                if (player.isPlaying) {
                    if (System.currentTimeMillis() - lastSave > 5000) { saveProgress(periodic = true); saveQueuePosition() }
                } else if (_sleep.value.endAt == null) break
                delay(TickRules.nextMs(shown, if (shown || _lyrics.value.lyrics?.synced != true) null else nextLineIn()))
            }
        }
    }

    /** 离下一句歌词还有多少毫秒；后面没有了返回 null */
    private fun nextLineIn(): Long? {
        val l = _lyrics.value.lyrics ?: return null
        val at = position + store.lyricOffset(current?.itemKey ?: return null)
        return l.lines.getOrNull(l.indexAt(at) + 1)?.let { it.timeMs - at }
    }

    /** 记下视频看到哪里，并同步给电脑（看完时存的是 0） */
    private fun saveProgress(ended: Boolean = false, periodic: Boolean = false) {
        lastSave = System.currentTimeMillis()
        val item = loaded?.takeIf { it.uid != unrecorded } ?: return
        val d = duration
        if (!item.isVideo) {
            // 刚打开时位置还不准
            if (ResumeRules.shouldSave(d, asking = false, ended, System.currentTimeMillis() - loadedAt)) store.records.saveListening(item.root, item.file.path, if (ended) d else position, d, periodic)
            return
        }
        // 还在问要不要续播、刚打开时，位置都不算数
        if (!ResumeRules.shouldSave(d, asking = _ui.value.resume?.ask == true, ended, System.currentTimeMillis() - loadedAt)) return
        progress.save(item.root, item.file.path, position, d, ended, periodic)?.let { p -> scope.launch { progress.send(p) } }
    }

    fun saveQueue() {
        val u = _ui.value
        val q = u.queue
        store.saveQueue(PlayQueue(q.items.map { SavedItem(it.root, it.file) }, q.order, q.pos, q.shuffle, q.repeat, q.edited), u.folderName)
        saveQueuePosition()
    }

    private fun saveQueuePosition() {
        val keep = current?.let { store.rules.queueable(it.root, it.file.path) } == true
        store.saveQueuePosition(if (keep) position else 0, if (keep) duration else 0)
    }

    /** 恢复上次的队列：停在上次的位置，按播放时才打开文件 */
    private fun restore() {
        val q = store.loadQueue() ?: return
        val d = store.data.value
        _ui.update {
            it.copy(
                queue = PlayQueue(q.items.map { i -> QueueItem(Root.of(i.root.key, i.root.title), i.file) }, q.order, q.pos, q.shuffle, q.repeat, q.edited),
                folderName = d.queueFolder,
            )
        }
        // 上次已经放到结尾的，从头开始
        val spot = store.queueSpot.value
        _time.value = PlayTime(spot.posMs.takeIf { spot.durMs <= 0 || it < spot.durMs - 2000 } ?: 0, spot.durMs)
        scope.launch {
            // 本机文件的封面、歌词要先读到索引
            current?.root?.takeIf { it.isLocal }?.let { r -> runCatching { repo.local.index(r.key) } }
            if (loaded == null) loadExtras(current)
        }
    }
}
