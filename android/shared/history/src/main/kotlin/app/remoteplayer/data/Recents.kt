package app.remoteplayer.data

import app.remoteplayer.util.MediaExts
import kotlinx.serialization.Serializable

/** 「最近」里的一项。歌和图片记的是文件夹，视频和小说记单个文件 */
@Serializable
data class RecentEntry(val root: String, val path: String, val name: String, val time: Long, val type: MediaType) {
    val key: String get() = "$root:$path"
    val rootRef: Root get() = Root.of(root)
}

/** 收藏的一个文件或文件夹 */
@Serializable
data class Favorite(val root: String, val path: String, val name: String, val folder: Boolean) {
    val rootRef: Root get() = Root.of(root)
    val type: MediaType? get() = if (folder) null else MediaExts.typeOf(path)
}

/** 首页和私密页的列表各记多少条 */
object RecentLists {
    /** 记下从「继续」里移除了 [key]；只留最近移除的 500 个 */
    fun takeOff(off: Map<String, Long>, key: String): Map<String, Long> =
        (off + (key to System.currentTimeMillis())).let { m -> if (m.size <= 500) m else m.entries.sortedByDescending { it.value }.take(500).associate { it.toPair() } }

    /** 记一条最近看过：同一项只留最新的，最多 100 条 */
    fun add(recents: List<RecentEntry>, new: List<RecentEntry>): List<RecentEntry> =
        (new + recents).sortedByDescending { it.time }.distinctBy { it.type to it.key }.take(100)
}
