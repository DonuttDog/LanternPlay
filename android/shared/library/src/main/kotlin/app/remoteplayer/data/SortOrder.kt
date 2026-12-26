package app.remoteplayer.data

import app.remoteplayer.util.NaturalOrder
import app.remoteplayer.util.Pinyin
import kotlinx.serialization.Serializable

@Serializable
enum class SortBy(val key: String, val title: String) {
    NAME("name", "文件名"), PINYIN("pinyin", "拼音"), ADDED("added", "添加时间"), MTIME("mtime", "修改时间"), SIZE("size", "大小");

    /** 选中时先用哪个方向：名字从 A 开始，时间先看新的，大小先看大的 */
    val descFirst: Boolean get() = this == ADDED || this == MTIME || this == SIZE

    fun direction(desc: Boolean): String = when (this) {
        NAME, PINYIN -> if (desc) "Z 到 A" else "A 到 Z"
        ADDED, MTIME -> if (desc) "新的在前" else "旧的在前"
        SIZE -> if (desc) "大的在前" else "小的在前"
    }
}

/** 一个库的排序方式 */
@Serializable
data class SortOrder(val by: SortBy = SortBy.NAME, val desc: Boolean = false) {
    /** 改按 [to] 排；原来就是它时方向不变 */
    fun pick(to: SortBy): SortOrder = if (to == by) this else SortOrder(to, to.descFirst)

    fun files(xs: List<FileEntry>): List<FileEntry> = when (by) {
        SortBy.NAME -> xs.sortedWith(named { it.name })
        SortBy.PINYIN -> byPinyin(xs) { it.name }
        SortBy.ADDED -> xs.sortedWith(numbered({ it.addedAt }, { it.name }))
        SortBy.MTIME -> xs.sortedWith(numbered({ it.mtime }, { it.name }))
        SortBy.SIZE -> xs.sortedWith(numbered({ it.size }, { it.name }))
    }

    /** 文件夹没有大小：按大小排时文件夹仍按名字从前往后 */
    fun folders(xs: List<FolderEntry>): List<FolderEntry> = when (by) {
        SortBy.NAME -> xs.sortedWith(named { it.name })
        SortBy.PINYIN -> byPinyin(xs) { it.name }
        SortBy.ADDED -> xs.sortedWith(numbered({ it.addedAt }, { it.name }))
        SortBy.MTIME -> xs.sortedWith(numbered({ it.mtime }, { it.name }))
        SortBy.SIZE -> xs.sortedWith(compareBy(NaturalOrder) { it.name })
    }

    private fun <T> named(name: (T) -> String): Comparator<T> = compareBy(NaturalOrder, name).let { if (desc) it.reversed() else it }

    /** 一样的按名字从前往后，不跟着倒过来 */
    private fun <T> numbered(n: (T) -> Long, name: (T) -> String): Comparator<T> =
        (if (desc) compareByDescending(n) else compareBy(n)).then(compareBy(NaturalOrder, name))

    private fun <T> byPinyin(xs: List<T>, name: (T) -> String): List<T> {
        val keyed = xs.map { Pinyin.key(name(it)) to it }
        return (if (desc) keyed.sortedByDescending { it.first } else keyed.sortedBy { it.first }).map { it.second }
    }
}

/** 换成 [order] 的顺序。列文件夹都经过 [Folders]，服务端、本机文件夹和已下载的列表顺序才一样 */
internal fun Listing.sorted(order: SortOrder): Listing = copy(folders = order.folders(folders), items = order.files(items))
