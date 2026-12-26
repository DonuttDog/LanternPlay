package app.remoteplayer.download

import android.content.Context
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.SavedPosition
import app.remoteplayer.net.Api
import app.remoteplayer.storage.RecentItem
import app.remoteplayer.util.Format
import app.remoteplayer.util.NaturalOrder
import app.remoteplayer.util.SafeFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 追剧：一个文件夹里的视频当成一集一集，手机上一直备好「接下来要看的 [count] 集」。
 * [anchor] 是这个文件夹里最近放的那一集，[anchorDone] 它看完了没有。
 * 自动下的集看过去以后自动删；自己点的下载不动。[skip] 是自动下的、被手动删掉的集，不再下。
 */
@Serializable
data class Follow(
    val root: String,
    val rootTitle: String = "",
    val path: String,
    val count: Int = 3,
    val anchor: String? = null,
    val anchorDone: Boolean = false,
    val skip: Set<String> = emptySet(),
    val since: Long = 0,
) {
    val key: String get() = Offline.key(root, path)
}

/** 追剧的规则（纯计算，便于测试） */
object FollowRules {
    val COUNTS = listOf(1, 2, 3, 5)

    /** 文件夹里的集：视频，按文件名自然顺序 */
    fun episodes(items: List<FileEntry>): List<FileEntry> =
        items.filter { it.type == MediaType.VIDEO }.sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) }

    /** [anchor] 在第几集；不在列表里（改名、删了）时按文件名插到该在的位置 */
    private fun anchorIndex(eps: List<FileEntry>, anchor: String?): Int? {
        anchor ?: return null
        eps.indexOfFirst { it.path == anchor }.takeIf { it >= 0 }?.let { return it }
        val name = Format.nameOf(anchor)
        return eps.count { NaturalOrder.compare(it.name, name) < 0 }
    }

    data class Plan(val want: List<FileEntry>, val drop: List<String>)

    /**
     * 要下的：从最近放的那一集（看完了就从下一集）起的 [Follow.count] 集里，还没下的、电脑上改过的、上次没下成但现在值得再试的。
     * 要删的：自动下的、在最近放的那一集之前的（放的那一集本身留着，往回拖还能看）。
     */
    fun plan(items: List<FileEntry>, f: Follow, downloads: Map<String, DlItem>): Plan {
        val eps = episodes(items)
        val at = anchorIndex(eps, f.anchor)
        val exact = f.anchor != null && eps.any { it.path == f.anchor }
        val start = when {
            at == null -> 0
            exact && f.anchorDone -> at + 1
            else -> at
        }
        val want = eps.drop(start).take(f.count).filter { e ->
            if (e.path in f.skip) return@filter false
            val d = downloads[Offline.key(f.root, e.path)]
            d == null || d.outdatedBy(e) || d.worthRetry(e)
        }
        val before = eps.take(at ?: 0).map { it.path }.toSet()
        // 电脑上已经删掉的集（看完就删的习惯）：排在最近放的那一集前面的也删
        val present = eps.map { it.path }.toSet()
        val anchorName = f.anchor?.let { Format.nameOf(it) }
        fun gonePast(path: String) = anchorName != null && path != f.anchor && path !in present && NaturalOrder.compare(Format.nameOf(path), anchorName) < 0
        val drop = downloads.values.filter { it.auto && it.root == f.root && it.folder == f.path && (it.path in before || gonePast(it.path)) }.map { it.key }
        return Plan(want, drop)
    }

    /**
     * 放了 [path]（[done] = 看完了）之后的追剧记录；不用改返回 null。
     * 只往后走：回头重看前面的集不会把后面的重新下一遍；同一集看完过就一直算看完。
     */
    fun advance(f: Follow, path: String, done: Boolean): Follow? {
        val old = f.anchor
        val next = when {
            old == null -> f.copy(anchor = path, anchorDone = done)
            old == path -> f.copy(anchorDone = f.anchorDone || done)
            NaturalOrder.compare(Format.nameOf(path), Format.nameOf(old)) > 0 -> f.copy(anchor = path, anchorDone = done)
            else -> f
        }
        return next.takeIf { it != f }
    }

    /**
     * 刚开始追时，最近看到哪一集：这个文件夹里最近记过进度的或者最近放过的，都当没看完（从这一集起备）。
     * 没有进度不一定是看完了（刚开头几秒不记、有的库不记进度），宁可多备一集。都没有返回 null（从第一集开始）。
     */
    fun guessAnchor(rootKey: String, folder: String, positions: Map<String, SavedPosition>, recents: List<RecentItem>): Pair<String, Boolean>? {
        val prefix = "$rootKey:"
        val pos = positions.entries.filter { it.key.startsWith(prefix) && Format.parentOf(it.key.removePrefix(prefix)) == folder }
            .maxByOrNull { it.value.updated }?.let { Triple(it.key.removePrefix(prefix), false, it.value.updated) }
        val rec = recents.filter { !it.folder && it.root == rootKey && Format.parentOf(it.path) == folder }
            .maxByOrNull { it.time }?.let { Triple(it.path, false, it.time) }
        return listOfNotNull(pos, rec).maxByOrNull { it.third }?.let { it.first to it.second }
    }
}

/** 追着的文件夹（no_backup/follows.json）和同步：放了、看完了、连上电脑时，按 [FollowRules.plan] 补下、删掉 */
class Following(context: Context, private val api: Api, private val downloads: Downloads) {
    private val file = File(context.noBackupFilesDir, "follows.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private val _all = MutableStateFlow(load())
    val all: StateFlow<Map<String, Follow>> = _all.asStateFlow()

    /** 开始追时猜最近看到哪一集；由 App 设置（要读播放记录） */
    var guess: (Root, String) -> Pair<String, Boolean>? = { _, _ -> null }

    /** 上次没同步成（连不上电脑，比如出门在外看的下载）：连上就补 */
    private val missed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        // 连上电脑（开 App、换网、电脑开机）时补上没同步成的，顺便看看有没有新的一集
        scope.launch {
            api.connection.link.collect {
                if (it == null) return@collect
                missed.toList().forEach { k -> missed.remove(k); sync(k) }
                syncAll()
            }
        }
    }

    fun of(root: Root, folder: String): Follow? = _all.value[Offline.key(root.key, folder)]

    /** 开始追，或者改集数 */
    fun follow(root: Root, folder: String, count: Int) {
        val k = Offline.key(root.key, folder)
        change { m ->
            val old = m[k]
            val (anchor, done) = old?.let { it.anchor to it.anchorDone } ?: guess(root, folder) ?: (null to false)
            m + (k to (old ?: Follow(root.key, root.title, folder, since = System.currentTimeMillis())).copy(rootTitle = root.title, count = count, anchor = anchor, anchorDone = done))
        }
        sync(k)
    }

    /** 不追了：已经下好的留着（变成普通下载，不再自动删） */
    fun unfollow(root: Root, folder: String) {
        val k = Offline.key(root.key, folder)
        change { it - k }
        downloads.keepAuto(root.key, folder)
    }

    /**
     * 清除播放记录（[which] 判断哪些库）：追剧记着的「看到哪一集」也忘掉，改成手机上已经下好的最早那一集
     * （下载本身留着，窗口不动；直接清空会从第一集重新下）。追剧本身保留。
     */
    fun forgetHistory(which: (String) -> Boolean) {
        val have = downloads.items.value.values
        change { m ->
            m.mapValues { (_, f) ->
                if (f.anchor == null || !which(f.root)) return@mapValues f
                val start = have.filter { it.auto && it.root == f.root && it.folder == f.path }
                    .minWithOrNull { a, b -> NaturalOrder.compare(Format.nameOf(a.path), Format.nameOf(b.path)) }?.path
                f.copy(anchor = start, anchorDone = false)
            }
        }
    }

    /** 「删除全部下载」时：这些都不追了 */
    fun unfollowAll(which: (Follow) -> Boolean) {
        val gone = _all.value.values.filter(which)
        if (gone.isEmpty()) return
        change { m -> m - gone.map { it.key }.toSet() }
        gone.forEach { downloads.keepAuto(it.root, it.path) }
    }

    /** 放了某一集（[done] = 看完了） */
    fun played(root: Root, path: String, done: Boolean) {
        if (root.isLocal) return
        val k = Offline.key(root.key, Format.parentOf(path))
        val f = _all.value[k] ?: return
        FollowRules.advance(f, path, done) ?: return
        change { m -> m[k]?.let { cur -> FollowRules.advance(cur, path, done)?.let { m + (k to it) } } ?: m }
        sync(k)
    }

    /** 用户手动删了下载：其中自动下的集记下来，不再下 */
    fun removedByUser(items: Collection<DlItem>) {
        val auto = items.filter { it.auto }.groupBy { Offline.key(it.root, it.folder) }
        if (auto.isEmpty()) return
        change { m -> m.mapValues { (k, f) -> auto[k]?.let { xs -> f.copy(skip = f.skip + xs.map { it.path }) } ?: f } }
    }

    /** 用户撤销了删除，或者自己又下了：不再跳过这几集 */
    fun wantedByUser(root: String, paths: Collection<String>) {
        val by = paths.groupBy { Offline.key(root, Format.parentOf(it)) }
        if (_all.value.none { (k, f) -> by[k]?.any { it in f.skip } == true }) return
        change { m -> m.mapValues { (k, f) -> by[k]?.let { f.copy(skip = f.skip - it.toSet()) } ?: f } }
    }

    /** 连上电脑时：电脑上可能多了新的一集。10 分钟内只看一次 */
    @Volatile private var syncedAt = 0L
    fun syncAll(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - syncedAt < 10 * 60_000) return
        syncedAt = now
        _all.value.keys.forEach(::sync)
    }

    private fun sync(key: String) {
        scope.launch {
            lock.withLock {
                val f = _all.value[key] ?: return@withLock
                val root = Root.of(f.root, f.rootTitle)
                val l = try {
                    api.list(root, f.path)
                } catch (e: app.remoteplayer.net.ApiException) {
                    // 电脑上这个文件夹现在找不到（可能是移动硬盘没插）：先不动，下次照常再看
                    if (e.code != 404) missed += key
                    return@withLock
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    missed += key; return@withLock // 连不上：连上再说
                }
                val p = FollowRules.plan(l.items, f, downloads.items.value)
                if (p.drop.isNotEmpty()) downloads.remove(p.drop, byUser = false)
                if (p.want.isNotEmpty()) downloads.enqueue(root, p.want, auto = true)
            }
        }
    }

    private val writeLock = Mutex()

    /** 改了就存盘；存的时候取最新的，先后两次修改不会让旧的覆盖新的 */
    private fun change(f: (Map<String, Follow>) -> Map<String, Follow>) {
        _all.update(f)
        scope.launch {
            writeLock.withLock {
                runCatching { SafeFile.write(file, json.encodeToString(ListSerializer(Follow.serializer()), _all.value.values.toList())) }
            }
        }
    }

    private fun load(): Map<String, Follow> = runCatching {
        SafeFile.read(file, { json.decodeFromString(ListSerializer(Follow.serializer()), it) })?.associateBy { it.key }
    }.getOrNull() ?: emptyMap()
}
