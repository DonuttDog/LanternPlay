package app.remoteplayer.desktop.mpv

import app.remoteplayer.desktop.mpv.LibMpv.Companion.FORMAT_DOUBLE
import app.remoteplayer.desktop.mpv.LibMpv.Companion.FORMAT_FLAG
import app.remoteplayer.desktop.mpv.LibMpv.Companion.FORMAT_INT64
import app.remoteplayer.desktop.mpv.LibMpv.Companion.FORMAT_STRING
import app.remoteplayer.i18n.*
import com.sun.jna.Pointer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.abs

data class Track(
    val id: Int,
    val type: String, // video / audio / sub
    val title: String,
    val lang: String,
    val codec: String,
    val external: Boolean,
) {
    val label: String
        get() = listOf(title, lang.uppercase(), codec, if (external) tr(MR.strings.external) else "")
            .filter { it.isNotBlank() }.distinct().joinToString(" · ").ifEmpty { tr(MR.strings.track, id) }
}

data class MpvState(
    val path: String? = null,
    val posMs: Long = 0,
    val durMs: Long = 0,
    val paused: Boolean = false,
    val idle: Boolean = true,
    val eof: Boolean = false,
    val volume: Int = 100,
    val speed: Double = 1.0,
    val tracks: List<Track> = emptyList(),
    val aid: String = "auto",
    val sid: String = "auto",
    val subDelayMs: Long = 0,
)

sealed interface MpvEvent {
    data object FileLoaded : MpvEvent
    /** 播完（eof）或出错 */
    data class Ended(val eof: Boolean, val error: String?) : MpvEvent
    /** Windows 系统媒体控件（音量浮窗 / 锁屏）上点了 上一首 / 下一首 */
    data class MediaButton(val name: String) : MpvEvent
}

/** 视频带多种语言时先选哪种字幕、哪种音轨，跟界面语言走；都没有时由 mpv 自己挑。中文界面沿用一直以来的顺序 */
internal fun trackLanguages(tag: String): Pair<String, String> {
    if (tag == Lang.CHINESE) return "chi,zho,zh,chs,sc,zh-hans,cht,zh-hant,eng,en" to "chi,zho,zh,jpn,ja,eng,en"
    val own = Locale.forLanguageTag(tag).let { listOf(it.isO3Language, it.language, "eng", "en") }.distinct().joinToString(",")
    return own to own
}

/**
 * 一个 libmpv 实例。[wid] 给出时把画面嵌进该窗口（AWT Canvas 的 HWND），否则只放音频。
 * 事件在独立线程里读取，状态通过 [state] 发布。
 */
class MpvPlayer(wid: Long?) : PlayerOutput {
    private val mpv = LibMpv.instance
    private val ctx: Pointer = mpv.mpv_create() ?: error("无法创建 mpv") // 不翻：内部错误，只进日志
    private val _state = MutableStateFlow(MpvState())
    override val state: StateFlow<MpvState> = _state.asStateFlow()
    private val _events = MutableSharedFlow<MpvEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<MpvEvent> = _events.asSharedFlow()
    @Volatile private var alive = true
    /**
     * 保护 [ctx]：调用 mpv 的地方拿读锁，[destroy] 拿写锁。没有它，别的线程正调用 mpv 时 destroy 释放了句柄会直接崩溃；
     * 事件线程在 1 秒内没退出时宁可不释放（进程快退出了，漏一个句柄无所谓）。
     */
    private val lock = java.util.concurrent.locks.ReentrantReadWriteLock()
    private val thread: Thread

    init {
        val opts = mutableMapOf(
            "config" to "no", "terminal" to "no", "idle" to "yes",
            // mpv 播放列表里有占位项（见 load），但绝不自己跳过去：播完停在最后，由我们按队列切换
            "keep-open" to "always",
            "input-default-bindings" to "no", "input-vo-keyboard" to "no", "input-cursor" to "no",
            "osc" to "no", "osd-level" to "0", "cursor-autohide" to "no",
            "hwdec" to "auto-safe", "vo" to "gpu-next",
            "sub-auto" to "fuzzy", "sub-codepage" to "auto",
            "screenshot-directory" to "~~desktop/",
            // Windows 系统媒体控件（SMTC）：音量浮窗、锁屏显示正在播放并可控制
            "media-controls" to "yes",
        )
        if (wid == null) {
            opts["vid"] = "no"; opts["video"] = "no"; opts["audio-display"] = "no"
        }
        if (wid != null) opts["wid"] = wid.toString()
        opts.forEach { (k, v) -> mpv.mpv_set_option_string(ctx, k, v) }
        check(mpv.mpv_initialize(ctx) >= 0) { "mpv 初始化失败" } // 不翻：内部错误，只进日志
        observe(1, "time-pos", FORMAT_DOUBLE)
        observe(2, "duration", FORMAT_DOUBLE)
        observe(3, "pause", FORMAT_FLAG)
        observe(4, "idle-active", FORMAT_FLAG)
        observe(5, "volume", FORMAT_DOUBLE)
        observe(6, "speed", FORMAT_DOUBLE)
        observe(7, "track-list/count", FORMAT_INT64)
        observe(8, "aid", FORMAT_STRING)
        observe(9, "sid", FORMAT_STRING)
        observe(10, "sub-delay", FORMAT_DOUBLE)
        observe(11, "eof-reached", FORMAT_FLAG)
        observe(12, "path", FORMAT_STRING)
        // 系统媒体控件的「上一首/下一首」会让 mpv 跳到播放列表里的占位项，据此转给我们的队列（见 load）
        observe(13, "playlist-pos", FORMAT_INT64)
        thread = Thread(::loop, "mpv-events").apply { isDaemon = true; start() }
    }

    private fun observe(id: Long, name: String, format: Int) {
        mpv.mpv_observe_property(ctx, id, name, format)
    }

    // ---------- 控制 ----------

    /** 加载序号：奇数 = 正在加载 */
    private val loadGen = java.util.concurrent.atomic.AtomicInteger()

    @Synchronized
    override fun load(path: String, startMs: Long, paused: Boolean) {
        loadGen.incrementAndGet()
        setPaused(paused)
        trackLanguages(Lang.tag).let { (sub, audio) -> setProp("slang", sub); setProp("alang", audio) }
        val start = String.format(Locale.ROOT, "start=%.3f", startMs / 1000.0)
        command("loadfile", path, "replace", "-1", start)
        // 系统媒体控件只在 mpv 播放列表前后有项时才启用「上一首/下一首」；
        // 放两个占位（同一文件，不会被自动播放），按钮按下时交给我们的队列处理
        command("loadfile", path, "append")
        command("loadfile", path, "insert-at", "0")
        loadGen.incrementAndGet()
    }

    override fun stop() = command("stop")
    /** 想要的暂停状态。上一个文件停在结尾时 mpv 会自己再暂停一次，所以新文件加载好后要按这个重新设置，否则自动下一集会停在 0:00 */
    @Volatile private var wantPaused = false
    override fun setPaused(p: Boolean) { wantPaused = p; setProp("pause", if (p) "yes" else "no") }
    override fun togglePause() = setPaused(!_state.value.paused)
    override fun seekTo(ms: Long) = command("seek", String.format(Locale.ROOT, "%.3f", ms.coerceAtLeast(0) / 1000.0), "absolute")
    override fun seekBy(ms: Long) = command("seek", String.format(Locale.ROOT, "%.3f", ms / 1000.0), "relative")
    override fun setVolume(v: Int) = setProp("volume", v.coerceIn(0, 130).toString())
    override fun setSpeed(s: Double) = setProp("speed", String.format(Locale.ROOT, "%.2f", s))
    override fun setAudio(id: String) = setProp("aid", id)
    override fun setSub(id: String) = setProp("sid", id)
    override fun setSubDelay(ms: Long) = setProp("sub-delay", String.format(Locale.ROOT, "%.3f", ms / 1000.0))
    override fun addSub(path: String) = command("sub-add", path, "select")

    override fun setProp(name: String, value: String) {
        withCtx { mpv.mpv_set_property_string(ctx, name, value) }
    }

    override fun getProp(name: String): String? = withCtx {
        val p = mpv.mpv_get_property_string(ctx, name) ?: return@withCtx null
        try { p.getString(0, "UTF-8") } finally { mpv.mpv_free(p) }
    }

    /** 在读锁里调用 mpv；已经销毁时什么也不做 */
    private inline fun <T> withCtx(f: () -> T): T? {
        val r = lock.readLock()
        r.lock()
        try { return if (alive) f() else null } finally { r.unlock() }
    }

    fun command(vararg args: String) {
        withCtx { mpv.mpv_command(ctx, arrayOf(*args, null)) }
    }

    override fun destroy() {
        val w = lock.writeLock()
        w.lock()
        try {
            if (!alive) return
            alive = false // 之后的调用都直接返回；正在进行的已经在上面等它们做完了
            mpv.mpv_wakeup(ctx)
        } finally { w.unlock() }
        if (Thread.currentThread() !== thread) thread.join(1000)
        if (thread.isAlive) { app.remoteplayer.desktop.util.Log.i("mpv 事件线程没按时退出，不释放句柄"); return }
        mpv.mpv_terminate_destroy(ctx)
    }

    // ---------- 事件 ----------

    private fun loop() {
        while (alive) {
            val ev = mpv.mpv_wait_event(ctx, 0.5)
            if (!alive) break
            when (ev.getInt(0)) {
                LibMpv.EVENT_SHUTDOWN -> return
                LibMpv.EVENT_PROPERTY_CHANGE -> onProperty(ev.getLong(8), ev.getPointer(16))
                LibMpv.EVENT_FILE_LOADED -> { setProp("pause", if (wantPaused) "yes" else "no"); _events.tryEmit(MpvEvent.FileLoaded) }

                LibMpv.EVENT_END_FILE -> {
                    val d = ev.getPointer(16)
                    val reason = d?.getInt(0) ?: -1
                    val err = d?.getInt(4) ?: 0
                    when (reason) {
                        LibMpv.END_EOF -> _events.tryEmit(MpvEvent.Ended(true, null))
                        LibMpv.END_ERROR -> _events.tryEmit(MpvEvent.Ended(false, errorText(err)))
                    }
                }
            }
        }
    }

    private fun onProperty(id: Long, p: Pointer?) {
        p ?: return
        val format = p.getInt(8)
        val data = p.getPointer(16)
        fun dbl() = if (format == FORMAT_DOUBLE && data != null) data.getDouble(0) else null
        fun flag() = if (format == FORMAT_FLAG && data != null) data.getInt(0) != 0 else null
        fun str() = if (format == FORMAT_STRING && data != null) data.getPointer(0)?.getString(0, "UTF-8") else null
        when (id) {
            1L -> {
                val ms = ((dbl() ?: 0.0) * 1000).toLong()
                if (abs(ms - _state.value.posMs) >= 100 || ms == 0L) _state.update { it.copy(posMs = ms) }
            }
            2L -> _state.update { it.copy(durMs = ((dbl() ?: 0.0) * 1000).toLong()) }
            3L -> _state.update { it.copy(paused = flag() ?: false) }
            4L -> _state.update { it.copy(idle = flag() ?: true) }
            5L -> _state.update { it.copy(volume = (dbl() ?: 100.0).toInt()) }
            6L -> _state.update { it.copy(speed = dbl() ?: 1.0) }
            7L -> _state.update { it.copy(tracks = readTracks()) }
            8L -> _state.update { it.copy(aid = str() ?: "no") }
            9L -> _state.update { it.copy(sid = str() ?: "no") }
            10L -> _state.update { it.copy(subDelayMs = ((dbl() ?: 0.0) * 1000).toLong()) }
            11L -> {
                val eof = flag() ?: false
                val was = _state.value.eof
                _state.update { it.copy(eof = eof) }
                // keep-open=always 播完不会有 END_FILE，用 eof-reached 判断
                if (eof && !was) _events.tryEmit(MpvEvent.Ended(true, null))
            }
            12L -> _state.update { it.copy(path = str()) }
            13L -> {
                // 占位：[0]=前一项 [1]=当前歌 [2]=后一项。加载途中位置会短暂变成 0，等事件送到时早已是 1，
                // 所以以此刻的实际位置为准（不能按时间猜：刚启动时加载可能很慢，会误当成按了「上一首」）
                val pos = if (format == FORMAT_INT64 && data != null) data.getLong(0) else return
                val g = loadGen.get()
                if (g % 2 != 0 || getProp("playlist-count") != "3" || getProp("playlist-pos") != pos.toString() || loadGen.get() != g) return
                when (pos) {
                    2L -> _events.tryEmit(MpvEvent.MediaButton("next"))
                    0L -> _events.tryEmit(MpvEvent.MediaButton("prev"))
                }
            }
        }
    }

    private fun errorText(e: Int): String = when (e) {
        -13 -> tr(MR.strings.cant_open_this_file_it_may_have_been)
        -14 -> tr(MR.strings.cant_open_the_audio_device_check_the)
        -15 -> tr(MR.strings.couldnt_start_the_video_output)
        -16 -> tr(MR.strings.theres_no_picture_or_sound_to_play_in)
        -17 -> tr(MR.strings.unknown_format_the_file_may_be_damaged)
        else -> mpv.mpv_error_string(e)
    }

    private fun readTracks(): List<Track> {
        val n = getProp("track-list/count")?.toIntOrNull() ?: return emptyList()
        return (0 until n).mapNotNull { i ->
            val pre = "track-list/$i/"
            val id = getProp(pre + "id")?.toIntOrNull() ?: return@mapNotNull null
            Track(
                id = id,
                type = getProp(pre + "type") ?: "",
                title = getProp(pre + "title") ?: "",
                lang = getProp(pre + "lang") ?: "",
                codec = getProp(pre + "codec") ?: "",
                external = getProp(pre + "external") == "yes",
            )
        }
    }
}
