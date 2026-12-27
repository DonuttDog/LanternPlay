package app.remoteplayer.desktop.playback

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaEvents
import app.remoteplayer.data.LongAudio
import app.remoteplayer.data.ProgressPolicy
import app.remoteplayer.data.ProgressSync
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.util.Log
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.desktop.net.LocalApi
import app.remoteplayer.i18n.*
import app.remoteplayer.playback.SavedItem
import app.remoteplayer.desktop.mpv.MpvEvent
import app.remoteplayer.desktop.mpv.MpvPlayer
import app.remoteplayer.desktop.mpv.MpvState
import app.remoteplayer.desktop.mpv.PlayerOutput
import app.remoteplayer.playback.MIXED_QUEUE
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.PlayRules
import app.remoteplayer.playback.Previous
import app.remoteplayer.playback.QueueItem
import app.remoteplayer.playback.QueueSnapshot
import app.remoteplayer.playback.Repeat
import app.remoteplayer.util.Format
import app.remoteplayer.util.Lyrics
import app.remoteplayer.util.Notice
import app.remoteplayer.video.StoryboardInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

data class PlaybackUi(
    val queue: PlayQueue<QueueItem> = PlayQueue(),
    val folderName: String = "",
    val lyrics: Lyrics? = null,
    val storyboard: StoryboardInfo? = null,
    /** 视频放不了时的原因，显示在画面位置 */
    val error: String? = null,
) {
    /** 界面上写的队列名字；混在一起时存的是标记，换成当前语言 */
    val queueName: String get() = if (folderName == MIXED_QUEUE) tr(MR.strings.queue) else folderName

    val current: QueueItem? get() = queue.current
}

/**
 * 电脑端的播放：一个队列，视频和歌曲混在一起放。
 *
 * mpv 的画面窗口只能在创建时指定，所以内部有两个输出：[video] 嵌在播放页里，页面打开、轮到视频时才有；
 * [audio] 只出声音，放歌曲，也放「没在看的视频」。切换由这里负责，界面和快捷键不用关心。
 */
class Playback(
    private val api: LocalApi, private val store: DesktopStore, private val scope: CoroutineScope, private val events: MediaEvents, private val pageOpen: () -> Boolean,
    /** 播放页没开时，能不能打开它看画面（窗口藏在托盘时不能） */
    private val canShowPicture: () -> Boolean = { false },
    /** 打开播放页看画面 */
    private val showPicture: () -> Unit = {},
    /** 建一个输出：给出窗口句柄时带画面。测试里换成假的 */
    private val newOutput: (Long?) -> PlayerOutput = ::MpvPlayer,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val progress = ProgressSync(api, store.records, store.rules, events)
    private val _ui = MutableStateFlow(PlaybackUi())
    val ui: StateFlow<PlaybackUi> = _ui.asStateFlow()
    private val _state = MutableStateFlow(MpvState(paused = true, volume = store.data.value.volume))
    /** 正在用的那个输出的状态；还没开始放时是暂停在上次的位置 */
    val state: StateFlow<MpvState> = _state.asStateFlow()
    private val _messages = MutableSharedFlow<Notice>(extraBufferCapacity = 4)
    val messages: SharedFlow<Notice> = _messages.asSharedFlow()
    private fun say(text: String) { _messages.tryEmit(Notice(text)) }

    private var audio: PlayerOutput? = null
    private var video: PlayerOutput? = null
    private var active: PlayerOutput? = null

    /** 准备好了、该交给输出去放的文件 */
    private data class Target(val item: QueueItem, val abs: String, val posMs: Long)
    private var target: Target? = null
    /** 输出已经打开的那一项。切换途中为 null：这时 mpv 报的位置还是上一个文件的，不能记到新文件上 */
    private var loaded: QueueItem? = null
    private var loadedAt = 0L
    /** 刚清过记录、还在放的那一项：这一次不再记，不然又写回来。换成别的以后就作废（见 [begin]） */
    private var unrecorded: Long? = null
    /** 用户想让它放着（不是暂停） */
    private var wantPlay = false
    /** 因为离开播放页而暂停的，回来时接着放 */
    private var pausedByLeaving = false
    /** 连续失败的次数：都放不了时停下来，不一直往下跳 */
    private var failures = 0
    /** 视频的倍速；歌曲总是原速 */
    private var videoSpeed = 1.0
    private var startJob: Job? = null
    private var lyricsJob: Job? = null
    private var boardJob: Job? = null
    private var released = false

    /** 睡眠定时：到点（[SleepTimer.atMs]）或放完当前这个（[SleepTimer.afterCurrent]）就暂停 */
    data class SleepTimer(val atMs: Long = 0, val afterCurrent: Boolean = false)
    private val _sleep = MutableStateFlow<SleepTimer?>(null)
    val sleep: StateFlow<SleepTimer?> = _sleep.asStateFlow()
    private var sleepJob: Job? = null

    /** [minutes] 分钟后停；0 = 放完当前这个停；null = 取消 */
    fun setSleep(minutes: Int?) {
        sleepJob?.cancel()
        _sleep.value = when (minutes) {
            null -> null
            0 -> SleepTimer(afterCurrent = true)
            else -> SleepTimer(atMs = System.currentTimeMillis() + minutes * 60_000L).also { t ->
                sleepJob = scope.launch {
                    delay(t.atMs - System.currentTimeMillis())
                    _sleep.value = null
                    if (isPlaying) { pause(); say(tr(MR.strings.paused_by_the_sleep_timer)) }
                }
            }
        }
        say(when (minutes) { null -> tr(MR.strings.sleep_timer_canceled); 0 -> tr(MR.strings.will_stop_after_this_one); else -> trn(MR.plurals.will_stop_in_minutes, minutes, minutes) })
    }

    val current: QueueItem? get() = _ui.value.current
    val isPlaying: Boolean get() = active != null && !_state.value.paused
    /** 还没交给输出（刚启动恢复的队列，或离开播放页时停下的） */
    val isIdle: Boolean get() = active == null
    /** 画面正显示在播放页里 */
    val showingPicture: Boolean get() = video != null && current?.isVideo == true

    init {
        restore()
        scope.launch {
            var n = 0
            while (isActive) {
                delay(5000)
                if (isPlaying) { saveProgress(); if (++n % 2 == 0) saveQueuePosition() }
            }
        }
    }

    // ---------- 开始播放 ----------

    /**
     * 播放一份列表（图片会被去掉）。[start] 是点的那个；null 表示「顺序播放 / 随机播放」按钮。
     * [shuffle] 为 null 时用记住的方式：歌曲和视频各记各的，免得追剧时被听歌的随机打乱。
     * 不为 null 时只管这一次，不改记住的方式，也不沿用单个循环（和手机一样）。
     */
    fun play(root: Root, files: List<FileEntry>, start: FileEntry?, folderName: String, shuffle: Boolean? = null) {
        val list = files.filter { it.playable }
        if (list.isEmpty()) return
        val isVideo = (start ?: list.first()).isVideo
        val d = store.data.value
        val q = PlayQueue.of(
            list.map { QueueItem(root, it) }, start?.let { s -> list.indexOfFirst { it.path == s.path } },
            shuffle ?: if (isVideo) d.videoShuffle else d.shuffle, (if (isVideo) d.videoRepeat else d.repeat).let { if (shuffle == null || it != Repeat.ONE) it else if (isVideo) Repeat.OFF else Repeat.ALL },
        )
        saveProgress()
        // 自己排过的队列被换掉时，给几秒钟反悔；没排过的照旧直接换
        val before = if (_ui.value.queue.edited) snapshot() else null
        failures = 0; videoSpeed = 1.0
        _ui.update { it.copy(queue = q, folderName = folderName) }
        begin(quiet = before != null)
        saveQueue()
        if (before != null) _messages.tryEmit(undo(tr(MR.strings.switched_to_a_new_list), before) { bringBack(before) })
    }

    private fun snapshot() = QueueSnapshot(_ui.value.queue, _ui.value.folderName, _state.value.posMs, _state.value.durMs, isPlaying)

    /** 锁上过几次私密库 */
    private var locks = 0
    /** 移除过几次媒体库 */
    private var removals = 0

    /**
     * 带「撤销」的提示。[before] 里有私密库的东西时，中间锁上过就不能撤销了：不然它们会回到播放条上。
     * 移除过媒体库的也不能：那个库的文件会带着名字回来，再存进盘里
     */
    private fun undo(text: String, before: QueueSnapshot, back: () -> Unit): Notice {
        val at = locks; val removed = removals
        return Notice.undo(text) { if (removals == removed && (locks == at || before.queue.items.all(::recordable))) back() else say(tr(MR.strings.this_cant_be_undone_anymore)) }
    }

    /** 回到 [s] 那时候：原来在放就从原来的位置接着放，停着的还停着 */
    private fun bringBack(s: QueueSnapshot) {
        saveProgress()
        failures = 0
        val c = s.queue.current
        _ui.update { it.copy(queue = s.queue, folderName = s.folderName, lyrics = null, storyboard = null, error = null) }
        if (s.playing && (c?.isVideo != true || pageOpen() || store.data.value.videoBackground)) begin(s.posMs)
        else { standBy(s.posMs, s.durMs); c?.let(::loadExtras) }
        saveQueue()
    }

    /** 开始放队列里的当前项。[fromMs] 为 null：视频和长音频从上次的位置，歌曲从头。[quiet]：不提示从哪接着放，免得顶掉带按钮的提示 */
    private fun begin(fromMs: Long? = null, play: Boolean = true, quiet: Boolean = false) {
        val item = current ?: return
        startJob?.cancel()
        if (item.uid != unrecorded) unrecorded = null
        loaded = null; target = null
        wantPlay = play; pausedByLeaving = false
        _ui.update { it.copy(error = null, lyrics = null, storyboard = null) }
        _state.update { it.copy(posMs = fromMs ?: 0, durMs = 0, paused = !play, eof = false, tracks = emptyList()) }
        loadExtras(item)
        startJob = scope.launch {
            val pos = fromMs ?: if (item.isVideo) resumePosition(item) else store.records.listening(item.root, item.file.path)?.positionMs ?: 0L
            val abs = runCatching { api.localPath(item.root, item.file.path) }.getOrElse {
                if (it is CancellationException) throw it // 又点了别的（或双击又点了一次）：不是这个文件的错，别跳到下一个
                onFailed(tr(MR.strings.file_not_found_3, it.message)); return@launch
            }
            target = Target(item, abs, pos)
            if (fromMs == null && pos > 0 && !quiet) {
                if (item.isVideo) say(tr(MR.strings.continuing_from, Format.time(pos)))
                else _messages.tryEmit(Notice(tr(MR.strings.playing_from, Format.time(pos)), tr(MR.strings.start_over)) { if (current?.uid == item.uid) seekTo(0) })
            }
            open()
        }
    }

    private suspend fun resumePosition(i: QueueItem): Long {
        // 手机上看过的话，服务端有更新的进度
        progress.pull(i.root, i.file.path)
        if (!store.rules.keepsProgress(i.root, i.file.path)) return 0L
        return store.records.position(i.root, i.file.path)?.positionMs?.takeIf { it > 5000 } ?: 0L
    }

    /** 把 [target] 交给合适的输出。播放页开着但画面窗口还没建好时先等着，[attach] 会再调用一次 */
    private fun open() {
        val t = target ?: return
        val out = if (t.item.isVideo && pageOpen()) video ?: return else audio ?: newOutput(null).also { audio = it; listen(it) }
        if (active !== out) { active?.stop(); active = out }
        loaded = null
        loadedAt = now()
        // 私密内容：系统媒体控件（音量浮窗、锁屏）不显示标题、歌手和封面，除非隐私设置里放开了
        val hide = store.privacy.now.blocks(t.item.root.key, t.item.file.path, PrivateAllow.MEDIA_INFO)
        out.setProp("media-controls", if (hide) "no" else "yes")
        out.setProp("force-media-title", if (hide) tr(MR.strings.private_content) else t.item.file.title)
        out.setVolume(store.data.value.volume)
        out.setSpeed(if (t.item.isVideo) videoSpeed else 1.0)
        if (out === video) { out.setSubDelay(0); applySubStyle() }
        out.load(t.abs, t.posMs, paused = !wantPlay)
    }

    // ---------- 画面 ----------

    /** 播放页里的画面窗口建好了。正在只放声音的话，从当前位置接到画面上 */
    fun attach(hwnd: Long) {
        if (video != null) return
        video = newOutput(hwnd).also { videoListener = listen(it) }
        val item = current?.takeIf { it.isVideo } ?: return
        val t = target
        when {
            t != null && t.item.uid == item.uid -> { if (loaded != null) target = t.copy(posMs = _state.value.posMs); open() }
            startJob?.isActive == true -> Unit // 正在找文件，找到后会自己打开
            else -> begin(_state.value.posMs.takeIf { it > 0 }, play = wantPlay || pausedByLeaving)
        }
    }

    /** 画面窗口没了：换成了歌曲，或者离开了播放页 */
    fun detach() {
        val v = video ?: return
        val was = active === v
        if (was) saveProgress()
        val s = _state.value
        video = null
        if (was) active = null
        // 每次进播放页都会新建一个画面输出：旧的那两个收集协程要停掉，否则会一直挂着已销毁的实例
        videoListener?.cancel(); videoListener = null
        v.destroy()
        if (!was || current?.isVideo != true) return
        val t = target
        if (!s.paused && store.data.value.videoBackground && t != null) { // 离开后继续放声音
            target = t.copy(posMs = s.posMs)
            open()
        } else standBy(s.posMs, s.durMs, leaving = !s.paused)
    }

    /** 停在当前项的某个位置，不占用输出 */
    private fun standBy(posMs: Long = 0, durMs: Long = 0, leaving: Boolean = false) {
        startJob?.cancel()
        active?.stop(); active = null
        target = null; loaded = null; wantPlay = false; pausedByLeaving = leaving
        _state.value = MpvState(paused = true, posMs = posMs, durMs = durMs, volume = store.data.value.volume)
    }

    // ---------- 输出的事件 ----------

    /** 画面输出的事件收集；离开播放页销毁画面时取消 */
    private var videoListener: kotlinx.coroutines.Job? = null

    private fun listen(p: PlayerOutput): kotlinx.coroutines.Job {
        p.setVolume(store.data.value.volume)
        return listenEvents(p)
    }

    // 事件不会补发：要在打开文件之前就听上（UNDISPATCHED 是马上开始，不排队），不然文件开得快时会漏掉「打开了」，这一首就记不进最近
    private fun listenEvents(p: PlayerOutput): kotlinx.coroutines.Job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        launch { p.state.collect { s -> if (active === p) { val was = _state.value.paused; _state.value = s; if (s.paused && !was) saveProgress() } } }
        launch(start = CoroutineStart.UNDISPATCHED) {
            p.events.collect { e ->
                if (active !== p) return@collect
                when (e) {
                    MpvEvent.FileLoaded -> {
                        val t = target ?: return@collect
                        // mpv 会整理路径的写法，按整理后的比
                        val path = p.getProp("path")
                        if (path == null || java.io.File(path).normalize() != java.io.File(t.abs).normalize()) { Log.i("打开的不是要放的文件"); return@collect }
                        loaded = t.item; failures = 0
                        _ui.update { it.copy(error = null) }
                        val record = t.item.uid != unrecorded
                        if (t.item.isVideo) events.videoReady(t.item.root, t.item.file.path, t.item.file.name, record)
                        else if (record) events.heard(t.item.root, t.item.file.path, t.item.file.name)
                        events.started(t.item.root, t.item.file.path)
                    }
                    is MpvEvent.Ended -> if (e.eof) onEnd() else onFailed(e.error ?: tr(MR.strings.unknown_error))
                    is MpvEvent.MediaButton -> if (e.name == "next") next() else previous()
                }
            }
        }
    }

    private fun onEnd() {
        val item = current ?: return
        val s = _state.value
        // 刚切换文件时 mpv 可能还带着上一个文件的结尾状态：视频只认真的放到了尾部
        if (item.isVideo && (now() - loadedAt < 1500 || s.durMs <= 0 || s.posMs < s.durMs - 2000)) {
            Log.i("忽略结尾事件 pos=${s.posMs} dur=${s.durMs}"); return
        }
        saveProgress()
        if (_sleep.value?.afterCurrent == true) {
            _sleep.value = null; wantPlay = false; active?.setPaused(true)
            say(tr(MR.strings.sleep_timer_finished_and_stopped)); return
        }
        val n = _ui.value.queue.afterEnd()
        when {
            n == null -> { wantPlay = false; active?.setPaused(true); say(tr(MR.strings.reached_the_end_of_the_list)) }
            n.current?.uid == item.uid -> { active?.seekTo(0); active?.setPaused(false) }
            else -> go(n)
        }
    }

    private fun onFailed(error: String) {
        loaded = null
        val item = current ?: return
        if (item.isVideo && pageOpen()) { _ui.update { it.copy(error = error) }; return }
        failures++
        if (PlayRules.shouldStop(failures, _ui.value.queue.size)) {
            failures = 0; standBy()
            say(tr(MR.strings.cant_play_stopped, item.file.title, error))
        } else {
            say(tr(MR.strings.cant_play_skipped_to_the_next_one, item.file.title, error))
            go(_ui.value.queue.next())
        }
    }

    private fun loadExtras(i: QueueItem) {
        lyricsJob?.cancel(); boardJob?.cancel()
        if (!i.isVideo) { loadLyrics(i); return }
        boardJob = scope.launch {
            repeat(10) {
                val info = runCatching { api.storyboard(i.root, i.file.path) }.getOrElse { return@launch }
                if (info != null) { _ui.update { u -> if (u.current?.uid == i.uid) u.copy(storyboard = info) else u }; return@launch }
                delay(3000) // 电脑还在生成
            }
        }
    }

    private fun loadLyrics(i: QueueItem) {
        lyricsJob = scope.launch {
            val text = runCatching { api.lyrics(i.root, i.file.path) }.getOrNull()
            _ui.update { if (it.current?.uid == i.uid) it.copy(lyrics = text?.let(Lyrics::parse)) else it }
        }
    }

    /** 修改歌词后重新读取 */
    fun reloadLyrics() { lyricsJob?.cancel(); current?.takeIf { !it.isVideo }?.let(::loadLyrics) }

    // ---------- 控制 ----------

    /** 轮到它的话放不放得出来：视频要么看得到画面，要么开了在后台放 */
    private fun playable(i: QueueItem) = !i.isVideo || pageOpen() || store.data.value.videoBackground || canShowPicture()

    /** 换到队列的另一个位置并播放 */
    private fun go(q: PlayQueue<QueueItem>) {
        saveProgress()
        val c = q.current
        // 没在看画面又不许在后台放视频：能打开播放页就去看画面，否则跳过视频
        if (c != null && !playable(c)) {
            val t = q.skipTo { !it.isVideo }
            if (t == null) {
                _ui.update { it.copy(queue = q, lyrics = null, storyboard = null, error = null) }
                standBy(leaving = true); loadExtras(c)
                say(tr(MR.strings.a_video_is_next_open_the_player_to))
                saveQueuePosition(); return
            }
            if (t.current?.uid != c.uid) say(tr(MR.strings.skipped_because_videos_dont_play_in_the, c.file.title))
            _ui.update { it.copy(queue = t) }
        } else {
            if (c != null && c.isVideo && !pageOpen() && !store.data.value.videoBackground) showPicture()
            _ui.update { it.copy(queue = q) }
        }
        begin()
        saveQueuePosition()
    }

    fun next() { if (current != null) go(_ui.value.queue.next()) }

    /** 歌曲放了 3 秒以上时先回到开头；视频和长音频直接回上一个，不然放到哪就没了（回开头用进度条）。正在放第一个时从头放它，不跳到最后一个 */
    fun previous() {
        val c = current ?: return
        val s = _state.value
        val keeps = c.isVideo || LongAudio.isLong(s.durMs)
        when (val p = PlayRules.previous(_ui.value.queue, s.posMs, keeps, ProgressPolicy.MIN_MS, restart = active != null, ok = ::playable)) {
            is Previous.Go -> go(p.queue)
            Previous.Blocked -> say(tr(MR.strings.everything_before_this_is_a_video_open))
            is Previous.Restart -> {
                seekTo(0)
                if (p.canReturn) _messages.tryEmit(Notice(tr(MR.strings.start_over), tr(MR.strings.back_to, Format.time(s.posMs))) { if (current?.uid == c.uid) seekTo(s.posMs) })
            }
        }
    }

    fun jumpTo(i: Int) = go(_ui.value.queue.jumpTo(i))
    fun retry() = begin(_state.value.posMs.takeIf { it > 0 })

    fun togglePause() = if (isPlaying) pause() else resume()
    fun pause() { wantPlay = false; pausedByLeaving = false; active?.setPaused(true); saveQueuePosition() }
    fun resume() {
        if (current == null) return
        wantPlay = true; pausedByLeaving = false
        val a = active
        when {
            a == null -> begin(_state.value.posMs.takeIf { it > 0 })
            _state.value.eof -> { a.seekTo(0); a.setPaused(false) }
            else -> a.setPaused(false)
        }
    }

    fun seekTo(ms: Long) { active?.seekTo(ms) ?: _state.update { it.copy(posMs = ms) } }
    fun seekBy(ms: Long) { active?.seekBy(ms) }
    fun setSpeed(s: Double) { videoSpeed = s; active?.setSpeed(s) }
    fun setAudio(id: String) { active?.setAudio(id) }
    fun setSub(id: String) { active?.setSub(id) }
    fun setSubDelay(ms: Long) { active?.setSubDelay(ms) }
    fun addSub(path: String) { active?.addSub(path) }
    /** 正在放的文件在电脑上的路径 */
    val currentFile: java.io.File? get() = target?.abs?.let { java.io.File(it) }

    fun applySubStyle() {
        val d = store.data.value
        video?.setProp("sub-scale", String.format(java.util.Locale.ROOT, "%.2f", d.subScale))
        video?.setProp("sub-pos", d.subPos.toString())
    }

    fun setVolume(v: Int) {
        val c = v.coerceIn(0, 130)
        store.update { it.copy(volume = c) }
        audio?.setVolume(c); video?.setVolume(c)
        if (active == null) _state.update { it.copy(volume = c) }
    }

    /** 静音 / 恢复到静音前的音量 */
    fun toggleMute() {
        val v = store.data.value.volume
        if (v > 0) { store.update { it.copy(lastVolume = v) }; setVolume(0) } else setVolume(store.data.value.lastVolume.coerceAtLeast(10))
    }

    fun toggleShuffle() {
        val on = !_ui.value.queue.shuffle
        _ui.update { it.copy(queue = it.queue.withShuffle(on)) }
        store.update { if (current?.isVideo == true) it.copy(videoShuffle = on) else it.copy(shuffle = on) }
        saveQueue()
    }

    fun cycleRepeat() {
        val r = Repeat.entries[(_ui.value.queue.repeat.ordinal + 1) % Repeat.entries.size]
        _ui.update { it.copy(queue = it.queue.copy(repeat = r)) }
        store.update { if (current?.isVideo == true) it.copy(videoRepeat = r) else it.copy(repeat = r) }
        saveQueue()
    }

    // ---------- 编辑队列 ----------

    /** 加入队列：[next]=true 紧接着当前这个播放，否则放到最后。队列是空的就停在第一个，等按播放 */
    fun enqueue(root: Root, files: List<FileEntry>, next: Boolean) {
        val list = files.filter { it.playable }
        if (list.isEmpty()) return
        if (_ui.value.queue.isEmpty) {
            val q = _ui.value.queue
            standBy()
            _ui.value = PlaybackUi(q.add(list.map { QueueItem(root, it) }, next = false), folderName = MIXED_QUEUE)
            current?.let(::loadExtras)
            saveQueue()
            say(tr(MR.strings.added_to_the_queue_press_play_to_start_2))
            return
        }
        _ui.update { it.copy(queue = it.queue.add(list.map { f -> QueueItem(root, f) }, next)) }
        saveQueue()
        say(PlayRules.added(list.map { it.title }, next))
    }

    /** 移出第 [i] 个，几秒内可以撤销；移出的正在放时，撤销会接着放它 */
    fun remove(i: Int) {
        val before = snapshot()
        val gone = before.queue.items.getOrNull(i) ?: return
        val after = before.queue.remove(i)
        edit(after)
        val left = _ui.value.folderName
        _messages.tryEmit(undo(if (recordable(gone)) tr(MR.strings.removed, gone.file.title) else tr(MR.strings.removed_from_the_queue), before) {
            val name = _ui.value.folderName
            before.undoRemove(i, after, now = _ui.value.queue)?.let { edit(it, if (name == left) before.folderName else name) } ?: bringBack(before)
        })
    }
    fun move(from: Int, to: Int) = edit(_ui.value.queue.move(from, to))

    /** 移除媒体库前，它的文件从队列里拿掉；包括直接打开、但在它（私密库）文件夹里的 */
    fun dropLibrary(key: String) {
        removals++
        val q = _ui.value.queue
        if (q.items.any { belongs(it, key) }) edit(q.filter { !belongs(it, key) })
    }

    /** 要清 [key] 这个库的记录：正在放的是它的，接着放，但这一次不再记 */
    fun stopRecording(key: String) { current?.takeIf { belongs(it, key) }?.let { unrecorded = it.uid } }

    private fun belongs(i: QueueItem, key: String) = i.root.key == key || store.privacy.now.insideFolder(key, i.root.key, i.file.path)

    /** 换成编辑过的队列；正在放的那个被去掉时，接着放（或停在）新的当前项。[name] 是换好以后的列表名 */
    private fun edit(q: PlayQueue<QueueItem>, name: String = PlayRules.nameAfter(_ui.value.folderName, _ui.value.queue, q) { !recordable(it) }) {
        if (q.isEmpty) { clear(); return }
        _ui.update { it.copy(folderName = name) }
        val old = current?.uid
        val playing = isPlaying
        if (q.current?.uid == old) { _ui.update { it.copy(queue = q) }; saveQueue(); return }
        saveProgress()
        if (!playing) standBy()
        _ui.update { it.copy(queue = q, lyrics = null, storyboard = null, error = null) }
        if (playing) begin() else q.current?.let(::loadExtras)
        saveQueue()
    }

    /** 清空队列并停止 */
    fun clear() {
        saveProgress(); standBy()
        lyricsJob?.cancel(); boardJob?.cancel()
        val q = _ui.value.queue
        _ui.value = PlaybackUi(PlayQueue(shuffle = q.shuffle, repeat = q.repeat))
        saveQueue()
    }

    // ---------- 私密库 ----------

    private fun recordable(i: QueueItem) = store.privacy.recordable(i.root, i.file.path)

    /** 能存盘、能在锁上后显示的列表名：队列里有私密的时，这个名字可能就是它们那个文件夹的，不用它 */
    private fun publicName(u: PlaybackUi) = if (u.queue.items.all(::recordable)) u.folderName else MIXED_QUEUE

    /** 当前项能不能留下记录（私密库里的不能） */
    val recordable: Boolean get() = current?.let(::recordable) ?: true

    /** 从队列里拿掉私密的；正在放的就是私密的，停下来 */
    fun dropPrivate() {
        locks++
        val u = _ui.value
        if (u.queue.items.all(::recordable)) return
        if (u.current?.let(::recordable) == false) standBy()
        edit(u.queue.filter(::recordable))
    }

    // ---------- 存盘 ----------

    /** 恢复上次的队列：停在上次的位置，不自动播放 */
    private fun restore() {
        val d = store.data.value
        val q = store.loadQueue() ?: return
        if (q.isEmpty) return
        _ui.value = PlaybackUi(
            PlayQueue(q.items.map { QueueItem(Root.of(it.root.key, it.root.title), it.file) }, q.order, d.queuePos.coerceIn(q.order.indices), q.shuffle, q.repeat, q.edited),
            d.queueFolder,
        )
        _state.update { it.copy(posMs = d.queuePosMs, durMs = d.queueDurMs) }
        current?.let(::loadExtras)
    }

    fun saveQueue() {
        val q = _ui.value.queue.filter(::recordable)
        store.saveQueue(PlayQueue(q.items.map { SavedItem(it.root, it.file) }, q.order, q.pos, q.shuffle, q.repeat, _ui.value.queue.edited))
        saveQueuePosition()
    }

    private fun saveQueuePosition() {
        val u = _ui.value
        val s = _state.value
        val rec = recordable
        store.update { d ->
            d.copy(
                queuePos = u.queue.order.take(u.queue.pos).count { recordable(u.queue.items[it]) },
                queuePosMs = if (rec) s.posMs else 0, queueDurMs = if (rec) s.durMs else 0, queueFolder = publicName(u),
            )
        }
    }

    /** 记下视频看到哪里，并同步给手机（看完时存的是 0）；长音频听到哪只记在这台电脑上 */
    fun saveProgress() { progressToSave()?.let { p -> scope.launch { progress.send(p) } } }

    /** 存下本地进度；要同步给手机的返回要发的内容（私密库的进度只存在这台电脑上） */
    private fun progressToSave(): ProgressSync.ToSend? {
        val i = loaded?.takeIf { it.uid != unrecorded } ?: return null
        val s = _state.value
        if (s.durMs <= 0 || now() - loadedAt < 1000) return null
        if (!i.isVideo) { store.records.saveListening(i.root, i.file.path, s.posMs, s.durMs); return null }
        return progress.save(i.root, i.file.path, s.posMs, s.durMs)
    }

    /** 退出程序前：保存位置，并等进度同步到服务（最多 1 秒） */
    fun release() {
        if (released) return
        released = true
        if (current != null) saveQueuePosition()
        progressToSave()?.let { p -> runBlocking(Dispatchers.IO) { withTimeoutOrNull(1000) { progress.send(p) } } }
        active = null
        video?.destroy(); audio?.destroy()
    }
}
