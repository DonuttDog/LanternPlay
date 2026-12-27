package app.remoteplayer.storage

import android.content.Context
import app.remoteplayer.data.History
import app.remoteplayer.data.HistoryFile
import app.remoteplayer.data.HistoryScope
import app.remoteplayer.data.HistoryStorage
import app.remoteplayer.data.HistoryStore
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.PrivateStore
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.Records
import app.remoteplayer.data.RecordRules
import app.remoteplayer.data.Root
import app.remoteplayer.data.SortOrder
import app.remoteplayer.novel.NovelStore
import app.remoteplayer.playback.SavedItem
import app.remoteplayer.playback.MIXED_QUEUE
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.util.Format
import app.remoteplayer.util.ReadMode
import app.remoteplayer.util.Reader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** 最近播放：视频记单个文件，听歌记那个文件夹（[folder] = true），[song] 是里面最后放的那首 */
@Serializable
data class RecentItem(val root: String, val path: String, val name: String, val time: Long, val folder: Boolean = false, val song: String = "") {
    val rootRef: Root get() = Root.of(root)

    /** 私密库的（视频，或听歌的文件夹）记到私密页时的样子 */
    fun toEntry() = RecentEntry(root, path, name, time, if (folder) MediaType.AUDIO else MediaType.VIDEO)
}

@Serializable
data class StoreData(
    /** 看过什么、看到哪、收藏。存盘时和下面这些平放在一层，见 [StoreFile] */
    val history: History = History(),
    val recents: List<RecentItem> = emptyList(),
    val lyricOffsets: Map<String, Long> = emptyMap(),
    val subOffsets: Map<String, Long> = emptyMap(),
    /** 每个库的排序方式；没改过的不记 */
    val sorts: Map<String, SortOrder> = emptyMap(),
    // 上次的队列放到哪里（队列本身在 queue.json）
    val queueFolder: String = "",
    val queuePos: Int = 0,
    val queuePosMs: Long = 0,
    val queueDurMs: Long = 0,
    /** 每个文件夹的阅读方式（[ReadMode] 的名字），以及同级文件夹的默认（键见 Reader.childrenKey） */
    val readModes: Map<String, String> = emptyMap(),
)

internal object StoreFile : HistoryFile<StoreData>(StoreData.serializer())

/** 写入偏移：0 表示删除这一项（纯函数，便于测试） */
fun withOffset(m: Map<String, Long>, key: String, ms: Long): Map<String, Long> =
    if (ms == 0L) m - key else m + (key to ms)

/** 播放条上那一项放到哪里了：每 5 秒变一次，单独存一个小文件，不用每次重写整个 store.json */
@Serializable
data class QueueSpot(val posMs: Long = 0, val durMs: Long = 0)

/**
 * 本地小数据：播放位置、最近播放、收藏、歌词偏移、排序、播放队列。
 * 一般的改动 1 秒内落盘；播放中每 5 秒的进度最多 15 秒写一次（暂停、换集、退出播放时 1 秒内写）。
 */
class LocalStore(
    dir: File, temp: File,
    /** 现在哪些库是私密的、放开了什么 */
    privacy: () -> PrivateState,
    /** 「记录最近听过」（true）、「记录最近看过和进度」（false）这两个总开关开着没有 */
    switch: (music: Boolean) -> Boolean,
) {
    constructor(context: Context, privacy: () -> PrivateState, switch: (music: Boolean) -> Boolean) : this(context.filesDir, context.cacheDir, privacy, switch)

    /** 能不能记。从别的 App 打开的文件，下次打开时路径就变了：什么都不记 */
    val rules = RecordRules(privacy, switch, remembers = { !External.isExternal(it.key) }, shared = { !it.isLocal })
    /** 每本小说看到哪、书签和单独的设置 */
    val novels = NovelStore(File(dir, "novels.json"), temp, rules::keepsProgress)
    /** 私密页的最近看过和书架 */
    val shelf = PrivateStore(File(dir, "private.json"))

    private val file = File(dir, STORE)
    private val queueFile = File(dir, QUEUE)
    private val spotFile = File(dir, SPOT)
    /** 看过什么、看到哪、收藏，以及怎么清除 */
    val records = HistoryStore(Storage(), rules, novels, shelf, openedAs = file.lastModified())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var saveJob: Job? = null
    /** 已安排的那次写盘的时间；开始写了就是 MAX，之后的改动另排一次 */
    private var saveDue = Long.MAX_VALUE
    private val saveLock = Any()
    private var queueJob: Job? = null
    private var spotJob: Job? = null

    private val _data = MutableStateFlow(Records.load(file) { json.decodeFromString(StoreFile, it) } ?: StoreData())
    val data: StateFlow<StoreData> = _data.asStateFlow()

    private val _spot = MutableStateFlow(
        runCatching { json.decodeFromString<QueueSpot>(spotFile.readText()) }.getOrNull()
            ?: QueueSpot(_data.value.queuePosMs, _data.value.queueDurMs), // 0.13.1 及以前存在 store.json 里
    )
    val queueSpot: StateFlow<QueueSpot> = _spot.asStateFlow()

    /** 改数据，并在 [delayMs] 内写盘。已经安排了更早的写盘时不再另排：那次会把这次的改动一起写进去 */
    private fun change(delayMs: Long = 1000, f: (StoreData) -> StoreData) {
        _data.update(f)
        val due = System.currentTimeMillis() + delayMs
        synchronized(saveLock) {
            if (saveDue <= due) return
            saveJob?.cancel()
            saveDue = due
            saveJob = scope.launch {
                delay(delayMs)
                synchronized(saveLock) { saveDue = Long.MAX_VALUE }
                Records.save(file, json.encodeToString(StoreFile, _data.value))
            }
        }
    }

    /** 马上存盘，存完才返回。排在正在写的后面，不会被它用旧的盖掉 */
    fun flush() {
        runBlocking { scope.launch { Records.save(file, json.encodeToString(StoreFile, _data.value)) }.join() }
        novels.flush(); shelf.flush()
    }

    /** 记录和别的数据存在同一个文件里 */
    private inner class Storage : HistoryStorage {
        override val history: History get() = _data.value.history
        override fun edit(slow: Boolean, f: (History) -> History) = change(if (slow) 15_000 else 1000) { it.copy(history = f(it.history)) }
        override fun dropRecents(music: Boolean, scope: HistoryScope) = change { d -> d.copy(recents = d.recents.filterNot { it.folder == music && scope.covers(it.root, it.path) }) }
        override fun takeRecents(which: (root: String, path: String) -> Boolean): List<RecentEntry> {
            val out = _data.value.recents.filter { which(it.root, it.path) }
            if (out.isNotEmpty()) change { d -> d.copy(recents = d.recents.filterNot { which(it.root, it.path) }) }
            return out.map { it.toEntry() }
        }
        override fun dropQueue() = saveQueue(PlayQueue(), "")
        override fun dropBroken() = Records.dropBroken(file)
        override fun forget(rootKey: String) {
            fun <V> Map<String, V>.others() = filterKeys { !it.startsWith("$rootKey:") }
            change { d -> d.copy(sorts = d.sorts - rootKey, readModes = d.readModes.others(), lyricOffsets = d.lyricOffsets.others(), subOffsets = d.subOffsets.others()) }
        }
    }

    val history: History get() = _data.value.history

    // ---- 最近播放 ----
    /** [folder] = true：听歌，记文件夹 */
    fun addRecent(root: Root, path: String, name: String, folder: Boolean) {
        if (!rules.keepsRecent(root, path, music = folder)) return
        if (rules.isPrivate(root.key, path)) return shelf.adopt(listOf(RecentItem(root.key, path, name, System.currentTimeMillis(), folder).toEntry()))
        change { d ->
            val rest = d.recents.filterNot { it.root == root.key && it.path == path && it.folder == folder }
            d.copy(recents = (listOf(RecentItem(root.key, path, name, System.currentTimeMillis(), folder)) + rest).take(60))
        }
    }

    /** 听到 [path] 这首了：记在它所在文件夹那条上，从首页接着听时从这首开始。不改时间和顺序 */
    fun heard(root: Root, path: String) {
        fun mine(r: RecentItem) = r.folder && r.root == root.key && r.path == Format.parentOf(path)
        if (_data.value.recents.any { mine(it) && it.song != path }) change { d -> d.copy(recents = d.recents.map { if (mine(it)) it.copy(song = path) else it }) }
    }

    fun removeRecent(key: String) = change { d -> d.copy(recents = d.recents.filterNot { "${it.root}:${it.path}" == key }) }

    /** 清空首页「最近」（不含私密库的）：[keep] 是还在「继续」里的，留着 */
    fun clearRecents(keep: Set<String>) {
        Records.dropBroken(file)
        change { d -> d.copy(recents = d.recents.filter { "${it.root}:${it.path}" in keep }) }
    }

    // ---- 阅读方式 ----
    fun readMode(root: Root, folder: String): ReadMode =
        Reader.modeOf(_data.value.readModes, root.itemKey(folder), root.itemKey(Format.parentOf(folder)))

    /** 同时设成同级文件夹的默认（一部漫画的各话通常放在同一个文件夹下） */
    fun setReadMode(root: Root, folder: String, m: ReadMode) {
        if (!rules.keepsProgress(root, folder)) return
        val parent = Reader.childrenKey(root.itemKey(Format.parentOf(folder)))
        change { d -> d.copy(readModes = d.readModes + (root.itemKey(folder) to m.name) + (parent to m.name)) }
    }

    // ---- 排序（每个库各记一份） ----
    fun sortOf(root: Root): SortOrder = _data.value.sorts[root.key] ?: SortOrder()
    fun setSort(root: Root, s: SortOrder) = change { d -> d.copy(sorts = if (s == SortOrder()) d.sorts - root.key else d.sorts + (root.key to s)) }

    // ---- 歌词偏移（毫秒，正数表示歌词提前）、字幕延迟（正数表示推后出现）。键是 Root.itemKey ----
    fun lyricOffset(key: String): Long = _data.value.lyricOffsets[key] ?: 0L
    fun setLyricOffset(key: String, ms: Long) = change { d -> d.copy(lyricOffsets = withOffset(d.lyricOffsets, key, ms)) }
    fun subOffset(key: String): Long = _data.value.subOffsets[key] ?: 0L
    fun setSubOffset(key: String, ms: Long) = change { d -> d.copy(subOffsets = withOffset(d.subOffsets, key, ms)) }

    // ---- 播放队列 ----
    /** 存下队列；不能留记录的库里的文件会去掉，去掉过的也不留文件夹名：可能就是它们那个文件夹的 */
    fun saveQueue(q: PlayQueue<SavedItem>, folder: String) {
        val keep = q.filter { rules.queueable(it.root, it.file.path) }
        change { it.copy(queueFolder = if (keep.isEmpty) "" else if (keep.size < q.size) MIXED_QUEUE else folder, queuePos = keep.pos) }
        queueJob?.cancel()
        queueJob = scope.launch {
            delay(500)
            if (keep.isEmpty) Records.delete(queueFile) else Records.save(queueFile, json.encodeToString(PlayQueue.serializer(SavedItem.serializer()), keep))
        }
    }

    fun saveQueuePosition(posMs: Long, durMs: Long) {
        val s = QueueSpot(posMs, durMs)
        if (_spot.value == s) return
        _spot.value = s
        if (_data.value.queuePosMs != 0L || _data.value.queueDurMs != 0L) change { it.copy(queuePosMs = 0, queueDurMs = 0) } // 旧位置挪走了
        spotJob?.cancel()
        spotJob = scope.launch {
            delay(1000)
            write(spotFile, json.encodeToString(QueueSpot.serializer(), _spot.value))
        }
    }

    fun loadQueue(): PlayQueue<SavedItem>? = runCatching {
        val q = Records.load(queueFile) { json.decodeFromString(PlayQueue.serializer(SavedItem.serializer()), it) } ?: return@runCatching null
        q.copy(pos = _data.value.queuePos.coerceIn(q.order.indices))
    }.getOrNull()?.takeIf { q -> !q.isEmpty && q.order.size == q.size && q.items.all { rules.queueable(it.root, it.file.path) } }

    companion object {
        internal const val STORE = "store.json"
        internal const val QUEUE = "queue.json"
        internal const val SPOT = "queue-spot.json"
        internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }

        /** 简单的替换写法，给坏了也不要紧、又写得很勤的小文件用（队列放到哪里，每 5 秒一次）；其余的用 [Records] */
        private fun write(f: File, text: String) {
            val tmp = File(f.path + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(f)
        }
    }
}
