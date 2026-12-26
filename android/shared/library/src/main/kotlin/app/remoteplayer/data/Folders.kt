package app.remoteplayer.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 列出一个文件夹。界面和播放器只说要哪个文件夹，用什么顺序、小说列不列都在这里决定，两端一样。
 * [read] 从电脑服务、手机上的文件夹或已下载的里面读出来，按文件名排好，不用管别的；读不到时抛异常。
 */
class Folders(
    /** 用户给这个库选的排序 */
    private val sortOf: (Root) -> SortOrder,
    /** 这个库要不要列出小说 */
    private val showsBooks: (Root) -> Boolean = { true },
    private val read: suspend (Root, path: String) -> Listing,
) {
    /** 照用户选的排序 */
    suspend fun list(root: Root, path: String): Listing = arrange(root, read(root, path), sortOf(root))

    /** 不管用户选的排序，按文件名从前往后 */
    suspend fun byName(root: Root, path: String): Listing = arrange(root, read(root, path), SortOrder())

    /** 别处读来的列表，也照这里的规矩整理 */
    suspend fun arrange(root: Root, l: Listing, byName: Boolean = false): Listing = arrange(root, l, if (byName) SortOrder() else sortOf(root))

    private suspend fun arrange(root: Root, l: Listing, order: SortOrder): Listing = withContext(Dispatchers.Default) { // 上万个文件排序要上百毫秒，不能占着界面线程
        shown(root, if (order == SortOrder()) l else l.sorted(order))
    }

    /** 说明之类的小文本单独放；关掉了「显示小说」的库不列小说 */
    private fun shown(root: Root, l: Listing): Listing {
        if (showsBooks(root)) return l.items.partition { it.isNote }.let { (notes, rest) -> l.copy(items = rest, notes = notes) }
        val (books, rest) = l.items.partition { it.isBook }
        return l.copy(items = rest, hiddenBooks = books.count { !it.isNote })
    }
}
