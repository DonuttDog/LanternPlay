package app.remoteplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** 电脑服务上存的进度，两端各自实现 */
interface ProgressService {
    suspend fun progress(root: Root, path: String): RemoteProgress
    /**
     * 上报进度。[posMs]=0 时 [finished] 区分是看完了还是清掉了；[ageMs] 是多久以前看的（离线时看的，补传时服务据此判断新旧，不会盖掉后来的进度）。
     * 服务端出错时抛异常
     */
    suspend fun putProgress(root: Root, path: String, posMs: Long, durMs: Long, ageMs: Long = 0, finished: Boolean = false)
}

/**
 * 视频看到哪：存到本机，并和另一台设备同步。什么时候该存（刚打开、还在询问时不存）由播放器判断，存什么、发不发由这里决定。
 * [retries]：传不上去的记下来，连上后补传（手机；电脑播放器和服务在同一台机器上，不用）
 */
class ProgressSync(
    private val service: ProgressService, private val records: HistoryStore, private val rules: RecordRules, private val events: MediaEvents,
    private val retries: Boolean = false,
) {
    /** 要发给电脑服务的一条 */
    class ToSend internal constructor(internal val root: Root, internal val path: String, internal val posMs: Long, internal val durMs: Long, internal val finished: Boolean, internal val at: Long, internal val mark: Int)

    /** 在别的设备上看过的话，电脑上有更新的进度：拿来合并。返回本机的记录变了没有；问不到、超过 1.5 秒都当没变 */
    suspend fun pull(root: Root, path: String): Boolean {
        if (!rules.syncsProgress(root, path)) return false
        val mark = records.mark()
        val r = withTimeoutOrNull(1500) { quietly { service.progress(root, path) } }?.takeIf { it.found } ?: return false
        if (records.clearedSince(mark, root, path)) return false // 等的时候清掉了记录：不能又写回来
        val before = records.position(root, path)
        records.mergeRemote(root, path, r.posMs, r.durMs, r.ageMs, r.finished)
        return records.position(root, path) != before
    }

    /** 记下看到 [posMs]。[ended]：放到了头。返回要发给电脑服务的，交给 [send]；不用发的为 null */
    fun save(root: Root, path: String, posMs: Long, durMs: Long, ended: Boolean = false, periodic: Boolean = false): ToSend? {
        // 停着没再动过：不重新记，免得换去听歌、关掉播放条时又被当成刚刚在看
        if (!ended && records.position(root, path)?.positionMs == posMs) return null
        val finished = records.savePosition(root, path, if (ended) durMs else posMs, durMs, periodic)
        if (finished) events.videoFinished(root, path)
        if (!rules.syncsProgress(root, path)) return null
        val at = records.position(root, path)?.positionMs ?: 0L
        // 看完后重放了几秒就停：没有位置可记，但本机还算看过。照实说看完，不然会把电脑那边的「看完」盖掉
        val done = finished || at == 0L && root.itemKey(path) in records.history.watched
        return ToSend(root, path, at, durMs, done, System.currentTimeMillis(), records.mark())
    }

    suspend fun send(p: ToSend) {
        val key = p.root.itemKey(p.path)
        val ok = quietly { service.putProgress(p.root, p.path, p.posMs, p.durMs, finished = p.finished); true } == true
        when {
            !retries -> {}
            ok -> records.markSynced(key)
            // 离线（看的是下载的）时传不上去：记下来，连上电脑后补传
            !records.clearedSince(p.mark, p.root, p.path) -> records.markUnsynced(key, p.at, p.finished)
        }
    }

    /** 连上电脑后补传离线时的进度 */
    suspend fun sendUnsynced() {
        for (key in records.history.unsynced) {
            val i = key.indexOf(':').takeIf { it > 0 } ?: continue
            val root = Root.of(key.substring(0, i))
            val path = key.substring(i + 1)
            if (!rules.syncsProgress(root, path)) { records.markSynced(key); continue }
            val p = records.position(root, path)
            // 看完、清掉的也要说清是多久以前的事，不然会盖掉电脑上后来的进度
            val age = (System.currentTimeMillis() - (p?.updated ?: records.clearedAt(key))).coerceAtLeast(0)
            quietly { service.putProgress(root, path, p?.positionMs ?: 0L, p?.durationMs ?: 0L, age, finished = p == null && records.finishedUnsynced(key)); true } ?: return // 又断了：下次连上再说
            records.markSynced(key)
        }
    }

    private suspend fun <T> quietly(f: suspend () -> T): T? = try { f() } catch (e: Exception) { if (e is CancellationException) throw e; null }
}
