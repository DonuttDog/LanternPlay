package app.remoteplayer

import app.remoteplayer.data.History
import app.remoteplayer.data.HistoryScope
import app.remoteplayer.data.HistoryStorage
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.RecentEntry

/** 记录存在内存里，测试用 */
class MemoryRecords : HistoryStorage {
    override var history = History()
    var recents = listOf<RecentEntry>()
    override fun edit(slow: Boolean, f: (History) -> History) { history = f(history) }
    override fun dropRecents(music: Boolean, scope: HistoryScope) { recents = recents.filterNot { (it.type == MediaType.AUDIO) == music && scope.covers(it.root, it.path) } }
    override fun takeRecents(which: (String, String) -> Boolean) = recents.filter { which(it.root, it.path) }.also { recents = recents - it.toSet() }
    override fun dropQueue() {}
    override fun dropBroken() {}
    override fun forget(rootKey: String) {}
}
