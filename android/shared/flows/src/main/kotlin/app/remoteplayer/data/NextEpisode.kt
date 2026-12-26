package app.remoteplayer.data

import app.remoteplayer.util.Format
import app.remoteplayer.util.Series
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 看完了一集：记下这个文件夹里接着该看哪一集，首页和文件夹页用。[list] 照用户选的排序列出一个文件夹；列不出来、不用记的为 null */
class NextEpisode(private val scope: CoroutineScope, private val records: HistoryStore, private val list: suspend (Root, folder: String) -> Listing?) {
    /** 刚看完的那个（放完和接着换下一个会各记一次） */
    private var finishedKey = ""
    private var finishedAt = 0L

    fun finished(root: Root, path: String) {
        val now = System.currentTimeMillis()
        val key = root.itemKey(path)
        if (key == finishedKey && now - finishedAt < 60_000) return
        finishedKey = key; finishedAt = now
        val mark = records.mark()
        scope.launch {
            val folder = Format.parentOf(path)
            val l = list(root, folder) ?: return@launch
            if (records.clearedSince(mark, root, path)) return@launch // 列文件夹的时候清掉了记录
            // 离线时列出来的只有下载好的，接不上的等连上电脑再算
            records.setNextUp(root, folder, nextIn(l, path), now, after = path.takeIf { l.offline })
        }
    }

    /** 连上电脑后，离线时看完的那些照完整的列表重算 */
    suspend fun settle() {
        for ((key, n) in records.history.nextUp) {
            val after = n.after ?: continue
            val root = Root.of(key.substringBefore(':'))
            val folder = key.substringAfter(':')
            val l = list(root, folder) ?: continue
            // 又断了，或者这期间又看完了别的一集、清掉了记录：不动
            if (l.offline || records.history.nextUp[key] != n) continue
            records.setNextUp(root, folder, nextIn(l, after), n.time)
        }
    }

    private fun nextIn(l: Listing, path: String) = Series.of(l.items.filter { it.isVideo }.map { it.path })?.next(path)
}
