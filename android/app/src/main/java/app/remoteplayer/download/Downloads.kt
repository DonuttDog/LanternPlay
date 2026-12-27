package app.remoteplayer.download

import app.remoteplayer.i18n.*
import app.remoteplayer.util.SaidException
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import app.remoteplayer.net.Api
import app.remoteplayer.net.ApiException
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Listing
import app.remoteplayer.net.OfflineException
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Records
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.storage.Settings
import app.remoteplayer.util.Errors
import dev.icerock.moko.resources.StringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** 下载的整体状态（通知和「已下载」页顶部用） */
/** 有活但停着的原因 */
enum class DlWait(private val textText: StringResource) {
    NO_NETWORK(MR.strings.no_network), WIFI(MR.strings.waiting_for_wi_fi), OFFLINE(MR.strings.cant_connect_to_the_pc), NO_SPACE(MR.strings.not_enough_space_on_this_phone);

    val text get() = tr(textText)
}

data class DlStatus(
    /** 还没下完的（排队 + 正在下） */
    val pending: Int = 0,
    /** 这一轮要下的总字节、已下的字节 */
    val total: Long = 0,
    val done: Long = 0,
    /** 每秒字节 */
    val speed: Long = 0,
    /** 有活但停着的原因；null 表示正在下或者没活 */
    val waiting: DlWait? = null,
    /** 正在下的。可能是私密库的，要露名字的地方（通知）现问 */
    val file: DlItem? = null,
) {
    val running: Boolean get() = pending > 0 && waiting == null
}

/**
 * 下载到手机：把电脑库里的文件（连同字幕、歌词、缩略图、封面）存到 App 私有目录，离线也能看。
 * 下载在 App 级的协程里跑；[onActive] 由 App 设置，用来拉起前台服务保活、显示通知。
 */
class Downloads(private val context: Context, private val api: Api, private val settings: Settings) {
    val dir = File(context.noBackupFilesDir, "downloads")
    /** 下载索引：和文件一样放在不备份的目录（里面有文件名，换机恢复后文件也不在了） */
    private val indexFile = File(context.noBackupFilesDir, "downloads.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val parts = PartFetch(api.client)

    /** 索引读出来了（没有索引、读不出来时为 false，这时不能清理下载目录） */
    private var indexRead = false
    private val _items = MutableStateFlow(load())
    /** 键是 [Offline.key] */
    val items: StateFlow<Map<String, DlItem>> = _items.asStateFlow()

    /** 正在下载的文件的实时字节数 */
    private val _live = MutableStateFlow<Map<String, Long>>(emptyMap())
    val live: StateFlow<Map<String, Long>> = _live.asStateFlow()

    private val _status = MutableStateFlow(DlStatus())
    val status: StateFlow<DlStatus> = _status.asStateFlow()

    /** 字幕、歌词：库:电脑上的路径 → 手机上的文件 */
    @Volatile private var sideIndex: Map<String, File> = emptyMap()

    /** 有活要干时调用（拉起前台服务）；由 App 设置 */
    var onActive: () -> Unit = {}
    /** 用户手动删了下载（追剧据此不再下这几集）；由 App 设置 */
    var onUserRemoved: (Collection<DlItem>) -> Unit = {}
    /** 用户撤销了删除，或者自己又点了下载：追剧照常下这几集；由 App 设置。参数是库和路径 */
    var onUserWanted: (String, Collection<String>) -> Unit = { _, _ -> }

    /**
     * 用户在移动网络下选了「现在就用流量下载」：自己点的下完前不再等 Wi-Fi。
     * 存下来：App 被系统关掉、作业再拉起来时还算数。
     */
    var allowMetered: Boolean
        get() = settings.downloadMeteredNow.value
        set(v) { if (settings.downloadMeteredNow.value != v) settings.downloadMeteredNow.set(v) }

    private val pick = Mutex()
    private val running = ConcurrentHashMap<String, Job>()
    private var runner: Job? = null
    /** 跑着的时候又有人叫：这一轮完了再跑一轮，免得刚好在收尾时加入的没人下 */
    private var again = false
    private var saveJob: Job? = null
    /** 这一轮（从没活到有活算起）已经下完的字节，按电脑上的大小算 */
    @Volatile private var roundDone = 0L

    init {
        rebuildSideIndex()
        if (indexRead) scope.launch { sweep() }
        // 连上电脑（换网、电脑开机）后接着下
        scope.launch { api.connection.link.collect { if (it != null && hasPending()) kick(force = true) } }
        // 速度和进度每秒更新一次
        scope.launch {
            var last = 0L
            while (true) {
                delay(1000)
                val live = _live.value
                val active = _items.value.values.filter { it.active }
                val now = roundDone + active.sumOf { live[it.key] ?: it.done }
                _status.update { s ->
                    if (active.isEmpty()) DlStatus(waiting = null)
                    else s.copy(pending = active.size, total = roundDone + active.sumOf { it.size }, done = now, speed = if (s.waiting == null) (now - last).coerceAtLeast(0) else 0)
                }
                last = now
            }
        }
        if (hasPending()) scope.launch { delay(3000); kick() }
    }

    // ---------- 查询 ----------

    fun of(root: Root, path: String): DlItem? = _items.value[Offline.key(root.key, path)]

    /** 下载完的文件；没有或者被删了返回 null */
    fun fileOf(root: Root, path: String): File? = of(root, path)?.takeIf { it.complete }?.let { File(dir(it.root), it.file) }?.takeIf { it.exists() }

    fun artOf(root: Root, path: String): File? = of(root, path)?.takeIf { it.complete }?.art?.let { File(dir(root.key), it) }?.takeIf { it.exists() }

    fun sidecarOf(root: Root, path: String): File? = sideIndex[Offline.key(root.key, path)]?.takeIf { it.exists() }

    fun listing(root: Root, path: String): Listing? = Offline.listing(_items.value.values, root.key, path)

    fun search(root: Root, q: String, under: String): SearchResult = Offline.search(_items.value.values, root.key, q, under)

    fun under(root: Root, path: String): List<FileEntry> = Offline.filesUnder(_items.value.values, root.key, path)

    fun hasAny(root: Root): Boolean = _items.value.values.any { it.root == root.key && it.complete }

    /** 这个库还有下载，包括没下完的、刚删还能撤销的 */
    fun keeps(root: String): Boolean = (_items.value.values + dying.values).any { it.root == root }

    /** 手机上下载占用的空间 */
    fun usedBytes(): Long = _items.value.values.sumOf { if (it.complete) it.stored.takeIf { s -> s > 0 } ?: it.size else it.done }

    fun freeBytes(): Long = free() ?: 0L
    /** 读不到时为 null（这时不拦着下载） */
    private fun free(): Long? = runCatching { dir.mkdirs(); StatFs(dir.path).availableBytes }.getOrNull()

    /** 现在不能下的原因（没网、等 Wi-Fi）；能下返回 null */
    fun networkBlock(): DlWait? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return DlWait.NO_NETWORK
        if (settings.downloadWifiOnly.value && !allowMetered && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return DlWait.WIFI
        return null
    }

    /** 只是因为这次点了「用流量下载」才在下：追剧自动下的不跟着用流量 */
    fun meteredByOverride(): Boolean {
        if (!settings.downloadWifiOnly.value || !allowMetered) return false
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    // ---------- 加入、暂停、删除 ----------

    /**
     * 把文件加入下载。已经下完且电脑上没变的跳过；电脑上变了的重新下。
     * [auto]：追剧自动下的（看过去以后自动删）。返回新加入的个数。
     */
    fun enqueue(root: Root, files: List<FileEntry>, auto: Boolean = false): Int {
        val now = System.currentTimeMillis()
        var added = 0
        // 电脑上变了、要重新下的：先删掉旧文件再排队（排上以后可能马上就开始下）。没下完的留着，能接着下
        for (f in files) _items.value[Offline.key(root.key, f.path)]?.takeIf { it.outdatedBy(f) }?.let(::deleteFiles)
        change { m ->
            // update 可能重试：每次从头算
            added = 0
            val out = m.toMutableMap()
            for ((i, f) in files.withIndex()) {
                val k = Offline.key(root.key, f.path)
                val old = out[k]
                if (old != null && (old.active || old.complete && !old.outdatedBy(f))) {
                    if (!auto && old.auto) out[k] = old.copy(auto = false) // 自己又点了下载：以后不自动删
                    continue
                }
                val ext = if (Offline.needsConvert(f)) ".jpg" else app.remoteplayer.util.MediaExts.ext(f.path)
                out[k] = DlItem(
                    root.key, root.title, f.path, f.name, f.type, f.size, f.mtime, f.lyrics, f.subs,
                    file = Offline.localName(f.path, ext), added = now + i, // 同一批里保持原来的顺序
                    pcAdded = f.added,
                    auto = auto && old?.auto != false, // 自己点过下载的，重新下也还是自己的
                )
                added++
            }
            out
        }
        if (added > 0) {
            if (_items.value.values.count { it.active } == added) roundDone = 0 // 之前没有在下的：重新算这一轮
            kick(force = true)
        }
        if (!auto) onUserWanted(root.key, files.map { it.path })
        return added
    }

    fun pause(keys: Collection<String>) {
        // 先改状态再停：worker 登记好 [running] 之后会再看一眼状态，两边总有一边能停下它
        change { m -> m.mapValues { (k, v) -> if (k in keys && v.active) v.copy(state = DlState.PAUSED, done = partLength(v)) else v } }
        keys.forEach { running.remove(it)?.cancel() }
    }

    fun resume(keys: Collection<String>) {
        change { m -> m.mapValues { (k, v) -> if (k in keys && (v.state == DlState.PAUSED || v.state == DlState.FAILED)) v.copy(state = DlState.QUEUED, error = null) else v } }
        kick(force = true)
    }

    fun pauseAll() = pause(_items.value.values.filter { it.active }.map { it.key })
    fun resumeAll() = resume(_items.value.keys)

    /** 删掉下载（正在下的先停下）。[byUser] = false：追剧看过去了自动删的 */
    fun remove(keys: Collection<String>, byUser: Boolean = true) {
        val gone = _items.value.filterKeys { it in keys }.values
        change { m -> m - keys.toSet() }
        val jobs = keys.mapNotNull { running.remove(it) }
        jobs.forEach { it.cancel() }
        scope.launch {
            jobs.joinAll() // 等真的停下再删，不然它还会写出新文件，留在手机上没人管
            gone.forEach { if (it.key !in _items.value) deleteFiles(it) } // 刚删又重新加入的不动
        }
        if (byUser) onUserRemoved(gone)
    }

    /**
     * 删一个下载，过几秒才真的删文件；返回的是「撤销」。这几秒里它已经不在列表里。
     * App 在这期间被关掉也没关系：索引里已经没有它，下次打开时 [sweep] 会清理
     */
    fun removeWithUndo(key: String): () -> Unit {
        val item = _items.value[key] ?: return {}
        dying[key] = item
        change { it - key }
        onUserRemoved(listOf(item)) // 马上说，不然这几秒里追剧又会把它下回来
        val decided = java.util.concurrent.atomic.AtomicBoolean()
        scope.launch {
            delay(app.remoteplayer.util.Notice.ACTION_MS + 1000)
            if (!decided.compareAndSet(false, true)) return@launch
            dying.remove(key, item)
            if (key !in _items.value) deleteFiles(item)
        }
        return {
            if (decided.compareAndSet(false, true)) {
                change { m -> if (key in m) m else m + (key to item) }
                dying.remove(key, item)
                rebuildSideIndex() // 这几秒里别的下完了会重排字幕、歌词，那时没有算上它
                onUserWanted(item.root, listOf(item.path))
            }
        }
    }

    /** 删了、还能撤销的：它们的字幕和歌词别的下载删除时也要留着 */
    private val dying = ConcurrentHashMap<String, DlItem>()

    /** 不追这个文件夹了：自动下的变成普通下载，不再自动删 */
    fun keepAuto(root: String, folder: String) {
        change { m -> m.mapValues { (_, v) -> if (v.auto && v.root == root && v.folder == folder) v.copy(auto = false) else v } }
    }

    fun removeAll() = remove(_items.value.keys)

    /**
     * 列出 [path] 这一层（[recursive] 时连同所有子文件夹）要下载的文件。
     * 只列一层时直接用页面上已有的 [here]，不再请求电脑。
     */
    suspend fun collect(root: Root, path: String, recursive: Boolean, here: Listing?): List<FileEntry> {
        val out = mutableListOf<FileEntry>()
        val todo = ArrayDeque(listOf(path))
        while (todo.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val p = todo.removeFirst()
            val l = if (p == path && here != null && !here.offline) here else api.list(root, p)
            // 说明.txt 之类的不一起下载；关掉了「显示小说」的库，小说也不下
            out += if (root.key in settings.novelHiddenRoots.value) l.items.filterNot { it.isBook } else l.items.filterNot { it.isNote }
            if (recursive) l.folders.forEach { todo += it.path }
        }
        return out
    }

    // ---------- 下载 ----------

    private fun hasPending() = _items.value.values.any { it.active }

    /** 下载作业要不要求不计流量的网络（见 DownloadKeeper）：追剧自动下的总是等 Wi-Fi */
    fun needsUnmetered(): Boolean = settings.downloadWifiOnly.value && !(allowMetered && _items.value.values.any { it.active && !it.auto })

    /** 还要下多少字节（给系统估计用） */
    fun remainingBytes(): Long = _items.value.values.filter { it.active }.sumOf { (it.size - it.done).coerceAtLeast(0) }

    /** 还有没下完的、等网络或电脑合适了能接着下（空间不够要用户腾空间，不算） */
    fun retryLater(): Boolean = hasPending() && _status.value.waiting != DlWait.NO_SPACE

    /** 上次因为找不到电脑停下的时间：之后 30 秒内的普通唤醒不再重试，免得一直探测 */
    @Volatile private var offlineAt = 0L

    /** 有活就开始（已经在跑就什么都不做）。[force]：连上电脑、定时重试时不管刚才是不是找不到电脑 */
    fun kick(force: Boolean = false) {
        if (!hasPending()) return
        if (!force && System.currentTimeMillis() - offlineAt < 30_000) return
        synchronized(this) {
            again = true
            if (runner?.isActive == true) return
            runner = scope.launch { while (nextRound()) runRound() }
        }
    }

    /** 还要不要再跑一轮；不要时在同一把锁里放下 [runner]，之后的 [kick] 会新开一个 */
    private fun nextRound(): Boolean = synchronized(this) {
        val go = again && hasPending()
        again = false
        if (!go) runner = null
        go
    }

    private suspend fun runRound() {
        networkBlock()?.let { why -> _status.update { it.copy(waiting = why) }; return }
        // 刚确认过连不上电脑：不拉起前台服务（通知会闪一下）。电脑找到后连接会通知这里接着下
        if (api.connection.knownOffline()) {
            offlineAt = System.currentTimeMillis()
            _status.update { it.copy(waiting = DlWait.OFFLINE) }
            return
        }
        _status.update { it.copy(waiting = null) }
        onActive()
        val workers = List(WORKERS) { scope.launch { worker() } }
        workers.forEach { it.join() }
        if (_items.value.values.none { it.active && !it.auto }) allowMetered = false // 自己点的都下完了
        if (!hasPending()) {
            roundDone = 0
            _status.value = DlStatus()
        }
        // 连不上电脑时不用定时重试：连接在后台会继续找，找到了会通知这里（见 init）
    }

    /** 手机剩余空间不够下 [item]（留 [RESERVE] 余量） */
    private fun lowSpace(item: DlItem) = item.size > 0 && (free() ?: Long.MAX_VALUE) < (item.size - partLength(item)).coerceAtLeast(0) + RESERVE

    private suspend fun worker() {
        while (true) {
            if (networkBlock() != null) { _status.update { it.copy(waiting = networkBlock()) }; return }
            val item = pick.withLock {
                val metered = meteredByOverride()
                // 别的 worker 正在下（状态在这把锁里改成 RUNNING，不会看漏）
                val othersBusy = _items.value.values.any { it.state == DlState.RUNNING }
                val next = _items.value.values.filter { it.state == DlState.QUEUED && !(it.auto && metered) }.minByOrNull { it.added } ?: run {
                    // 剩下的是追剧自动下的；别的 worker 还在下时不报，免得作业以为停了
                    if (metered && hasPending() && !othersBusy) _status.update { it.copy(waiting = DlWait.WIFI) }
                    return
                }
                // 空间不够：都留在队里，等腾出空间后点「继续」（同上，别的还在下时由它下完后再报）
                if (lowSpace(next)) { if (!othersBusy) _status.update { it.copy(waiting = DlWait.NO_SPACE) }; return }
                change { m -> m + (next.key to next.copy(state = DlState.RUNNING)) }
                next
            }
            _status.update { it.copy(file = item, waiting = null) }
            val job = scope.launch(start = CoroutineStart.LAZY) { fetch(item) }
            running[item.key] = job
            if (_items.value[item.key]?.state == DlState.RUNNING) job.join() else job.cancel() // 登记好之前被暂停、删掉了
            running.remove(item.key, job)
            // 连不上电脑：别的也不用试了，等连上再说
            if (_status.value.waiting != null) return
        }
    }

    private suspend fun fetch(item: DlItem) {
        val root = Root.of(item.root, item.rootTitle)
        val folder = dir(item.root).apply { mkdirs() }
        val target = File(folder, item.file)
        val part = File(folder, item.file + ".part")
        var attempt = 0
        /** 电脑上的文件此刻的大小和修改时间：和列表里的不一样（列表旧了、文件换过）时以它为准 */
        var size = item.size
        var mtime = item.mtime
        fun adopt(r: RemoteFile) {
            if (r.size != null) size = r.size
            if (r.mtime != null && r.mtime / 1000 != mtime / 1000) mtime = r.mtime
            if (size != item.size || mtime != item.mtime) change { m -> m[item.key]?.let { m + (item.key to it.copy(size = size, mtime = mtime)) } ?: m }
        }
        while (true) {
            val had = part.length()
            try {
                val f = item.toEntry()
                val live = { n: Long -> _live.update { it + (item.key to n) } }
                if (Offline.needsConvert(f)) parts.get(api.imageUrl(root, item.path, token = false), part, null, onProgress = live)
                else {
                    val url = api.streamUrl(root, item.path, token = false)
                    val got = parts.get(url, part, mtime, ::adopt, live)
                    val want = got.size ?: size.takeIf { it > 0 }
                    if (want != null && part.length() != want) { part.delete(); throw SaidException(CHANGING) }
                    // 和列表里的不一样、或者刚改过：可能还在往里复制，再问一次，没有再变才算下好
                    if (got.fresh || size != item.size) {
                        val now = parts.head(url)
                        if (!now.sameAs(got)) { adopt(now); part.delete(); throw SaidException(CHANGING) }
                    }
                }
                finish(item, root, folder, part, target)
                return
            } catch (e: CancellationException) {
                _live.update { it - item.key }
                throw e
            } catch (e: Exception) {
                _live.update { it - item.key }
                val gone = e is ApiException && e.code in setOf(403, 404)
                /** 排回队里（被暂停、删掉的不动） */
                fun requeue() = change { m -> m[item.key]?.takeIf { it.state == DlState.RUNNING }?.let { m + (item.key to it.copy(state = DlState.QUEUED, done = part.length())) } ?: m }
                // 写满了：不是网络问题，不重试
                if (e.message?.contains("ENOSPC") == true || (free() ?: Long.MAX_VALUE) < 16L * 1024 * 1024) {
                    requeue(); _status.update { it.copy(waiting = DlWait.NO_SPACE) }; return
                }
                // 找不到电脑（请求前已经把各个地址都探测过了）或者没网：排回队里，等连上再下，不算失败
                if (e is OfflineException || networkBlock() != null) {
                    requeue()
                    offlineAt = System.currentTimeMillis()
                    _status.update { it.copy(waiting = networkBlock() ?: DlWait.OFFLINE) }
                    return
                }
                // 下到一半断了（换网、电脑休眠）：重新选路后再试，下一次请求会重新探测
                if (!gone && e !is ApiException) api.connection.invalidate()
                // 这次又下到了一些：路上时断时续，不算在失败次数里，不然大文件断三次就停了（转换的图片每次从头下，照算）
                if (part.length() > had && !Offline.needsConvert(item.toEntry())) attempt = 0
                // 信号差连不稳时多试几次；电脑回了错误、文件在变的照旧三次
                val tries = if (app.remoteplayer.net.Connection.worthRetry(e)) 8 else 3
                if (!gone && ++attempt < tries) { delay((2000L * attempt).coerceAtMost(8_000)); continue }
                val why = if (gone) Offline.GONE else Errors.friendly(e, e.message ?: tr(MR.strings.download_failed))
                change { m -> m[item.key]?.takeIf { it.state == DlState.RUNNING }?.let { m + (item.key to it.copy(state = DlState.FAILED, error = why, done = part.length())) } ?: m }
                return
            }
        }
    }

    /**
     * 下完了：改成正式的名字，再取字幕、歌词、封面。到这一步不再半途停下（暂停、删除的等它做完），
     * 不然文件已经改了名、索引里却还是没下完，又要从头下。
     */
    private suspend fun finish(item: DlItem, root: Root, folder: File, part: File, target: File) = withContext(NonCancellable) {
        target.delete()
        if (!part.renameTo(target)) throw SaidException(tr(MR.strings.couldnt_save))
        val sides = mutableMapOf<String, String>()
        for (p in item.subs + listOfNotNull(item.lyrics)) {
            val name = Offline.localName(p)
            if (runCatching { small(api.fileUrl(root, p), File(folder, name)) }.getOrDefault(false)) sides[p] = name
        }
        val artName = Offline.localName(item.path, ".art")
        val artUrl = when (item.type) {
            MediaType.VIDEO -> api.thumbUrl(root, item.path, token = false)
            MediaType.AUDIO -> api.coverUrl(root, item.path, token = false)
            MediaType.IMAGE, MediaType.BOOK -> null
        }
        val art = artUrl?.let { u -> artName.takeIf { runCatching { small(u, File(folder, artName)) }.getOrDefault(false) } }
        _live.update { it - item.key }
        roundDone += item.size
        change { m ->
            val cur = m[item.key] ?: return@change m // 下载期间被删了
            m + (item.key to cur.copy(state = DlState.DONE, done = target.length(), stored = target.length() + sides.values.sumOf { File(folder, it).length() }, sidecars = sides, art = art, error = null))
        }
        rebuildSideIndex()
    }

    /** 小文件（字幕、歌词、缩略图、封面）：一次读完；没有（404）返回 false */
    private suspend fun small(url: String, to: File): Boolean = withContext(Dispatchers.IO) {
        api.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use false
            val bytes = r.body.bytes()
            if (bytes.isEmpty()) return@use false
            val tmp = File(to.path + ".tmp")
            tmp.writeBytes(bytes)
            to.delete()
            tmp.renameTo(to)
        }
    }

    // ---------- 存取 ----------

    private fun dir(root: String) = File(dir, Offline.dirName(root))

    private fun partLength(it: DlItem) = File(dir(it.root), it.file + ".part").length()

    private fun deleteFiles(it: DlItem) {
        val d = dir(it.root)
        listOfNotNull(it.file, it.file + ".part", it.art).forEach { n -> File(d, n).delete() }
        it.sidecars.values.forEach { n ->
            // 同一个字幕可能被别的视频共用（很少见）：还有人用就留着
            if ((_items.value.values + dying.values).none { o -> o.key != it.key && o.root == it.root && n in o.sidecars.values }) File(d, n).delete()
        }
        rebuildSideIndex()
    }

    /** 清掉下载目录里索引没记着的文件（以前删除时没停干净会留下），只在索引读出来了时做 */
    private fun sweep() {
        val old = System.currentTimeMillis() - SWEEP_AGE_MS
        val left = dir.listFiles { d -> d.isDirectory }.orEmpty().flatMap { d -> d.listFiles { f -> f.isFile && f.lastModified() < old }.orEmpty().toList() }
        val stray = Offline.stray(left.map { it.parentFile!!.name to it.name }, _items.value.values).toSet()
        left.filter { (it.parentFile!!.name to it.name) in stray }.forEach { it.delete() }
        if (stray.isNotEmpty()) android.util.Log.i("RemotePlayer", "清理了 ${stray.size} 个没用的下载文件")
    }

    private fun rebuildSideIndex() {
        val m = HashMap<String, File>()
        for (v in _items.value.values) if (v.complete) for ((p, n) in v.sidecars) m[Offline.key(v.root, p)] = File(dir(v.root), n)
        sideIndex = m
    }

    private val saveSync = Any()
    private val saveLock = Mutex()

    /** 改索引并在 0.8 秒后存盘；存盘一次只写一个（两个下载同时完成时不会互相覆盖） */
    private fun change(f: (Map<String, DlItem>) -> Map<String, DlItem>) {
        _items.update(f)
        synchronized(saveSync) {
            saveJob?.cancel()
            saveJob = scope.launch {
                delay(800)
                saveLock.withLock {
                    Records.save(indexFile, json.encodeToString(ListSerializer(DlItem.serializer()), _items.value.values.toList()))
                }
            }
        }
    }

    private fun load(): Map<String, DlItem> {
        // 0.13.0 测试版把索引放在会备份的目录：搬过来
        val old = File(context.filesDir, "downloads.json")
        if (old.exists() && !indexFile.exists()) { indexFile.parentFile?.mkdirs(); old.renameTo(indexFile) }
        old.delete()
        return Records.load(indexFile) { json.decodeFromString(ListSerializer(DlItem.serializer()), it) }.also { indexRead = it != null }.orEmpty()
            // 上次退出时正在下的：重新排队（.part 还在，会接着下）
            .map { if (it.state == DlState.RUNNING) it.copy(state = DlState.QUEUED) else it }
            .associateBy { it.key }
    }

    companion object {
        private val CHANGING get() = tr(MR.strings.the_file_size_is_wrong_the_file_on_the)
        /** 下载目录里没人认领的文件，放了这么久才清理 */
        private const val SWEEP_AGE_MS = 24 * 3600_000L
        /** 下载时给手机留的空间 */
        const val RESERVE = 200L * 1024 * 1024

        /** 同时下几个文件（漫画的小图片多，两个一起下快一些） */
        const val WORKERS = 2
    }
}
