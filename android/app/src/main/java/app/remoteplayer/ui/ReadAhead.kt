package app.remoteplayer.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * 看图时预先取后面几张：近的先取，一次一张，不和正在看的那张抢网速。翻页后换成新的顺序，
 * 正在取的那张照样取完（多半马上就要看到，取到一半扔掉白费流量）。[fetch] 返回取到了没有。
 */
class ReadAhead(private val count: Int, private val fetch: suspend (Int) -> Boolean) {
    private val want = MutableStateFlow<List<Int>>(emptyList())

    /** 现在看的是第 [i] 张，而且它已经显示出来了 */
    fun at(i: Int) { want.value = order(i, count) }

    /** 一直跑到取消为止 */
    suspend fun run() {
        val done = HashSet<Int>()
        while (true) {
            val now = want.first { l -> l.any { it !in done } }
            // 没取到的等翻页后再试
            val failed = HashSet<Int>()
            while (want.value === now) {
                val next = now.firstOrNull { it !in done && it !in failed } ?: break
                if (fetch(next)) done += next else failed += next
            }
            if (failed.isNotEmpty() && want.value === now) want.first { it !== now }
        }
    }

    companion object {
        fun order(at: Int, count: Int): List<Int> = listOf(at + 1, at + 2, at + 3, at - 1).filter { it in 0 until count }
    }
}
