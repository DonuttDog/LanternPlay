package app.remoteplayer.data

import kotlinx.serialization.Serializable

/**
 * 看图看到哪一张（[index] 从 0 开始，[count] 是当时的总张数）。
 * [before] 是点开别的图之前看到的那张，-1 表示没有：误点一张缩略图后还能回得去，往后翻过几张就不留了
 */
@Serializable
data class ReadSpot(val path: String, val index: Int, val count: Int, val updated: Long, val before: Int = -1)

/** 没看完的一个视频 */
data class Watching(val root: Root, val path: String, val positionMs: Long, val durationMs: Long, val updated: Long) {
    /** 看过 3% 以上、又没看完，才列进继续看 */
    val unfinished: Boolean get() = durationMs > 0 && positionMs > durationMs * 0.03 && positionMs < durationMs * 0.95
}

/**
 * 看完一集后，同一个文件夹里接着该看的那一集。[time] 是看完上一集的时间。
 * [after]：没连上电脑时看完的那一集。那时只看得到下载好的，[path] 可能不是真的下一集，也可能是空的；连上后照完整的列表重算
 */
@Serializable
data class NextUp(val path: String, val time: Long, val after: String? = null)
