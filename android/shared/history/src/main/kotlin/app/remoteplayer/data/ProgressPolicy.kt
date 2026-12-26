package app.remoteplayer.data

/**
 * 有声书、播客、广播剧这类长音频记住听到哪，下次接着放；普通的歌每次从头放。
 * 只记在本机，不和视频的进度混在一起，也不同步。
 */
object LongAudio {
    /** 从多长开始算长音频。很少有歌超过一刻钟，有声书和播客一集多半在这以上 */
    const val MIN_MS = 15 * 60_000L

    fun isLong(durMs: Long) = durMs >= MIN_MS

    /** 听到 [posMs] 时该记的位置；null 表示不用记（不够长、刚开头、听完了），以前记的要去掉 */
    fun spot(posMs: Long, durMs: Long): Long? =
        posMs.takeIf { isLong(durMs) && ProgressPolicy.local(posMs, durMs) == ProgressPolicy.Local.KEEP }
}

/** 视频进度的共同规则：手机和电脑播放器用同一套（服务端只存不判断） */
object ProgressPolicy {
    /** 少于这个位置不记（刚打开就退出、拖回开头）：删掉已有的进度，但不算看完 */
    const val MIN_MS = 5_000L

    /** 看完：看过 90%，并且只剩不到 15 秒或 3%（长片留给片尾字幕） */
    fun finished(posMs: Long, durMs: Long): Boolean =
        durMs > 0 && posMs >= durMs * 9 / 10 && durMs - posMs <= maxOf(15_000L, durMs * 3 / 100)

    /** 本机看到 [posMs] 时怎么记 */
    enum class Local {
        /** 记下位置 */
        KEEP,
        /** 太靠前：删掉已有的进度，不算看完 */
        CLEAR,
        /** 看完了：删掉进度，算看完 */
        FINISHED,
    }

    fun local(posMs: Long, durMs: Long): Local = when {
        finished(posMs, durMs) -> Local.FINISHED
        posMs < MIN_MS -> Local.CLEAR
        else -> Local.KEEP
    }

    /** 合并别的设备同步来的进度的结果 */
    sealed interface Merge {
        /** 本地的更新（或一样新）：不动 */
        data object Keep : Merge
        /** 别处清掉了进度；[finished] 表示是看完了 */
        data class Clear(val finished: Boolean) : Merge
        /** 用别处的位置；[at] 是那条记录的时间 */
        data class Set(val posMs: Long, val durMs: Long, val at: Long) : Merge
    }

    /**
     * 合并电脑存的进度：比本地记录新才采用。[localAt] 是本地那条的时间（没有为 null），
     * [ageMs] 是电脑那条距今多久；posMs=0 时 [finished] 区分「看完了」和「只是清掉了」。
     */
    fun merge(localAt: Long?, posMs: Long, durMs: Long, ageMs: Long, finished: Boolean, now: Long): Merge {
        val at = now - ageMs.coerceAtLeast(0)
        return when {
            localAt != null && localAt >= at -> Merge.Keep
            posMs <= 0 -> Merge.Clear(finished)
            else -> Merge.Set(posMs, durMs, at)
        }
    }

    /** 只留最新的 [max] 条 */
    fun <K, V> newest(m: Map<K, V>, max: Int, at: (V) -> Long): Map<K, V> =
        if (m.size <= max) m else m.entries.sortedByDescending { at(it.value) }.take(max).associate { it.toPair() }
}
