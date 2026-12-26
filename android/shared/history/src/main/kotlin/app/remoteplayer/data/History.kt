package app.remoteplayer.data

import app.remoteplayer.novel.NovelStore
import app.remoteplayer.util.Format
import app.remoteplayer.util.Series
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer

/** 放到哪里了。电脑播放器的文件里一直用另一套名字（posMs、durMs、at），两套都认，见 [HistoryFile] */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SavedPosition(@JsonNames("posMs") val positionMs: Long, @JsonNames("durMs") val durationMs: Long, @JsonNames("at") val updated: Long)

/**
 * 看过什么、看到哪、收藏了什么：手机和电脑播放器记的东西都在这里，规则在 [HistoryStore]。
 * 加一种新记录时：在这里加一项，再在 [without] 里说它跟着哪一类清掉，两端就都有了。
 * 键都是 [Root.itemKey]。「最近」列表两端记法不同（手机按文件夹，电脑按每首歌），由各自的存储管。
 */
@Serializable
data class History(
    /** 没看完的视频放到哪里 */
    val positions: Map<String, SavedPosition> = emptyMap(),
    /** 看完的视频，列表里写「看过」 */
    val watched: Set<String> = emptySet(),
    /** 看完一集后接着该看哪一集，键是文件夹 */
    val nextUp: Map<String, NextUp> = emptyMap(),
    /** 图片文件夹看到哪一张，键是文件夹 */
    val reading: Map<String, ReadSpot> = emptyMap(),
    /** 长音频听到哪（规则见 [LongAudio]）。和视频的 [positions] 分开：不进「继续看」，也不同步 */
    val listening: Map<String, SavedPosition> = emptyMap(),
    val favorites: List<Favorite> = emptyList(),
    /** 从首页「继续」里移除的时间，和上次清空的时间：之后又看过就重新出现，进度不受影响 */
    val offContinue: Map<String, Long> = emptyMap(),
    val continueCleared: Long = 0,
    // ---- 以下只有手机用 ----
    /** 离线时没传上电脑的进度，连上后补传 */
    val unsynced: Set<String> = emptySet(),
    /** 其中最后一次是「看完」的（断点已清掉，补传时要告诉电脑是看完而不是清掉） */
    val unsyncedDone: Set<String> = emptySet(),
    /** 其中断点已经清掉的（看完，或者回到了开头），是什么时候清的：补传时电脑按时间判断谁更新 */
    val clearedAt: Map<String, Long> = emptyMap(),
) {
    /** 记了进度的视频 */
    fun watching(): List<Watching> = positions.mapNotNull { (k, p) ->
        val i = k.indexOf(':').takeIf { it > 0 } ?: return@mapNotNull null
        Watching(Root.of(k.substring(0, i)), k.substring(i + 1), p.positionMs, p.durationMs, p.updated)
    }

    /** 看了多少（0..1），没有记录返回 null */
    fun progressOf(root: Root, path: String): Float? =
        positions[root.itemKey(path)]?.let { if (it.durationMs > 0) (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) else null }

    /** 看到一半的视频还剩多久，没有记录返回 null */
    fun leftOf(root: Root, path: String): String? =
        positions[root.itemKey(path)]?.takeIf { it.durationMs > 0 }?.let { Format.remaining(it.positionMs, it.durationMs) }

    /** 放连续剧的文件夹 [folder] 接着看哪一集（[videos] 是里面的视频）：路径和「第 N 集」，见 [Series.resume] */
    fun resume(root: Root, folder: String, videos: List<String>): Pair<String, String>? {
        val seen = videos.mapNotNull { p -> positions[root.itemKey(p)]?.takeIf { Watching(root, p, it.positionMs, it.durationMs, it.updated).unfinished }?.let { p to it.updated } }
        return Series.resume(videos, seen.toMap(), nextUp[root.itemKey(folder)])
    }

    /** 去掉 [parts] 这几类里属于 [scope] 的。没补传的进度跟着一起去掉：不然连上后会把电脑上的也清掉 */
    fun without(parts: Set<HistoryPart>, scope: HistoryScope): History {
        var h = this
        val gone = scope::covers
        if (HistoryPart.VIDEO in parts) h = h.copy(
            positions = h.positions.drop(gone), watched = h.watched.drop(gone), nextUp = h.nextUp.drop(gone),
            unsynced = h.unsynced.drop(gone), unsyncedDone = h.unsyncedDone.drop(gone), clearedAt = h.clearedAt.drop(gone),
        )
        if (HistoryPart.READING in parts) h = h.copy(reading = h.reading.drop(gone))
        if (HistoryPart.LISTENING in parts) h = h.copy(listening = h.listening.drop(gone))
        if (HistoryPart.CONTINUE in parts) h = h.copy(offContinue = h.offContinue.drop(gone), continueCleared = if (scope == HistoryScope.All) 0 else h.continueCleared)
        if (HistoryPart.FAVORITES in parts) h = h.copy(favorites = h.favorites.filterNot { gone(it.root, it.path) })
        return h
    }

    private fun <V> Map<String, V>.drop(gone: (String, String) -> Boolean) = filterKeys { !gone(it.substringBefore(':'), it.substringAfter(':')) }
    private fun Set<String>.drop(gone: (String, String) -> Boolean): Set<String> = filterNotTo(LinkedHashSet()) { gone(it.substringBefore(':'), it.substringAfter(':')) }
}

/** 记录分成哪几类，清除时按类来 */
enum class HistoryPart {
    /** 首页「最近看过」的列表 */
    RECENT_VIDEO,
    /** 首页「最近听过」的列表 */
    RECENT_MUSIC,
    /** 私密页自己的列表：看过听过什么、从书架和「继续」里移除过什么，存在 [PrivateStore] */
    PRIVATE_LISTS,
    /** 视频看到哪、「看过」的勾、下一集 */
    VIDEO,
    /** 漫画和小说看到哪（小说的书签和设置不算） */
    READING,
    /** 长音频听到哪 */
    LISTENING,
    /** 从「继续」里移除过什么 */
    CONTINUE,
    /** 上次的播放队列。不分库，只在清除所有库时清 */
    QUEUE,
    FAVORITES,
}

/**
 * 清除哪些记录。要连路径一起看：不经过媒体库直接打开的文件，记在另一个库名下，但它可能就在私密库的文件夹里。
 * 键是文件夹或整个库时，路径也可能是空的
 */
sealed interface HistoryScope {
    fun covers(root: String, path: String): Boolean

    /** 所有的，包括私密库 */
    data object All : HistoryScope { override fun covers(root: String, path: String) = true }

    /** 只清一个库。[also] 是不在它名下、但也算它的（见 [PrivateState.insideFolder]） */
    class Only(private val library: String, private val also: (root: String, path: String) -> Boolean = { _, _ -> false }) : HistoryScope {
        override fun covers(root: String, path: String) = root == library || also(root, path)
    }

    /** 普通的：私密的留着，在私密页里清 */
    class Normal(private val isPrivate: (root: String, path: String) -> Boolean) : HistoryScope { override fun covers(root: String, path: String) = !isPrivate(root, path) }
}

/** 记录存在哪、多久写一次，各端自己定。只管存取，规则在 [HistoryStore] */
interface HistoryStorage {
    val history: History
    /** 改记录。[slow]：播放中定时记的，可以晚点写盘 */
    fun edit(slow: Boolean = false, f: (History) -> History)

    /** 普通库的「最近」，各端存的样子不同 */
    fun dropRecents(music: Boolean, scope: HistoryScope)
    /** 把这些「最近」拿走 */
    fun takeRecents(which: (root: String, path: String) -> Boolean): List<RecentEntry>
    /** 存下来的播放队列 */
    fun dropQueue()
    /** 读不出来时留底的坏文件里可能还有要清掉的内容 */
    fun dropBroken()
    /** 不再管理这个库：各端另外给它记的（排序、歌词偏移等）也删掉 */
    fun forget(rootKey: String)
}

/**
 * 两端共用的记录规则：什么时候记、记多少、清除时清掉哪些。能不能记问 [rules]，存盘交给 [storage]。
 * [novels] 是每本小说看到哪、书签和单独的设置，[shelf] 是私密页的最近看过和书架。
 */
class HistoryStore(
    private val storage: HistoryStorage, private val rules: RecordRules, val novels: NovelStore, val shelf: PrivateStore,
    /** 进度最多留几条 */
    private val maxPositions: Int = 3000,
    /** 打开时记录文件是什么时候存的：没记下清掉时间的旧数据，最晚也就是那时候 */
    private val openedAs: Long = 0,
) {
    val history: History get() = storage.history
    private fun edit(slow: Boolean = false, f: (History) -> History) = storage.edit(slow, f)

    /** 视频进度被清掉时（参数判断是哪些）；由装配的地方设置，追剧据此忘掉看到哪一集 */
    var onVideoCleared: (HistoryScope) -> Unit = {}

    // ---- 视频 ----
    fun position(root: Root, path: String): SavedPosition? = history.positions[root.itemKey(path)]

    /** 记下位置；返回是否算看完（看完和不到 5 秒都会清掉断点，同步时要分开说）。规则见 [ProgressPolicy] */
    fun savePosition(root: Root, path: String, positionMs: Long, durationMs: Long, periodic: Boolean = false): Boolean {
        val r = ProgressPolicy.local(positionMs, durationMs)
        val finished = r == ProgressPolicy.Local.FINISHED
        if (!rules.keepsProgress(root, path)) return finished
        val k = root.itemKey(path)
        edit(periodic) { h ->
            when (r) {
                ProgressPolicy.Local.KEEP -> h.copy(
                    positions = ProgressPolicy.newest(h.positions + (k to SavedPosition(positionMs, durationMs, System.currentTimeMillis())), maxPositions) { it.updated },
                    watched = h.watched - k, // 重新看到一半：不再算看过
                )
                ProgressPolicy.Local.CLEAR -> h.copy(positions = h.positions - k)
                ProgressPolicy.Local.FINISHED -> h.copy(positions = h.positions - k, watched = h.watched.mark(k))
            }
        }
        return finished
    }

    /** 合并电脑服务同步来的进度：比本地记录新才采用。[ageMs] 是那条记录距今多久；posMs=0 时 [finished] 表示别处看完了，否则只是进度被清掉了 */
    fun mergeRemote(root: Root, path: String, posMs: Long, durMs: Long, ageMs: Long, finished: Boolean = false) {
        if (!rules.syncsProgress(root, path)) return
        val k = root.itemKey(path)
        edit { h ->
            when (val m = ProgressPolicy.merge(h.positions[k]?.updated, posMs, durMs, ageMs, finished, System.currentTimeMillis())) {
                ProgressPolicy.Merge.Keep -> h
                is ProgressPolicy.Merge.Clear -> h.copy(positions = h.positions - k, watched = if (m.finished) h.watched.mark(k) else h.watched)
                is ProgressPolicy.Merge.Set -> h.copy(positions = h.positions + (k to SavedPosition(m.posMs, m.durMs, m.at)))
            }
        }
    }

    /** 手动标为看过 / 没看过 */
    fun setWatched(root: Root, path: String, on: Boolean) = root.itemKey(path).let { k ->
        edit { h -> if (on) h.copy(watched = h.watched.mark(k), positions = h.positions - k) else h.copy(watched = h.watched - k) }
    }

    private fun Set<String>.mark(k: String) = if (k in this) this else (this + k).let { s -> if (s.size > 5000) s.drop(s.size - 5000).toSet() else s }

    /** 看完了 [folder] 里的一集，接着该看 [path]；没有下一集时为 null，以前记的去掉。[after] 见 [NextUp] */
    fun setNextUp(root: Root, folder: String, path: String?, at: Long = System.currentTimeMillis(), after: String? = null) {
        val k = root.itemKey(folder)
        if (path == null && after == null) {
            if (k in history.nextUp) edit { it.copy(nextUp = it.nextUp - k) }
        } else if (rules.keepsProgress(root, path ?: folder)) {
            edit { h -> h.copy(nextUp = ProgressPolicy.newest(h.nextUp + (k to NextUp(path.orEmpty(), at, after)), 500) { it.time }) }
        }
    }

    // ---- 长音频 ----
    fun listening(root: Root, path: String): SavedPosition? = history.listening[root.itemKey(path)]?.takeIf { rules.keepsListening(root, path) }

    /** 记下长音频听到哪；不够长的什么也不做，刚开头和听完了的去掉以前的记录 */
    fun saveListening(root: Root, path: String, positionMs: Long, durationMs: Long, periodic: Boolean = false) {
        if (!rules.keepsListening(root, path)) return
        val k = root.itemKey(path)
        val at = LongAudio.spot(positionMs, durationMs)
        val old = history.listening[k]
        if (at == null && old == null) return
        edit(periodic) { h ->
            when (at) {
                null -> h.copy(listening = h.listening - k)
                old?.positionMs -> h // 停着没动过
                else -> h.copy(listening = ProgressPolicy.newest(h.listening + (k to SavedPosition(at, durationMs, System.currentTimeMillis())), 500) { it.updated })
            }
        }
    }

    // ---- 看图 ----
    fun readSpot(root: Root, folder: String): ReadSpot? = history.reading[root.itemKey(folder)]

    fun saveReadSpot(root: Root, folder: String, path: String, index: Int, count: Int, before: Int = -1) {
        if (rules.keepsReading(root, path)) edit { h ->
            h.copy(reading = ProgressPolicy.newest(h.reading + (root.itemKey(folder) to ReadSpot(path, index, count, System.currentTimeMillis(), before)), 500) { it.updated })
        }
    }

    // ---- 收藏 ----
    fun isFavorite(root: Root, path: String) = history.favorites.any { it.root == root.key && it.path == path }

    fun toggleFavorite(root: Root, path: String, name: String, folder: Boolean) = edit { h ->
        val rest = h.favorites.filterNot { it.root == root.key && it.path == path }
        h.copy(favorites = if (rest.size < h.favorites.size) rest else rest + Favorite(root.key, path, name, folder))
    }

    // ---- 首页的「继续」：移除一项、清空整段都只动列表，看到哪留着 ----
    fun removeContinue(key: String) = edit { it.copy(offContinue = RecentLists.takeOff(it.offContinue, key)) }
    fun clearContinue() = edit { it.copy(continueCleared = System.currentTimeMillis(), offContinue = emptyMap()) }

    // ---- 离线时的进度，连上电脑后补传 ----
    /** 没传上电脑的那条，最后一次是不是看完 */
    fun finishedUnsynced(key: String) = key in history.unsyncedDone

    /** 断点已经清掉的那条是什么时候清的（见 [History.clearedAt]） */
    fun clearedAt(key: String): Long = history.clearedAt[key] ?: openedAs

    /** 没传上电脑，等连上后补传。[at] 是记下这个进度的时间，[finished] 是不是看完 */
    fun markUnsynced(key: String, at: Long, finished: Boolean) {
        val now = history
        if (key in now.unsynced && key in now.positions && key !in now.clearedAt) return // 一直离线看着：每 5 秒来一次，没有新东西
        edit { d ->
            val keys = (d.unsynced + key).let { s -> if (s.size > 500) s.drop(s.size - 500).toSet() else s }
            d.copy(
                unsynced = keys,
                unsyncedDone = (if (finished) d.unsyncedDone + key else d.unsyncedDone - key).intersect(keys),
                clearedAt = (if (key in d.positions) d.clearedAt - key else d.clearedAt + (key to at)).filterKeys { it in keys },
            )
        }
    }
    fun markSynced(key: String) {
        if (key in history.unsynced || key in history.unsyncedDone) edit { it.copy(unsynced = it.unsynced - key, unsyncedDone = it.unsyncedDone - key, clearedAt = it.clearedAt - key) }
    }

    // ---- 私密库 ----
    /**
     * 私密库的「最近」、从「继续」移除过什么，单独存在 [shelf]，不和普通的混在一起：设为私密时搬过去，以前混着存的打开时搬过去。
     * 不管许不许记「最近」都搬：留在普通的里面，「清除最近看过」不会动它，取消私密后又会冒出来。
     * 直接打开的私密文件不在私密页里列，拿走就行，不搬
     */
    fun movePrivateOut() {
        shelf.adopt(storage.takeRecents(rules::isPrivate).filter { rules.isPrivate(it.root, "") })
        val off = history.offContinue.filterKeys { rules.isPrivate(it.substringBefore(':'), it.substringAfter(':')) }
        if (off.isEmpty()) return
        shelf.adoptOff(off.filterKeys { rules.isPrivate(it.substringBefore(':'), "") })
        edit { it.copy(offContinue = it.offContinue - off.keys) }
    }

    // ---- 清除 ----
    /** 清除过哪些视频进度，从早到晚 */
    @Volatile private var cleared = emptyList<HistoryScope>()

    /** 要等网络回来才能记的，等之前用它记下此刻，回来后问 [clearedSince]：中间清掉了的不能又写回来 */
    fun mark(): Int = cleared.size
    fun clearedSince(mark: Int, root: Root, path: String) = cleared.drop(mark).any { it.covers(root.key, path) }

    /** 所有清除都走这里：清 [parts] 这几类里属于 [scope] 的 */
    private fun clear(scope: HistoryScope, vararg parts: HistoryPart) {
        val set = parts.toSet()
        storage.dropBroken()
        if (HistoryPart.VIDEO in set) { cleared += scope; onVideoCleared(scope) }
        if (HistoryPart.READING in set) novels.clearHistory(scope::covers)
        if (HistoryPart.PRIVATE_LISTS in set) shelf.clearHistory(scope::covers)
        if (HistoryPart.RECENT_VIDEO in set) storage.dropRecents(music = false, scope)
        if (HistoryPart.RECENT_MUSIC in set) storage.dropRecents(music = true, scope)
        if (HistoryPart.QUEUE in set && scope == HistoryScope.All) storage.dropQueue()
        edit { it.without(set, scope) }
    }

    private val normal = HistoryScope.Normal(rules::isPrivate)
    private fun only(rootKey: String) = HistoryScope.Only(rootKey) { root, path -> rules.insideFolder(rootKey, root, path) }

    /** 清除最近看过，或最近听过（连长音频听到哪）。私密库的不动，下面两个也是：它们有自己的「清除记录」 */
    fun clearRecents(music: Boolean) = if (music) clear(normal, HistoryPart.RECENT_MUSIC, HistoryPart.LISTENING) else clear(normal, HistoryPart.RECENT_VIDEO)
    /** 清除所有视频的进度和「看过」标记 */
    fun clearPositions() = clear(normal, HistoryPart.VIDEO)
    /** 清除漫画和小说看到哪；书签和每本书的设置留着 */
    fun clearReading() = clear(normal, HistoryPart.READING)

    /** 某个库的「最近」（不动进度） */
    fun clearRecentsOf(rootKey: String) = clear(only(rootKey), HistoryPart.RECENT_VIDEO, HistoryPart.RECENT_MUSIC, HistoryPart.PRIVATE_LISTS)
    /** 某个库看到哪、听到哪（不动「最近」） */
    fun clearProgressOf(rootKey: String) = clear(only(rootKey), HistoryPart.VIDEO, HistoryPart.READING, HistoryPart.LISTENING)
    /** 某个库看过什么、看到哪；收藏、书签和手动加进书架的留着 */
    fun clearHistoryOf(rootKey: String) = clear(
        only(rootKey), HistoryPart.RECENT_VIDEO, HistoryPart.RECENT_MUSIC, HistoryPart.PRIVATE_LISTS, HistoryPart.VIDEO, HistoryPart.READING, HistoryPart.LISTENING, HistoryPart.CONTINUE,
    )

    /** 全部清除，包括私密库的和上次的播放队列。收藏、书签、手动加进书架的、设置和文件不受影响 */
    fun clearAllHistory() = clear(HistoryScope.All, *(HistoryPart.entries - HistoryPart.FAVORITES).toTypedArray())

    /** 不再管理这个库：它的所有记录，连收藏、书签和书架一起删 */
    fun forget(rootKey: String) {
        clearHistoryOf(rootKey)
        clear(only(rootKey), HistoryPart.FAVORITES)
        storage.forget(rootKey)
        novels.forget(rootKey)
        shelf.forget(rootKey)
    }
}

/**
 * 记录在文件里和别的数据平放在同一层（一直是这样，不多套一层，旧文件和旧版本都能读）：
 * 存的时候把 [History] 那一项摊开，读的时候再收起来。[T] 里放 [History] 的那一项要叫 history。
 */
open class HistoryFile<T : Any>(data: KSerializer<T>) : JsonTransformingSerializer<T>(data) {
    override fun transformDeserialize(element: JsonElement): JsonElement = (element as JsonObject).let { JsonObject(it + (FIELD to it)) }

    override fun transformSerialize(element: JsonElement): JsonElement =
        (element as JsonObject).let { o -> JsonObject(o - FIELD + (o[FIELD] as? JsonObject).orEmpty().mapValues { (k, v) -> field(k, v) }) }

    /** 存盘前改一下某一项的写法 */
    protected open fun field(name: String, value: JsonElement): JsonElement = value

    private companion object { const val FIELD = "history" }
}
