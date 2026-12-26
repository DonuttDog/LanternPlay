package app.remoteplayer.util

import kotlin.random.Random

/**
 * 洗牌式随机：每一轮把全部曲目打乱后依次播放，一轮内不重复、不遗漏。
 * - first：这一轮必须从某首开始（用户点了某首歌时）。
 * - avoidFirst：新一轮的第一首不能是它（上一轮的最后一首），避免连着听两遍。
 */
object Shuffle {
    fun order(n: Int, first: Int? = null, avoidFirst: Int? = null, random: Random = Random.Default): List<Int> {
        if (n <= 0) return emptyList()
        val rest = (0 until n).filter { it != first }.toMutableList()
        rest.shuffle(random)
        val out = if (first != null && first in 0 until n) mutableListOf(first).apply { addAll(rest) } else rest
        if (first == null && avoidFirst != null && n > 1 && out[0] == avoidFirst) {
            // 和后面随机一个位置交换
            val j = 1 + random.nextInt(n - 1)
            out[0] = out[j].also { out[j] = out[0] }
        }
        return out
    }
}
