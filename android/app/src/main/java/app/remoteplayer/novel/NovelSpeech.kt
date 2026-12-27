package app.remoteplayer.novel

import android.content.Context
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.Settings
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.remoteplayer.data.Root
import app.remoteplayer.util.AppMessages
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 正在听的书。[sentence] 是正在念（或马上要念）的一句；[waiting] 是在等引擎；[problem] 不为 null 时停在这里，再按播放会重试 */
data class SpeechNow(
    val root: Root, val path: String, val title: String, val chapter: String,
    val sentence: Sentence?, val playing: Boolean, val waiting: Boolean, val problem: String?,
)

/** 定时停止：[endAt] 是到点的时刻（currentTimeMillis），[chapter] 是听完这一章 */
data class SpeechSleep(val endAt: Long? = null, val chapter: Boolean = false) {
    val active get() = endAt != null || chapter
}

/**
 * 听书。属于 App，离开阅读页、锁屏后接着念；通知栏和耳机由 [SpeechService] 接过来。
 *
 * 引擎一句一句合成到文件（[SpeechEngine]），提前备好后面几句，用播放器连着放。
 * 所以暂停能停在字上、变速马上生效，来电话、拔耳机、和音乐互相让位都由播放器处理。
 * 只在界面线程用。
 */
@OptIn(UnstableApi::class)
class NovelSpeech(private val context: Context, private val settings: Settings, private val novels: NovelStore) {
    private class Clip(val sentence: Sentence, val file: File, val endsChapter: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dir = File(context.cacheDir, "novel-speech")
    private val engine = SpeechEngine(context)
    private var files = 0

    private val _now = MutableStateFlow<SpeechNow?>(null)
    val now: StateFlow<SpeechNow?> = _now.asStateFlow()
    private val _sleep = MutableStateFlow(SpeechSleep())
    val sleep: StateFlow<SpeechSleep> = _sleep.asStateFlow()
    private val _voices = MutableStateFlow<List<SpeechVoice>>(emptyList())
    val voices: StateFlow<List<SpeechVoice>> = _voices.asStateFlow()

    private var source: SpeechSource? = null
    private var current: Clip? = null
    /** 刚开始或刚跳转，第一句还没合成好时，要从哪念起 */
    private var from = TextSpot(0, 0)
    private var pending: Sentence? = null

    private var maker: Job? = null
    /** 播放列表动了一下，[make] 看看要不要接着备 */
    private val moved = MutableStateFlow(0)
    /** 念到书末了，后面没有了 */
    private var allMade = false
    private var broken: String? = null
    private var problem: String? = null
    /** 这次开始以来念出过声。一句都没念出来就出错时，没有什么可留着重试的 */
    private var spoken = false
    /** 听书面板开着：问题写在面板上，不用再弹提示 */
    private var watched = false

    private var sleepJob: Job? = null
    private var sleepDue = false
    private var stepJob: Job? = null
    private var controller: ListenableFuture<MediaController>? = null

    /** 等引擎时播放器是停着的，不会拦着手机睡着 */
    private val gap = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "remoteplayer:novel-speech").apply { setReferenceCounted(false) }

    init {
        // 上次念着时被系统杀掉会剩下
        scope.launch(Dispatchers.IO) { dir.deleteRecursively() }
    }

    private var created = false
    internal val player: ExoPlayer by lazy {
        created = true
        ExoPlayer.Builder(context)
            // 内容标成「说话」：别的 App 短暂出声时停一下，而不是压低音量混着念
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build().apply { addListener(listener) }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) { (item?.localConfiguration?.tag as? Clip)?.let(::reached) }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED && player.mediaItemCount > 0) drained()
            publish()
        }
        override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) slept()
            if (!play) { save(); gap.release() }
            publish()
        }
        override fun onPlayerError(error: PlaybackException) { broken = tr(MR.strings.cant_play_the_speech, error.errorCodeName); fail() }
    }

    val position: TextSpot get() = current?.sentence?.start ?: pending?.start ?: from
    /** 正在念的这一句放到了几分之几 */
    val heard: Float
        get() = if (current == null) 0f else player.duration.let { if (it == C.TIME_UNSET || it <= 0) 0f else (player.currentPosition.toFloat() / it).coerceIn(0f, 1f) }

    fun isOn(root: Root, path: String) = source?.let { it.root == root && it.path == path } == true

    // ---- 控制 ----

    /** 从 [at] 念起。调用的地方都紧接着打开听书面板 */
    fun start(book: SpeechSource, at: TextSpot) {
        if (!book.sameBook(source)) { save(); cancelSleep() }
        source = book
        spoken = false
        watched = true // 没有引擎时出错很快，等面板自己来说就晚了
        connect()
        restart(at)
    }

    /** 阅读页的文字、替换或章节变了（或者又打开了这本书）。[at] 是阅读页现在的位置 */
    fun update(book: SpeechSource, at: TextSpot) {
        val old = source ?: return
        if (!book.sameBook(old)) return
        if (book.text == old.text) { old.feed.heads = book.feed.heads; publish(); return }
        val to = book.spotFrom(old, position) ?: at
        source = book
        restart(to, player.playWhenReady)
    }

    fun watch(on: Boolean) {
        watched = on
        if (!on && problem != null && !spoken) stop()
    }

    fun toggle() = if (_now.value?.playing == true) pause() else play()

    fun play() {
        if (source == null) return
        // 定时在暂停的时候到了，不能一按播放又停
        if (sleepDue) cancelSleep()
        connect()
        if (problem != null || maker?.isActive != true && !allMade) restart(position) else player.play()
    }

    fun pause() { if (created) player.pause() }

    /** 上一段、下一段。连着点时一次一次来 */
    fun step(by: Int) {
        val before = stepJob
        stepJob = scope.launch {
            before?.join()
            val book = source ?: return@launch
            val at = position
            val to = withContext(Dispatchers.Default) { book.feed.paragraph(at, by) }
            if (to != null && source === book) jump(to)
        }
    }

    private fun jump(to: Sentence) {
        // 往后跳时多半已经备好了
        val ready = (0 until player.mediaItemCount).firstOrNull { clip(it)?.sentence == to }
        if (ready == null) restart(to.start, player.playWhenReady, to) else player.seekTo(ready, 0)
    }

    fun setSpeed(speed: Float) {
        settings.novelSpeech.set(settings.novelSpeech.value.copy(speed = speed))
        if (created) player.setPlaybackSpeed(speed)
    }

    fun setVoice(id: String) {
        if (id == settings.novelSpeech.value.voice) return
        settings.novelSpeech.set(settings.novelSpeech.value.copy(voice = id))
        if (source != null) restart(position, player.playWhenReady)
    }

    fun stop() {
        if (source == null) return
        save()
        val old = maker
        source = null
        current = null; pending = null; problem = null
        cancelSleep()
        clear()
        gap.release()
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        publish()
        context.stopService(Intent(context, SpeechService::class.java))
        scope.launch {
            old?.cancelAndJoin()
            if (source != null) return@launch // 马上又开始了
            engine.close()
            withContext(Dispatchers.IO) { dir.listFiles().orEmpty().forEach { it.delete() } }
        }
    }

    // ---- 合成和播放 ----

    private fun clip(i: Int) = player.getMediaItemAt(i).localConfiguration?.tag as? Clip

    private fun clear() {
        if (!created) return
        val old = (0 until player.mediaItemCount).mapNotNull(::clip)
        player.stop()
        player.clearMediaItems()
        old.forEach { it.file.delete() }
    }

    private fun restart(at: TextSpot, play: Boolean = true, first: Sentence? = null) {
        val book = source ?: return
        from = at
        pending = first
        current = null
        allMade = false; broken = null; problem = null
        clear()
        player.setPlaybackSpeed(settings.novelSpeech.value.speed)
        player.playWhenReady = play
        if (play) gap.acquire(GAP_MS)
        val old = maker
        maker = scope.launch {
            old?.cancelAndJoin()
            make(book, at)
        }
        publish()
    }

    /** 从 [at] 起一句一句合成，攒够了就等着 */
    private suspend fun make(book: SpeechSource, at: TextSpot) {
        try {
            var s = withContext(Dispatchers.Default) { book.feed.at(at) }
            if (s != null) {
                pending = s
                publish()
                engine.open(settings.novelSpeech.value.voice, withContext(Dispatchers.Default) { book.feed.chineseAt(at) })
                _voices.value = engine.voices()
            }
            var silent = 0
            while (s != null) {
                moved.first { ahead() < AHEAD }
                val file = File(dir, "${++files}.wav")
                val said = try {
                    withContext(Dispatchers.IO) { dir.mkdirs() }
                    engine.say(s.text, file)
                } catch (e: Throwable) {
                    file.delete()
                    throw e
                }
                val here = s
                val next = withContext(Dispatchers.Default) { book.feed.after(here) }
                if (said) {
                    silent = 0
                    add(Clip(here, file, next == null || book.feed.chapterAt(next.paragraph) != book.feed.chapterAt(here.paragraph)))
                } else {
                    file.delete()
                    if (++silent >= MAX_SILENT) throw SpeechProblem(tr(MR.strings.the_speech_engine_made_no_sound_try))
                }
                s = next
            }
            allMade = true
        } catch (e: SpeechProblem) {
            broken = e.message
        }
        if (empty()) drained()
    }

    /** 放完了，在等下一句 */
    private fun empty() = player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED

    /** 后面备好了多少字 */
    private fun ahead(): Int = (player.currentMediaItemIndex + 1 until player.mediaItemCount).sumOf { clip(it)?.sentence?.text?.length ?: 0 }

    private fun add(clip: Clip) {
        val waiting = player.playbackState == Player.STATE_ENDED && player.mediaItemCount > 0
        player.addMediaItem(MediaItem.Builder().setUri(Uri.fromFile(clip.file)).setTag(clip).build())
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        else if (waiting) player.seekTo(player.mediaItemCount - 1, 0)
    }

    /** 轮到 [clip] 了 */
    private fun reached(clip: Clip) {
        if (clip === current) return
        val before = current?.sentence
        current = clip
        spoken = true
        pending = null
        gap.release()
        val done = player.currentMediaItemIndex
        if (done > 0) {
            val old = (0 until done).mapNotNull(::clip)
            player.removeMediaItems(0, done)
            old.forEach { it.file.delete() }
        }
        if (before?.paragraph != clip.sentence.paragraph) save()
        arm()
        moved.value++
        publish()
    }

    /** 备好的都放完了：念到书末、出错，或者引擎还没跟上 */
    private fun drained() {
        if (source == null) return
        if (broken != null) fail()
        else if (allMade) {
            AppMessages.show(if (current == null) tr(MR.strings.theres_nothing_to_read_after_this) else tr(MR.strings.finished_this_book))
            stop()
        } else if (player.playWhenReady) gap.acquire(GAP_MS)
    }

    private fun fail() {
        val why = broken ?: return
        problem = why
        maker?.cancel()
        player.pause()
        gap.release()
        if (!watched) AppMessages.show(why)
        // 念到一半出错留着通知，方便重试；根本没念起来就收掉，不在通知栏里留一条
        if (!watched && !spoken) stop() else publish()
    }

    private fun publish() {
        val book = source
        if (book == null) { _now.value = null; return }
        val s = current?.sentence ?: pending
        val on = player.playWhenReady && problem == null
        _now.value = SpeechNow(
            book.root, book.path, book.title, book.feed.titleAt((s?.start ?: from).paragraph), s,
            playing = on, waiting = on && player.playbackState != Player.STATE_READY, problem = problem,
        )
    }

    /** 记住听到哪。能不能留记录由 NovelStore 按库判断 */
    private fun save() {
        val book = source ?: return
        val s = current?.sentence ?: return
        novels.update(book.root, book.path) {
            it.copy(
                paragraph = s.paragraph, offset = s.from, progress = book.feed.progress(s), chapter = book.feed.titleAt(s.paragraph),
                updated = System.currentTimeMillis(), unlisted = false,
            )
        }
    }

    // ---- 定时停止 ----

    /** 到点后念完那一句再停 */
    fun sleepAfter(minutes: Int) {
        cancelSleep()
        _sleep.value = SpeechSleep(endAt = System.currentTimeMillis() + minutes * 60_000L)
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            sleepDue = true
            // 本来就停着，直接算到点了
            if (player.playWhenReady) arm() else cancelSleep()
        }
    }

    fun sleepAfterChapter() {
        cancelSleep()
        _sleep.value = SpeechSleep(chapter = true)
        arm()
    }

    fun cancelSleep() {
        sleepJob?.cancel()
        sleepDue = false
        _sleep.value = SpeechSleep()
        arm()
    }

    private fun arm() { if (created) player.pauseAtEndOfMediaItems = sleepDue || _sleep.value.chapter && current?.endsChapter == true }

    private fun slept() {
        AppMessages.show(if (_sleep.value.chapter) tr(MR.strings.finished_this_chapter_reading_stopped) else tr(MR.strings.times_up_reading_stopped))
        cancelSleep()
    }

    // ---- 后台 ----

    /** 连上后台服务：通知栏、锁屏的控制由它显示，念的时候不会被系统收走 */
    private fun connect() {
        if (controller != null) return
        controller = MediaController.Builder(context, SessionToken(context, ComponentName(context, SpeechService::class.java))).buildAsync().also { f ->
            f.addListener({
                // 没连上，或者服务后来自己退了：下次播放时再连
                if (controller === f && runCatching { f.get() }.isFailure) controller = null
            }, ContextCompat.getMainExecutor(context))
        }
    }

    /** 服务退出了（划掉任务） */
    internal fun serviceGone() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
    }

    private companion object {
        /** 后面备好这么多字就先歇着，按平常的语速大约一分钟 */
        const val AHEAD = 250
        /** 连着这么多句没有声音就不念了 */
        const val MAX_SILENT = 5
        const val GAP_MS = 90_000L
    }
}
