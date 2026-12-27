package app.remoteplayer.desktop.storage

import app.remoteplayer.i18n.Lang
import app.remoteplayer.data.History
import app.remoteplayer.data.HistoryFile
import app.remoteplayer.data.HistoryScope
import app.remoteplayer.data.HistoryStorage
import app.remoteplayer.data.HistoryStore
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateHost
import app.remoteplayer.data.PrivateStore
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.RecordRules
import app.remoteplayer.data.Root
import app.remoteplayer.data.SortOrder
import app.remoteplayer.desktop.net.isExternal
import app.remoteplayer.desktop.util.Log
import app.remoteplayer.novel.NovelLook
import app.remoteplayer.novel.NovelStore
import app.remoteplayer.novel.NovelStyle
import app.remoteplayer.novel.TextRule
import app.remoteplayer.playback.SavedItem
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.Repeat
import app.remoteplayer.util.Format
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.SafeFile
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
data class Recent(val root: String, val path: String, val name: String, val at: Long, val title: String = "") {
    val type: MediaType get() = MediaExts.typeOf(name) ?: MediaType.VIDEO
    val rootRef: Root get() = Root.of(root, title)

    /** 换成列表里的样子：歌记所在的文件夹，视频记文件本身（和手机一样） */
    fun toEntry(): RecentEntry = if (type != MediaType.AUDIO) RecentEntry(root, path, name, at, type)
    else Format.parentOf(path).let { RecentEntry(root, it, Format.nameOf(it).ifEmpty { rootRef.title }, at, type) }

    /** 首页用：不在库里的歌没有文件夹可以浏览，记歌本身 */
    fun onHome(): RecentEntry = if (rootRef.isExternal) RecentEntry(root, path, name, at, type) else toEntry()
}

@Serializable
data class DeskLyricsPrefs(
    val enabled: Boolean = false,
    /** 锁定 = 鼠标穿透。默认锁定，只在调整位置时临时解锁 */
    val locked: Boolean = true,
    val x: Int = -1,
    val y: Int = -1,
    val width: Int = 900,
    val presetId: String = "classic",
    val sizeSp: Int = 30,
    val twoLines: Boolean = true,
    /** 别的程序全屏时（玩游戏、看视频）自动隐藏 */
    val hideOnFullscreen: Boolean = true,
    /** 音乐暂停时隐藏 */
    val hideWhenPaused: Boolean = true,
    /** 数据版本：0.7.5 及以前默认不锁定，会挡住鼠标点击；升级后改为锁定一次 */
    val v: Int = 0,
) {
    val placed: Boolean get() = x != -1 || y != -1
}

@Serializable
data class DesktopData(
    /** 数据格式版本（0.8 起为 1）。以后改格式时据此转换 */
    val format: Int = 1,
    /** 看过什么、看到哪、收藏。存盘时和下面这些平放在一层，见 [DesktopFile] */
    val history: History = History(),
    val recents: List<Recent> = emptyList(),
    val volume: Int = 80,
    /** 听歌的播放方式；视频的另外记 */
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.ALL,
    val videoShuffle: Boolean = false,
    val videoRepeat: Repeat = Repeat.OFF,
    /** 离开视频画面后继续播放声音 */
    val videoBackground: Boolean = false,
    val desk: DeskLyricsPrefs = DeskLyricsPrefs(),
    val window: WindowPrefs = WindowPrefs(),
    /** 已经提示过“收到后台后从托盘图标找回” */
    val backgroundHintShown: Boolean = false,
    /** 已经提示过看漫画时滚轮是翻页 */
    val wheelHintShown: Boolean = false,
    /** 点窗口的 X：0 = 每次询问，1 = 收到后台，2 = 退出 */
    val closeAction: Int = 0,
    /** 全局快捷键：动作 -> 组合键（空字符串表示不用） */
    val hotkeys: Map<String, String> = emptyMap(),
    /** 每个库的排序方式；没设过的用 [sort] */
    val sorts: Map<String, SortOrder> = emptyMap(),
    val sort: SortOrder = SortOrder(),
    /** 上次的播放队列停在哪里（队列本身在 queue.json）：播放顺序里的第几个、放到哪里 */
    val queuePos: Int = 0,
    val queuePosMs: Long = 0,
    val queueDurMs: Long = 0,
    val queueFolder: String = "",
    /** 静音前的音量 */
    val lastVolume: Int = 60,
    val subScale: Float = 1f,
    /** 字幕位置：100 = 最底部，越小越靠上 */
    val subPos: Int = 100,
    /** 「打开方式」登记时的类型版本，见 Shell.OPEN_WITH_VERSION */
    val openWith: Int = 0,
    /** 设置里的「记录最近看过和进度」（也管同步给手机）、「记录最近听过」关掉了：对所有库生效 */
    val noVideoHistory: Boolean = false,
    val noMusicHistory: Boolean = false,
    /** 界面语言，见 Lang.choices。空的只在 0.28 以前存的数据里有，读的时候当作中文 */
    val language: String = "",
    /** 主题（ThemeChoice 的名字）、减少动画 */
    val themeMode: String = "DARK",
    val reduceMotion: Boolean = false,
    /** 看小说：排版、外观、对所有书生效的文本替换 */
    val novelStyle: NovelStyle = DESK_NOVEL_STYLE,
    val novelLook: NovelLook = NovelLook(),
    val novelRules: List<TextRule> = emptyList(),
    /** 一次显示几页：0 = 看窗口有多宽 */
    val novelPages: Int = 0,
) {
    fun sortOf(root: Root): SortOrder = sorts[root.key] ?: sort
}

/** desktop.json。进度的三项一直用自己的名字，存的时候照旧，换回旧版也能读 */
internal object DesktopFile : HistoryFile<DesktopData>(DesktopData.serializer()) {
    private val names = mapOf("positionMs" to "posMs", "durationMs" to "durMs", "updated" to "at")
    override fun field(name: String, value: JsonElement): JsonElement =
        if (name != "positions" && name != "listening") value
        else JsonObject(value.jsonObject.mapValues { (_, p) -> JsonObject(p.jsonObject.mapKeys { (k, _) -> names[k] ?: k }) })
}

/** 电脑屏幕离得远、窗口宽，页边留得比手机多 */
val DESK_NOVEL_STYLE = NovelStyle(marginHorizontalDp = 48, marginVerticalDp = 20)

typealias SavedQueue = PlayQueue<SavedItem>

/** 主窗口上次的位置和大小。副屏在主屏左边或上面时坐标是负的，所以只有 (-1, -1) 表示没记过 */
@Serializable
data class WindowPrefs(val x: Int = -1, val y: Int = -1, val width: Int = 1280, val height: Int = 820, val maximized: Boolean = false) {
    val placed: Boolean get() = x != -1 || y != -1
}

/** 电脑播放器自己的数据：%APPDATA%\RemotePlayer\desktop.json。键格式与手机一致（root:path）。[dir] 测试时可换成临时目录 */
@OptIn(FlowPreview::class)
class DesktopStore(private val dir: File = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "RemotePlayer")) {
    /** 这台电脑上的私密库。里面的东西不留记录 */
    val privacy = Privacy(File(dir, "privacy.json"))
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true; coerceInputValues = true }
    private val file = File(dir, "desktop.json")
    private val _data = MutableStateFlow(load())
    val data: StateFlow<DesktopData> = _data.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        _data.drop(1).debounce(800).onEach { save(it) }.launchIn(scope)
    }

    /** 能不能记。不经过媒体库直接打开的文件，视频照记，看图不记 */
    val rules: RecordRules = RecordRules({ privacy.now }, ::records, remembersReading = { !it.isExternal })

    /** 每本书看到哪、书签和单独的设置。私密库文件夹里、却不是从库里打开的书不留记录，免得书名出现在首页 */
    val novels = NovelStore(File(dir, "novels.json"), File(System.getProperty("java.io.tmpdir"))) { root, path ->
        rules.keepsProgress(root, path) && !(root.isExternal && privacy.isPrivateItem(root, path))
    }

    /** 私密库专页的最近看过和书架 */
    val shelf = PrivateStore(File(dir, "private.json"))

    /** 看过什么、看到哪、收藏，以及怎么清除。进度每 5 秒整份写一次，条数少些 */
    val records = HistoryStore(Storage(), rules, novels, shelf, maxPositions = 500)

    init { records.movePrivateOut() }

    private val queueFile get() = File(dir, "queue.json")
    private val queueFormat get() = PlayQueue.serializer(SavedItem.serializer())

    private fun load(): DesktopData = runCatching {
        // 读不出来（被写坏）时退回上一份备份；坏的那份另存留底，免得下次保存把它覆盖
        // 0.7 及以前的旧格式（2026 年中之前）不再转换：认得的项照读，其余用默认值
        SafeFile.read(file, { json.decodeFromString(DesktopFile, it) }) { f, e ->
            Log.i("播放器数据读不出来，改用备份（${e.javaClass.simpleName}）") // 解析错误的说明里会带上文件内容，不写进日志
            // 复制而不是改名：正式文件没了的话，这次没存过就被强行关掉，下次启动会当成从没有过数据
            runCatching { f.copyTo(File(f.path + BROKEN + System.currentTimeMillis())) }
        }?.let { if (it.language.isEmpty()) it.copy(language = Lang.CHINESE) else it } ?: error("没有数据文件") // 不翻：内部错误，只进日志
    }.getOrElse { Log.i("没有读到播放器数据（${it.javaClass.simpleName}）"); DesktopData(language = Lang.AUTO) }
        .let { if (it.desk.v < 1) it.copy(desk = it.desk.copy(locked = true, v = 1)) else it }

    fun loadQueue(): SavedQueue? = SafeFile.read(queueFile, { json.decodeFromString(queueFormat, it) })
        ?.takeIf { q -> q.order.sorted() == q.items.indices.toList() }

    /** 队列的写入和删除一个一个来：同时跑的话，旧的可能盖掉新的，或者清除记录后又被写回来 */
    private val queueIo = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var queueJob: Job? = null

    fun saveQueue(q: SavedQueue) {
        queueJob = scope.launch(queueIo) { runCatching { SafeFile.write(queueFile, Json.encodeToString(queueFormat, q)) } }
    }

    private fun save(d: DesktopData) = runCatching { SafeFile.write(file, json.encodeToString(DesktopFile, d)) }
        .onFailure { Log.i("保存播放器数据失败：${it.message}") }

    /** 退出前把还没写的都写完 */
    fun flush() {
        save(_data.value); novels.flush(); shelf.flush()
        runBlocking { queueJob?.join() }
    }

    /** 记录和别的数据存在同一个文件里 */
    private inner class Storage : HistoryStorage {
        override val history: History get() = _data.value.history
        override fun edit(slow: Boolean, f: (History) -> History) = update { it.copy(history = f(it.history)) }
        override fun dropRecents(music: Boolean, scope: HistoryScope) =
            update { d -> d.copy(recents = d.recents.filterNot { (it.type == MediaType.AUDIO) == music && scope.covers(it.root, it.path) }) }
        override fun takeRecents(which: (root: String, path: String) -> Boolean): List<RecentEntry> {
            val mine = _data.value.recents.filter { which(it.root, it.path) }
            if (mine.isNotEmpty()) update { d -> d.copy(recents = d.recents - mine.toSet()) }
            return mine.map { it.toEntry() }
        }
        override fun dropQueue() {
            update { it.copy(queuePos = 0, queuePosMs = 0, queueDurMs = 0, queueFolder = "") }
            // 备份也要删，否则下次启动会从 .bak 恢复出来
            queueJob = scope.launch(queueIo) { runCatching { SafeFile.delete(queueFile) } }
        }
        /** 清除记录时：以前读不出来、留底的那几份里可能还有被清掉的内容，一起删 */
        override fun dropBroken() {
            dir.listFiles { f -> f.name.startsWith(file.name + BROKEN) }?.forEach { it.delete() }
        }
        override fun forget(rootKey: String) = update { it.copy(sorts = it.sorts - rootKey) }
    }

    val history: History get() = _data.value.history
    fun update(f: (DesktopData) -> DesktopData) = _data.update(f)

    fun key(root: Root, path: String) = root.itemKey(path)

    fun addRecent(root: Root, path: String, name: String) = update { d ->
        if (!rules.keepsRecent(root, path, music = MediaExts.typeOf(name) == MediaType.AUDIO)) return@update d
        val list = listOf(Recent(root.key, path, name, System.currentTimeMillis(), root.title)) +
            d.recents.filterNot { it.root == root.key && it.path == path }
        // 视频和歌曲各留 30 条，互不挤掉
        d.copy(recents = list.groupBy { it.type }.flatMap { it.value.take(30) }.sortedByDescending { it.at })
    }.also { if (privacy.isPrivate(root.key)) records.movePrivateOut() }

    /** 设置里没有关掉这一类的记录 */
    private fun records(music: Boolean): Boolean = !(if (music) _data.value.noMusicHistory else _data.value.noVideoHistory)

    fun removeRecent(key: String) = update { d -> d.copy(recents = d.recents.filterNot { it.onHome().key == key }) }

    /** 清空首页「最近」：[keep] 是还在「继续」里的，留着 */
    fun clearRecents(keep: Set<String>) = update { d -> d.copy(recents = d.recents.filter { it.onHome().key in keep }) }

    fun setSort(root: Root, s: SortOrder) = update { it.copy(sorts = it.sorts + (root.key to s)) }

    private companion object {
        const val BROKEN = ".broken-"
    }
}

/** 私密设置变了以后，电脑上要处理的记录和队列。图片只在内存里，锁上时清 */
class DesktopPrivateHost(
    private val queue: () -> Unit, private val dropFromQueue: (id: String) -> Unit, private val stopRecordingPlayback: (id: String) -> Unit,
) : PrivateHost {
    override fun stopRecording(id: String) = stopRecordingPlayback(id)
    override fun saveQueue(private: Boolean) { if (private) queue() }
    override fun leave(id: String) = dropFromQueue(id)
}
