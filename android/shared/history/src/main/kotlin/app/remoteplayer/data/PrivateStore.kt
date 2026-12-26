package app.remoteplayer.data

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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** 手动加进书架的一本：小说（文件）或漫画（文件夹） */
@Serializable
data class ShelfPick(val root: String, val path: String, val name: String, val type: MediaType, val added: Long) {
    val key: String get() = "$root:$path"
}

@Serializable
data class PrivateData(
    val recents: List<RecentEntry> = emptyList(),
    val picks: List<ShelfPick> = emptyList(),
    /** 从书架、「继续」里移除的时间（键是 [Root.itemKey]）：之后又打开过就重新出现，进度不受影响 */
    val offShelf: Map<String, Long> = emptyMap(),
    val offContinue: Map<String, Long> = emptyMap(),
    /** 上次清空「继续」的时间 */
    val continueCleared: Long = 0,
)

/**
 * 私密页自己的记录：最近看过、书架，单独存在 [file]（private.json），和普通库的分开，清空时互不影响。
 * 只在 App 自己的目录里，不加密、不同步、不进系统备份；进度仍和普通库的存在一起。
 */
class PrivateStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var job: Job? = null
    private val _data = MutableStateFlow(Records.load(file) { json.decodeFromString<PrivateData>(it) } ?: PrivateData())
    val data: StateFlow<PrivateData> = _data.asStateFlow()

    private fun change(f: (PrivateData) -> PrivateData) {
        val old = _data.value
        _data.update(f)
        if (_data.value == old) return
        synchronized(this) {
            job?.cancel()
            job = scope.launch {
                delay(500)
                save()
            }
        }
    }

    private fun save() = Records.save(file, json.encodeToString(PrivateData.serializer(), _data.value))

    /** 退出前把还没写的写完 */
    fun flush() {
        synchronized(this) { (job ?: return).cancel(); job = null }
        save()
    }

    fun addRecent(root: Root, path: String, name: String, type: MediaType) =
        change { it.copy(recents = RecentLists.add(it.recents, listOf(RecentEntry(root.key, path, name, System.currentTimeMillis(), type)))) }

    /** 把别处记的放到这里来 */
    fun adopt(items: List<RecentEntry>) { if (items.isNotEmpty()) change { it.copy(recents = RecentLists.add(it.recents, items)) } }

    /** 从「继续」里移除过的，也从别处搬过来，设为私密后才不会又出现在专页里 */
    fun adoptOff(off: Map<String, Long>) { if (off.isNotEmpty()) change { it.copy(offContinue = off + it.offContinue) } }

    fun removeRecent(r: RecentEntry) = change { d -> d.copy(recents = d.recents.filterNot { it.key == r.key && it.type == r.type }) }
    fun clearRecents() { Records.dropBroken(file); change { it.copy(recents = emptyList()) } }

    fun removeContinue(key: String) = change { it.copy(offContinue = RecentLists.takeOff(it.offContinue, key)) }
    fun clearContinue() = change { it.copy(continueCleared = System.currentTimeMillis(), offContinue = emptyMap()) }

    fun addToShelf(root: Root, path: String, name: String, type: MediaType) = change { d ->
        val p = ShelfPick(root.key, path, name, type, System.currentTimeMillis())
        d.copy(picks = d.picks.filterNot { it.key == p.key } + p, offShelf = d.offShelf - p.key)
    }

    fun removeFromShelf(key: String) = change { d ->
        d.copy(picks = d.picks.filterNot { it.key == key }, offShelf = d.offShelf + (key to System.currentTimeMillis()))
    }

    /** 清掉最近看过（[which] 说清哪些）。手动加进书架的留着，和收藏一样 */
    fun clearHistory(which: (rootKey: String, path: String) -> Boolean = { _, _ -> true }) {
        fun mine(k: String) = which(k.substringBefore(':'), k.substringAfter(':'))
        Records.dropBroken(file)
        change { d ->
            d.copy(
                recents = d.recents.filterNot { mine(it.key) }, offShelf = d.offShelf.filterKeys { !mine(it) }, offContinue = d.offContinue.filterKeys { !mine(it) },
            )
        }
    }

    /** 不再管理这个库：手动加的也删 */
    fun forget(root: String) {
        clearHistory { r, _ -> r == root }
        change { d -> d.copy(picks = d.picks.filterNot { it.root == root }) }
    }

    fun clearAll() { Records.dropBroken(file); change { PrivateData() } }
}
