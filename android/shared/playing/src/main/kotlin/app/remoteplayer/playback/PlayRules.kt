package app.remoteplayer.playback

import app.remoteplayer.text.*

/** 队列、正在放的和放到哪里，「撤销」用 */
data class QueueSnapshot(val queue: PlayQueue<QueueItem>, val folderName: String, val posMs: Long, val durMs: Long, val playing: Boolean) {
    /**
     * 撤销移出第 [i] 个。[after] 是刚移出后的队列，[now] 是现在的。
     * 返回要换成的队列；移出的是当时正在放的、之后也没换过别的，返回 null：整个回到这一刻，接着放它
     */
    fun undoRemove(i: Int, after: PlayQueue<QueueItem>, now: PlayQueue<QueueItem>): PlayQueue<QueueItem>? =
        if (queue.index == i && now.current?.uid == after.current?.uid) null else now.putBack(queue, i)
}

/** 按了「上一个」以后 */
sealed interface Previous {
    /** 从头放当前这个。[canReturn]：记着位置的那些，几秒内能回到刚才的地方 */
    data class Restart(val canReturn: Boolean) : Previous
    data class Go(val queue: PlayQueue<QueueItem>) : Previous
    /** 前面有，但现在一个都放不出来（全是视频，又看不到画面）：说一声，不动正在放的 */
    data object Blocked : Previous
}

/** 按了键、出了错以后该怎么办，手机和电脑播放器共用。只管判断，照着做是各端播放器的事 */
object PlayRules {
    /**
     * 歌曲放了 3 秒以上时先回到开头；[keeps]（放到哪记着的：视频和长音频）直接回上一个，不然放到哪就没了。
     * 正在放第一个时从头放它，不跳到最后一个。[restart] 为 false：滑动换歌，总是直接到上一个。
     * [ok] 说一个现在放不放得出来；[minMs] 是放到多远才值得记（ProgressPolicy.MIN_MS）
     */
    fun previous(q: PlayQueue<QueueItem>, posMs: Long, keeps: Boolean, minMs: Long, restart: Boolean = true, ok: (QueueItem) -> Boolean = { true }): Previous {
        if (!keeps && restart && posMs > 3000) return Previous.Restart(canReturn = false)
        return when {
            q.previous() == null -> Previous.Restart(canReturn = keeps && posMs >= minMs)
            else -> q.previous(ok)?.let { Previous.Go(it) } ?: Previous.Blocked
        }
    }

    /** 连着放不了几个就停：最多 5 个，队列更短时放不了一轮就停 */
    fun shouldStop(failures: Int, queueSize: Int) = failures >= minOf(5, queueSize)

    /**
     * 队列从 [before] 编辑成 [after] 以后的列表名。私密的被拿掉、那个库的一个都不剩时，名字可能就是它那个文件夹的，不留；
     * 撤销时由 [QueueSnapshot] 带回来
     */
    fun nameAfter(name: String, before: PlayQueue<QueueItem>, after: PlayQueue<QueueItem>, isPrivate: (QueueItem) -> Boolean): String {
        val left = after.items.mapTo(HashSet()) { it.root.key }
        return if (before.without(after) { it.uid }.any { isPrivate(it) && it.root.key !in left }) MIXED_QUEUE else name
    }

    /** 加进队列后的提示 */
    fun added(titles: List<String>, next: Boolean): String {
        val one = titles.singleOrNull()
        return when {
            one != null -> if (next) say(Say.PLAYS_NEXT, one) else say(Say.ADDED_TO_THE_QUEUE, one)
            else -> if (next) sayN(SayN.ITEMS_PLAY_NEXT, titles.size, titles.size) else sayN(SayN.ADDED_ITEMS_TO_THE_QUEUE, titles.size, titles.size)
        }
    }
}
