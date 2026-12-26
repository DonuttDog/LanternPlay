package app.remoteplayer.data

import java.util.concurrent.ConcurrentHashMap

/** 媒体库卡片上放什么画面：从库里挑几样真实的内容，不用先看过才有 */
object LibraryPreview {
    data class Pick(val type: MediaType, val path: String, val name: String)

    /** 最多翻这么多个文件夹 */
    private const val FOLDERS = 5
    /** 最多挑几样（一格书架大约放得下十本） */
    const val PICKS = 12

    /**
     * [list] 列出一个文件夹。先每个文件夹各取一样，画面才不重复，不够再补同一个文件夹里的。
     * [kind] 是库里主要的一类；混着放的为 null，小说没有画面，有别的就不选它。
     */
    suspend fun of(kind: MediaType?, list: suspend (String) -> Listing): List<Pick> {
        val queue = ArrayDeque(listOf(""))
        val found = mutableListOf<List<Pick>>()
        var seen = 0
        while (queue.isNotEmpty() && seen < FOLDERS) {
            val l = list(queue.removeFirst())
            seen++
            found += l.items.filter { kind == null || it.type == kind }.map { Pick(it.type, it.path, it.name) }
            queue += l.folders.map { it.path }
        }
        // 库的最外层直接放着文件时，它们不算「同一个文件夹里的」
        val first = found.flatMapIndexed { i, l -> if (i == 0) l.take(3) else l.take(1) }
        val all = (first + found.flatten()).distinctBy { it.path }
        return all.filter { it.type != MediaType.BOOK }.ifEmpty { all }.take(PICKS)
    }

    private class Picked(val counts: List<Int>, val picks: List<Pick>)
    private val picked = ConcurrentHashMap<String, Picked>()

    /** 这个库上次挑好的；没有时为空 */
    fun last(root: Root): List<Pick> = picked[root.key]?.picks.orEmpty()

    /** 挑好记住，库里的数量没变就不再挑。没读到时还用上次的 */
    suspend fun of(root: Root, c: Counted, list: suspend (String) -> Listing): List<Pick> {
        val counts = countsOf(c)
        picked[root.key]?.let { if (it.counts == counts) return it.picks }
        val new = try { of(c.kind, list) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; return last(root) }
        if (new.isEmpty()) picked.remove(root.key) else picked[root.key] = Picked(counts, new)
        return new
    }

    /** 数量变了说明库里加了或删了东西 */
    fun countsOf(c: Counted): List<Int> = listOf(c.videos, c.songs, c.images, c.books, c.folders)
}
