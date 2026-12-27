import app.remoteplayer.ChineseTexts
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.Folders
import app.remoteplayer.data.FileEntry
import app.remoteplayer.playback.Repeat
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.desktop.net.External
import app.remoteplayer.desktop.net.LocalApi
import app.remoteplayer.desktop.mpv.MpvEvent
import app.remoteplayer.desktop.mpv.MpvState
import app.remoteplayer.desktop.mpv.PlayerOutput
import app.remoteplayer.desktop.playback.Playback
import app.remoteplayer.desktop.playback.desktopEvents
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.coroutines.CoroutineContext

/** 假的播放输出：记下让它放了什么，由测试替 mpv 发事件、改状态 */
class FakeOutput : PlayerOutput {
    override val state = MutableStateFlow(MpvState())
    override val events = MutableSharedFlow<MpvEvent>(extraBufferCapacity = 16)
    val loads = mutableListOf<Pair<String, Long>>()
    var destroyed = false

    override fun load(path: String, startMs: Long, paused: Boolean) {
        loads += path to startMs
        state.update { it.copy(path = path, posMs = startMs, durMs = 0, paused = paused, eof = false, idle = false) }
    }
    override fun stop() = state.update { it.copy(idle = true) }
    override fun setPaused(p: Boolean) = state.update { it.copy(paused = p) }
    override fun togglePause() = setPaused(!state.value.paused)
    override fun seekTo(ms: Long) = state.update { it.copy(posMs = ms, eof = false) }
    override fun seekBy(ms: Long) = seekTo(state.value.posMs + ms)
    override fun setVolume(v: Int) = state.update { it.copy(volume = v) }
    override fun setSpeed(s: Double) = state.update { it.copy(speed = s) }
    override fun setAudio(id: String) {}
    override fun setSub(id: String) {}
    override fun setSubDelay(ms: Long) {}
    override fun addSub(path: String) {}
    val props = mutableMapOf<String, String>()
    override fun setProp(name: String, value: String) { props[name] = value }
    override fun getProp(name: String): String? = if (name == "path") state.value.path else null
    override fun destroy() { destroyed = true }

    /** 文件打开了，放到 [posMs]，总长 [durMs] */
    fun opened(durMs: Long, posMs: Long = state.value.posMs) {
        events.tryEmit(MpvEvent.FileLoaded)
        state.update { it.copy(durMs = durMs, posMs = posMs) }
    }
}

/**
 * 和真的播放器一样只在一个线程上跑（那边是界面线程）：测试线程上的立刻执行，别的线程回来的先放着，不插进来。
 * 用 Unconfined 的话，问服务要文件位置失败后会在后台线程上跳到下一个，和测试抢着改队列，时好时坏
 */
class OneThread : CoroutineDispatcher() {
    private val home = Thread.currentThread()
    override fun isDispatchNeeded(context: CoroutineContext) = Thread.currentThread() !== home
    override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
}

class DesktopPlaybackTest {
    init { ChineseTexts.use() }

    private val scope = CoroutineScope(SupervisorJob() + OneThread())
    private val dir = kotlin.io.path.createTempDirectory("deskplay").toFile()
    private var clock = 1_000_000L
    private val outputs = mutableListOf<FakeOutput>()
    private val store = DesktopStore(File(dir, "data").apply { mkdirs() })
    private lateinit var playback: Playback

    private fun file(name: String): FileEntry {
        val f = File(dir, name).apply { writeText("x") }
        val p = f.absolutePath.replace('\\', '/')
        return FileEntry(name, p, 1, f.lastModified())
    }

    private fun start(): Playback = Playback(LocalApi(), store, scope, desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), store, scope), pageOpen = { false }, newOutput = { FakeOutput().also(outputs::add) }, now = { clock })
        .also { playback = it }

    private val out get() = outputs.single()
    private fun loadedNames() = out.loads.map { File(it.first).name }

    @After fun done() { playback.release(); scope.cancel() }

    // 歌曲放完接下一首；默认列表循环，关掉循环时放完停下
    @Test fun advancesThroughQueue() {
        val songs = listOf(file("1.mp3"), file("2.mp3"))
        start().play(External.root, songs, songs[0], "歌", shuffle = false)
        assertEquals(listOf("1.mp3"), loadedNames())
        out.opened(200_000)
        out.events.tryEmit(MpvEvent.Ended(eof = true, error = null))
        assertEquals(listOf("1.mp3", "2.mp3"), loadedNames())
        out.opened(200_000)
        out.events.tryEmit(MpvEvent.Ended(eof = true, error = null))
        assertEquals("歌曲默认列表循环", listOf("1.mp3", "2.mp3", "1.mp3"), loadedNames())

        store.update { it.copy(repeat = Repeat.OFF) }
        playback.play(External.root, songs, songs[1], "歌", shuffle = false)
        out.opened(200_000)
        out.events.tryEmit(MpvEvent.Ended(eof = true, error = null))
        assertEquals("不循环：最后一首放完不再加载", listOf("1.mp3", "2.mp3", "1.mp3", "2.mp3"), loadedNames())
        assertTrue(out.state.value.paused)
    }

    // 第一次放歌时才新建输出。文件开得比排队中的任务快，也要记进最近
    @Test fun firstSongIsRecorded() {
        val waiting = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        val queued = CoroutineScope(SupervisorJob() + object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
        })
        val quick = object : PlayerOutput by FakeOutput().also(outputs::add) {
            override fun load(path: String, startMs: Long, paused: Boolean) { out.load(path, startMs, paused); out.opened(200_000) }
        }
        playback = Playback(LocalApi(), store, queued, desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), store, queued), pageOpen = { false }, newOutput = { quick }, now = { clock })
        val songs = listOf(file("1.mp3"))
        playback.play(External.root, songs, songs[0], "歌", shuffle = false)
        while (true) (waiting.poll() ?: break).run()
        assertEquals(listOf("1.mp3"), loadedNames())
        assertEquals(listOf(songs[0].path), store.data.value.recents.map { it.path })
        queued.cancel()
    }

    // 「顺序播放」「随机播放」只管这一次：不沿用单个循环，也不改记住的方式（和手机一样）
    @Test fun playButtonsAreOneTime() {
        val songs = listOf(file("1.mp3"), file("2.mp3"), file("3.mp3"))
        store.update { it.copy(repeat = Repeat.ONE) }
        start().play(External.root, songs, null, "歌", shuffle = false)
        assertEquals(Repeat.ALL, playback.ui.value.queue.repeat)
        playback.play(External.root, songs, null, "歌", shuffle = true)
        assertTrue(playback.ui.value.queue.shuffle)
        assertEquals("记住的没变", false to Repeat.ONE, store.data.value.shuffle to store.data.value.repeat)
        playback.play(External.root, songs, songs[1], "歌")
        assertEquals("点某一首：照记住的来", false to Repeat.ONE, playback.ui.value.queue.let { it.shuffle to it.repeat })
        val eps = listOf(file("a.mp4"), file("b.mp4"))
        store.update { it.copy(videoRepeat = Repeat.ONE) }
        playback.play(External.root, eps, null, "剧", shuffle = false)
        assertEquals(Repeat.OFF, playback.ui.value.queue.repeat)
    }

    // 放不了就跳到下一个；整个列表都放不了时停下来，不来回跳
    @Test fun skipsThenStopsOnErrors() {
        val songs = listOf(file("a.mp3"), file("b.mp3"), file("c.mp3"))
        start().play(External.root, songs, songs[0], "歌", shuffle = false)
        out.events.tryEmit(MpvEvent.Ended(eof = false, error = "坏了"))
        out.events.tryEmit(MpvEvent.Ended(eof = false, error = "坏了"))
        assertEquals(listOf("a.mp3", "b.mp3", "c.mp3"), loadedNames())
        out.events.tryEmit(MpvEvent.Ended(eof = false, error = "坏了"))
        assertEquals("三个都放不了：停下", 3, out.loads.size)
        assertTrue(playback.isIdle)
    }

    // 长音频：记下听到哪，下次接着放；放完了从头。不进视频的进度
    @Test fun longAudioResumes() {
        val book = listOf(file("第1回.mp3"), file("第2回.mp3"))
        start().play(External.root, book, book[0], "书", shuffle = false)
        out.opened(durMs = 3_600_000)
        clock += 60_000
        out.state.update { it.copy(posMs = 1_200_000) }
        playback.next() // 换走时记
        assertEquals(1_200_000L, store.records.listening(External.root, book[0].path)?.positionMs)
        assertTrue(store.history.positions.isEmpty())
        out.opened(durMs = 3_600_000)
        clock += 60_000
        out.state.update { it.copy(posMs = 900_000) }
        playback.previous() // 直接回上一个，不是回开头
        assertEquals("第1回.mp3", loadedNames().last())
        assertEquals(1_200_000L, out.loads.last().second)
        assertEquals(900_000L, store.records.listening(External.root, book[1].path)?.positionMs)
        // 放完：接着放下一个听到一半的，这个清掉
        out.opened(durMs = 3_600_000)
        clock += 60_000
        out.state.update { it.copy(posMs = 3_599_900) }
        out.events.tryEmit(MpvEvent.Ended(eof = true, error = null))
        assertEquals("第2回.mp3", loadedNames().last())
        assertEquals(900_000L, out.loads.last().second)
        assertNull(store.records.listening(External.root, book[0].path))
        // 关掉「记录最近听过」：以前记的也不用
        store.update { it.copy(noMusicHistory = true) }
        assertNull(store.records.listening(External.root, book[1].path))
        store.update { it.copy(noMusicHistory = false) }
        store.records.clearRecents(music = true)
        assertTrue(store.history.listening.isEmpty())
    }

    // 普通的歌：换走再回来从头放；放了一会儿按「上一首」先回开头
    @Test fun songsStartOver() {
        val songs = listOf(file("1.mp3"), file("2.mp3"))
        start().play(External.root, songs, songs[1], "歌", shuffle = false)
        out.opened(durMs = 300_000)
        clock += 60_000
        out.state.update { it.copy(posMs = 150_000) }
        playback.previous()
        assertEquals(1, out.loads.size)
        assertEquals(0L, out.state.value.posMs)
        out.state.update { it.copy(posMs = 150_000) }
        playback.next(); playback.next() // 绕一圈回来
        assertEquals("2.mp3" to 0L, loadedNames().last() to out.loads.last().second)
        assertTrue(store.history.listening.isEmpty())
    }

    // 正在放第一个时按「上一个」：从头放它，不跳到最后一个；视频几秒内能回去
    @Test fun previousAtFirstRestarts() {
        store.update { it.copy(videoBackground = true) }
        val eps = listOf(file("第1集.mkv"), file("第2集.mkv"), file("第3集.mkv"))
        start()
        val notices = mutableListOf<app.remoteplayer.util.Notice>()
        scope.launch { playback.messages.collect { notices += it } }
        playback.play(External.root, eps, eps[0], "剧", shuffle = false)
        out.opened(durMs = 1_440_000)
        clock += 60_000
        out.state.update { it.copy(posMs = 600_000) }
        playback.previous()
        assertEquals("没有换", 1, out.loads.size)
        assertEquals(0L, out.state.value.posMs)
        assertEquals("回到 10:00", notices.last().action)
        playback.seekTo(600_000)
        playback.next(); playback.previous()
        assertEquals("第1集.mkv", loadedNames().last())
        // 歌也一样
        val songs = listOf(file("1.mp3"), file("2.mp3"))
        playback.play(External.root, songs, songs[0], "歌", shuffle = false)
        out.opened(durMs = 200_000)
        val n = out.loads.size
        out.state.update { it.copy(posMs = 2_000) }
        playback.previous()
        assertEquals(n, out.loads.size)
        assertEquals(0L, out.state.value.posMs)
    }

    // 收在托盘里（看不到画面，也不在后台放视频）按「上一个」：越过视频，不然总是被弹回原来那首
    @Test fun previousOverVideoInTray() {
        val list = listOf(file("1.mp3"), file("2.mp4"), file("3.mp3"))
        start().play(External.root, list, list[2], "x", shuffle = false)
        out.opened(200_000)
        playback.previous()
        assertEquals("1.mp3", playback.current?.file?.name)
        // 窗口开着：打开播放页看画面，不跳过
        playback.release(); outputs.clear()
        playback = Playback(LocalApi(), store, scope, desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), store, scope), pageOpen = { false }, canShowPicture = { true }, newOutput = { FakeOutput().also(outputs::add) }, now = { clock })
        playback.play(External.root, list, list[2], "x", shuffle = false)
        out.opened(200_000)
        playback.previous()
        assertEquals("2.mp4", playback.current?.file?.name)
    }

    // 收在托盘里，前面全是视频：说一声，不动位置（以前回到开头，放到哪就没了）
    @Test fun previousOnlyVideosInTray() {
        val list = listOf(file("1.mp4"), file("2.mp4"), file("3.mp3"))
        start(); val said = notices()
        playback.play(External.root, list, list[2], "x", shuffle = false)
        out.opened(200_000, posMs = 2_000)
        playback.previous()
        assertEquals("3.mp3" to 2_000L, playback.current?.file?.name to out.state.value.posMs)
        assertTrue(said.toString(), said.lastOrNull()?.text.orEmpty().contains("前面都是视频"))
        // 真的是第一个：照旧从头放，不提视频
        playback.play(External.root, list.reversed(), list[2], "x", shuffle = false); said.clear()
        out.opened(200_000, posMs = 2_000)
        playback.previous()
        assertEquals(0L, out.state.value.posMs); assertTrue(said.isEmpty())
    }

    // 视频：记下看到哪里，下次从那里接着放；刚切过去时的「结尾」事件不算放完
    @Test fun videoProgressAndResume() {
        store.update { it.copy(videoBackground = true) } // 没开播放页也放（只出声音），省得测试里要画面窗口
        val eps = listOf(file("第1集.mkv"), file("第2集.mkv"))
        start().play(External.root, eps, eps[0], "剧", shuffle = false)
        out.opened(durMs = 1_440_000)
        out.events.tryEmit(MpvEvent.Ended(eof = true, error = null)) // 刚打开就报结尾：上一个文件残留的状态
        assertEquals(1, out.loads.size)
        clock += 60_000
        out.state.update { it.copy(posMs = 600_000) }
        playback.pause() // 暂停时记进度
        assertEquals(600_000L, store.records.position(External.root, eps[0].path)?.positionMs)
        // 再打开同一集：从 10 分钟处接着放
        playback.play(External.root, eps, eps[0], "剧", shuffle = false)
        assertEquals(600_000L, out.loads.last().second)
        // 放到结尾：记为看完、进度清掉，自动下一集
        out.opened(durMs = 1_440_000)
        clock += 60_000
        out.state.update { it.copy(posMs = 1_439_500) }
        out.events.tryEmit(MpvEvent.Ended(eof = true, error = null))
        assertNull(store.records.position(External.root, eps[0].path))
        assertEquals("第2集.mkv", File(out.loads.last().first).name)
    }

    /** 收下提示，点最后一条上的按钮 */
    private fun notices() = java.util.concurrent.CopyOnWriteArrayList<app.remoteplayer.util.Notice>().also { l -> scope.launch { playback.messages.collect(l::add) } }

    // 自己排过的队列被换掉：点「撤销」，队列、那首歌和放到哪里一起回来；没排过的不提示
    @Test fun undoReplacedQueue() {
        val songs = listOf(file("1.mp3"), file("2.mp3"), file("3.mp3"))
        val other = listOf(file("x.mp3"), file("y.mp3"))
        start(); val said = notices()
        playback.play(External.root, songs, songs[0], "歌", shuffle = false)
        playback.play(External.root, songs, songs[1], "歌", shuffle = false)
        assertTrue("没排过，直接换", said.none { it.action != null })
        playback.enqueue(External.root, listOf(other[1]), next = true)
        out.opened(200_000, posMs = 66_000)
        playback.play(External.root, other, other[0], "别的", shuffle = false)
        assertEquals("x.mp3", loadedNames().last())
        val n = said.last(); assertEquals("撤销", n.action)
        n.onAction()
        assertEquals("2.mp3" to 66_000L, out.loads.last().let { File(it.first).name to it.second })
        assertEquals(listOf("1.mp3", "2.mp3", "y.mp3", "3.mp3"), playback.ui.value.queue.items.map { it.file.name })
        assertEquals("歌", playback.ui.value.folderName)
    }

    // 私密的在放：系统媒体控件不显示；不进首页的最近；不同步；存下来的队列里没有它，直接打开的私密文件也一样
    @Test fun privateStaysInside() {
        val lib = app.remoteplayer.data.Root("s", "私密")
        store.privacy.savePrivate("s", dir.path + "/密", true)
        File(dir, "密").mkdirs()
        val direct = file("密/2.mp3")
        val normal = file("1.mp3")
        start()
        for ((root, f) in listOf(External.root to direct, External.root to normal)) {
            playback.play(root, listOf(f), f, "列表", shuffle = false); out.opened(200_000); playback.saveQueue(); store.flush()
            val private = f === direct
            assertEquals(if (private) "no" else "yes", out.props["media-controls"])
            assertEquals(if (private) "私密内容" else f.title, out.props["force-media-title"])
            assertEquals(!private, store.data.value.recents.any { it.path == f.path })
            assertEquals(!private, store.rules.syncsProgress(root, f.path))
            assertEquals(if (private) emptyList<String>() else listOf(f.path), store.loadQueue()?.items.orEmpty().map { it.file.path })
        }
        for (what in app.remoteplayer.data.PrivateAllow.entries - app.remoteplayer.data.PrivateAllow.PIP - app.remoteplayer.data.PrivateAllow.STATUS_LYRICS) store.private.setAllowed(what, true)
        assertFalse("都放开了也不同步", store.rules.syncsProgress(lib, "a.mkv"))
        playback.play(External.root, listOf(direct), direct, "列表", shuffle = false)
        assertEquals("放开了才显示", direct.title, out.props["force-media-title"])
    }

    // 锁上私密库以后再点「撤销」：私密的歌不能回到播放条上；普通的照样能撤销
    @Test fun undoAfterLock() {
        val secret = listOf(file("密1.mp3"), file("密2.mp3")); val songs = listOf(file("1.mp3"), file("2.mp3"))
        val lib = app.remoteplayer.data.Root("s", "私密")
        store.privacy.savePrivate("s", "D:/S", true)
        fun names() = playback.ui.value.queue.items.map { it.file.name }
        start(); val said = notices()
        // 提示可能由别的线程送到，等它来
        fun undo(text: String, before: Int) = (1..200).firstNotNullOf { said.toList().drop(before).lastOrNull { n -> n.action != null } ?: null.also { Thread.sleep(10) } }.also { assertTrue(it.text, text in it.text) }
        var seen: Int
        playback.play(lib, secret, secret[0], "密", shuffle = false)
        seen = said.size; playback.remove(1); playback.dropPrivate(); undo("已移出队列", seen).onAction()
        assertTrue("移出的不回来 ${names()}", names().isEmpty())
        playback.play(lib, secret, secret[0], "密", shuffle = false); playback.enqueue(External.root, songs, next = false)
        seen = said.size; playback.play(External.root, songs, songs[0], "歌", shuffle = false)
        playback.dropPrivate(); undo("已换成", seen).onAction()
        assertEquals("换掉的队列不回来", listOf("1.mp3", "2.mp3"), names())
        seen = said.size; playback.remove(1); playback.dropPrivate(); undo("2", seen).onAction()
        assertEquals("没有私密内容的照样能撤销", listOf("1.mp3", "2.mp3"), names())
    }

    // 移出私密的：队列里还有同一个库的，列表名留着；没有了就换掉，撤销时一起回来
    @Test fun undoBringsBackTheListName() {
        val secret = listOf(file("密1.mp3"), file("密2.mp3")); val lib = app.remoteplayer.data.Root("s", "私密")
        store.privacy.savePrivate("s", "D:/S", true)
        start(); val said = notices()
        fun name() = playback.ui.value.folderName
        playback.play(lib, secret, secret[0], "密的文件夹", shuffle = false)
        playback.remove(1); assertEquals("密的文件夹", name())
        playback.enqueue(External.root, listOf(file("1.mp3")), next = true)
        playback.move(1, 0)
        playback.remove(1); assertEquals("私密的都拿掉了，不留它的文件夹名", "播放队列", name())
        said.last { it.action != null }.onAction()
        assertEquals("密的文件夹", name())
        // 移出不是正在放的，撤销走的是另一条路
        playback.play(lib, secret.take(1), secret[0], "密的文件夹", shuffle = false)
        playback.enqueue(External.root, listOf(file("2.mp3")), next = false)
        playback.jumpTo(1); playback.remove(0); assertEquals("播放队列", name())
        said.last { it.action != null }.onAction()
        assertEquals("密的文件夹", name())
    }

    // 移除媒体库以后，以前的「撤销」不能把它的文件带回来，更不能存进盘里
    @Test fun undoAfterRemovingLibrary() {
        val secret = listOf(file("密1.mp3"), file("密2.mp3")); val lib = app.remoteplayer.data.Root("s", "私密")
        val actions = app.remoteplayer.data.PrivateActions(store.privacy, store.records, app.remoteplayer.desktop.storage.DesktopPrivateHost({ playback.saveQueue() }, { playback.dropLibrary(it) }, { playback.stopRecording(it) }))
        start(); val said = notices()
        for (private in listOf(true, false)) {
            if (private) store.privacy.savePrivate("s", "D:/S", true)
            playback.play(lib, secret, secret[0], "密", shuffle = false)
            playback.remove(1)
            val undo = said.last { it.action != null }
            actions.removeLibrary("s"); undo.onAction(); store.flush()
            assertEquals(emptyList<String>(), playback.ui.value.queue.items.map { it.file.name })
            assertNull(store.loadQueue()?.takeIf { !it.isEmpty })
        }
    }

    // 移出正在放的那首再撤销：从原来的位置接着放；移出别的再撤销：正在放的不受影响
    @Test fun undoRemove() {
        val songs = listOf(file("1.mp3"), file("2.mp3"), file("3.mp3"))
        start(); val said = notices()
        playback.play(External.root, songs, songs[1], "歌", shuffle = false)
        out.opened(200_000, posMs = 50_000)
        playback.remove(1)
        assertEquals("3.mp3", loadedNames().last())
        said.last().onAction()
        assertEquals("2.mp3" to 50_000L, out.loads.last().let { File(it.first).name to it.second })
        out.opened(200_000)
        val n = out.loads.size
        playback.remove(0); said.last().onAction()
        assertEquals("不重新加载", n, out.loads.size)
        assertEquals(listOf("1.mp3", "2.mp3", "3.mp3") to "2.mp3", playback.ui.value.queue.let { q -> q.items.map { it.file.name } to q.current!!.file.name })
    }
}
