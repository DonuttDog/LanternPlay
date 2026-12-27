package app.remoteplayer.playback

import androidx.media3.common.PlaybackException
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.RemoteQuality
import app.remoteplayer.storage.ResumeMode
import kotlin.math.abs

// Playback 里「该怎么办」的判断都放在这里：不碰播放器、不碰网络，能直接单元测试（PlaybackRulesTest）。
// Playback 只负责照着做。

/** 打开一项时从哪里开始、要不要问 */
internal data class StartPlan(
    /** 实际用的续播方式：没在看（后台、自动下一个）时「每次询问」退成「自动继续」 */
    val mode: ResumeMode,
    /** 这一项会去对比电脑上的进度 */
    val canResume: Boolean,
    val prompt: ResumePrompt?,
    val fromMs: Long,
    /** 打开后马上放（要问的话先停着） */
    val start: Boolean,
)

internal object StartRules {
    fun plan(isVideo: Boolean, fromMs: Long?, play: Boolean, auto: Boolean, watching: Boolean, setting: ResumeMode, savedMs: Long?): StartPlan {
        val mode = if (setting == ResumeMode.ASK && (!watching || auto)) ResumeMode.RESUME_WITH_TOAST else setting
        val canResume = isVideo && fromMs == null && mode != ResumeMode.ALWAYS_START
        val prompt = savedMs?.takeIf { canResume }?.let { ResumePrompt(it, ask = mode == ResumeMode.ASK) }
        val from = fromMs ?: prompt?.takeIf { !it.ask }?.positionMs ?: 0L
        return StartPlan(mode, canResume, prompt, from, start = play && prompt?.ask != true)
    }

    /** 开始时的画质档位：0 原画，1 转码 720p，2 转码 480p。[remote] 表示要走外网拉流 */
    fun quality(remote: Boolean, setting: RemoteQuality, autoLevel: () -> Int): Int = when {
        !remote -> 0
        setting == RemoteQuality.SAVER -> 1
        setting == RemoteQuality.AUTO -> autoLevel()
        else -> 0
    }
}

/** 电脑上的进度比本机新时怎么办 */
internal sealed interface AfterRemote {
    data object Nothing : AfterRemote
    /** 停下来问 */
    data class Ask(val atMs: Long) : AfterRemote
    /** 跳过去；[showPrompt] 时显示「从头播放」的提示 */
    data class Seek(val atMs: Long, val showPrompt: Boolean) : AfterRemote
}

internal object ResumeRules {
    /** [nowMs] 是合并电脑进度后本机记录的位置（null 表示看完了 / 没有记录），[changed] 表示合并改变了记录 */
    fun afterRemote(changed: Boolean, nowMs: Long?, mode: ResumeMode, startedAtMs: Long): AfterRemote {
        if (!changed) return AfterRemote.Nothing
        val at = nowMs ?: 0L
        return when {
            mode == ResumeMode.ASK -> if (nowMs != null) AfterRemote.Ask(at) else AfterRemote.Nothing
            abs(at - startedAtMs) > 3000 -> AfterRemote.Seek(at, showPrompt = nowMs != null)
            else -> AfterRemote.Nothing
        }
    }

    /** 这次要不要记进度：还在问要不要续播、刚打开 1.5 秒内（位置还不准）都不记；放完一定记 */
    fun shouldSave(durationMs: Long, asking: Boolean, ended: Boolean, sinceLoadMs: Long): Boolean =
        durationMs > 0 && !asking && (ended || sinceLoadMs >= 1500)
}

/** 播放出错后怎么办 */
internal sealed interface OnError {
    data class Fail(val reason: String, val network: Boolean = false) : OnError
    /** 可能是 Wi-Fi ↔ 流量切换：重新选路后从原位置继续 */
    data object Reconnect : OnError
    /** 手机解码 / 解封装失败：改由电脑转码 */
    data object Transcode : OnError
}

/** 播放中隔多久刷新一次进度、歌词 */
internal object TickRules {
    /**
     * 界面显示着时每 0.2 秒一次。在后台（锁屏、用别的 App）没人看进度条，1 秒一次就够，省电；
     * 桌面歌词、状态栏歌词还在用，所以到下一句（[toNextLine]）时准时醒来。
     */
    fun nextMs(shown: Boolean, toNextLine: Long?): Long = if (shown) 200 else (toNextLine ?: 1000).coerceIn(50, 1000)
}

internal object ErrorRules {
    fun isNetwork(code: Int) = code in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE

    /** 常见错误码的白话说法；认不出的用错误码名字 */
    fun describe(code: Int, codeName: String): String = when (code) {
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> tr(MR.strings.read_error)
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> tr(MR.strings.connection_failed)
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> tr(MR.strings.connection_timed_out)
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> tr(MR.strings.unexpected_response_from_the_pc)
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> tr(MR.strings.the_pc_returned_an_error)
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> tr(MR.strings.file_not_found_2)
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> tr(MR.strings.no_permission_to_read)
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> tr(MR.strings.incomplete_file)
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> tr(MR.strings.damaged_file)
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> tr(MR.strings.unsupported_format)
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> tr(MR.strings.this_phone_cant_decode_it)
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> tr(MR.strings.sound_output_error)
        else -> codeName
    }

    /**
     * [local] 手机本机文件夹里的；[downloaded] 放的是下载到手机上的文件；[netRetries] 这一项已经因为网络重试了几次；
     * [httpStatus] 电脑回的 HTTP 状态码（不是 HTTP 错误时为 0）。
     * 「IO 未知错误」只重试一次：很多时候其实是文件本身的问题。
     */
    fun decide(code: Int, codeName: String, local: Boolean, downloaded: Boolean, transcoding: Boolean, netRetries: Int, httpStatus: Int = 0): OnError {
        val network = isNetwork(code)
        val unspecified = code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        val missing = code == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        val what = describe(code, codeName)
        return when {
            local && missing -> OnError.Fail(tr(MR.strings.cant_find_this_file_it_may_have_been))
            local && code == PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> OnError.Fail(tr(MR.strings.no_permission_to_read_this_file_add_its))
            local -> OnError.Fail(tr(MR.strings.this_phone_cant_play_this_file, what))
            !transcoding && downloaded && missing -> OnError.Fail(tr(MR.strings.the_downloaded_file_is_gone_tap_retry))
            !transcoding && downloaded && network -> OnError.Fail(tr(MR.strings.the_downloaded_file_cant_be_read_you, what))
            // 电脑明确回了错误：重试也没用
            httpStatus == 404 -> OnError.Fail(tr(MR.strings.the_pc_cant_find_this_file_it_may_have))
            httpStatus == 401 -> OnError.Fail(tr(MR.strings.the_pc_refused_this_phone_it_may_have))
            // 403 可能是这条线路不行（外网要 HTTPS、电脑关了外网访问）：先重试换线路
            network && netRetries < (if (unspecified) 1 else 2) -> OnError.Reconnect
            httpStatus == 403 -> OnError.Fail(tr(MR.strings.the_pc_doesnt_allow_access_http_403), network = true)
            httpStatus >= 500 -> OnError.Fail(tr(MR.strings.something_went_wrong_on_the_pc_http_try, httpStatus), network = true)
            network && (transcoding || !unspecified) -> OnError.Fail(tr(MR.strings.network_error_check_that_the_pc_is, what), network = true)
            transcoding -> OnError.Fail(tr(MR.strings.cant_play, what))
            else -> OnError.Transcode
        }
    }
}

/** 一次缓冲里真正因为「慢」等了多久：每秒问一次收到了多少字节，最近 2 秒一点都没收到就是断网，不是慢，不计时 */
internal class StallClock(private val limitMs: Long, start: Long) {
    private var bytes = start
    private var quiet = 0L
    private var slow = 0L
    /** 这次缓冲里断过网 */
    var dead = false; private set

    /** 过了 [ms]，到现在一共收到 [total] 字节；返回 true 表示慢得该降画质了 */
    fun tick(ms: Long, total: Long): Boolean {
        quiet = if (total > bytes) 0 else quiet + ms
        bytes = total
        if (quiet > 2_000) dead = true else slow += ms
        return slow >= limitMs
    }
}

/** 断网停下后等网络回来自己接着放：隔多久找一次电脑、最多等多久 */
internal object WaitRules {
    const val GIVE_UP_MS = 10 * 60_000L
    fun nextMs(tries: Int): Long = (3_000L + tries * 2_000L).coerceAtMost(15_000L)
    /** 电脑明确回了错误（403、500…）的不等：等也没用 */
    fun worth(local: Boolean, network: Boolean, httpStatus: Int) = network && !local && httpStatus == 0
}

/**
 * 外网自动画质：放起来之后 2 分钟里卡了 3 次，或者一次卡超过 6 秒（刚打开时 10 秒），就降一档。
 * 网断了、一个字节都收不到的时间不算（见 [StallClock]）：进一趟电梯不该让后面 20 分钟都看低画质。
 * 记住这条网络上降到了哪一档，下一个视频直接从这档开始；20 分钟没再降就升回一档；换了网络从原画重新试。
 */
internal class AutoQuality(private val now: () -> Long = System::currentTimeMillis) {
    private var level = 0
    private var levelAt = 0L
    private var route: Any? = null
    private val stalls = ArrayDeque<Long>()

    /** 打开新视频时从哪档开始 */
    fun startLevel(r: Any): Int {
        val t = now()
        if (r != route) { route = r; level = 0 }
        if (level > 0 && t - levelAt > 20 * 60_000L) { level--; levelAt = t }
        return level
    }

    /** 卡了一下又缓冲好了（不算拖动后的）：返回 true 表示该降档了 */
    fun recovered(): Boolean {
        val t = now()
        stalls.addLast(t)
        while (stalls.isNotEmpty() && t - stalls.first() > 120_000) stalls.removeFirst()
        return stalls.size >= 3
    }

    /** 一次缓冲等这么久还没好就降档 */
    fun stallLimitMs(readyOnce: Boolean) = if (readyOnce) 6_000L else 10_000L

    /** 降到了 [to] 档 */
    fun lowered(to: Int) { level = maxOf(level, to); levelAt = now(); stalls.clear() }

    /** 换了一项：卡顿次数重新算 */
    fun newItem() = stalls.clear()
}
