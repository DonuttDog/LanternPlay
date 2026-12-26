package app.remoteplayer.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.net.Route
import java.io.File
import java.util.TreeSet

/**
 * 不在家时播放过的视频、歌曲存在手机上（cache/stream），往回拖、重看、网络断一下都不用重新下载。
 * - 只存从电脑直接读的原文件；转码流、已下载的、本机的、在家（局域网）时的都不存。
 * - 私密库的不存；某个库设为私密时，它以前存下的删掉。
 * - 键是「库:路径:大小:修改时间」，电脑上的文件改了就不会读到旧的。
 * - 总量满了删最久没用到的；上限在 设置 → 远程访问 里改，0 = 不缓存。
 */
@OptIn(UnstableApi::class)
class StreamCache(context: Context, dir: File, limitBytes: Long) {
    private val evictor = LruEvictor(limitBytes)
    val cache: SimpleCache = SimpleCache(dir, evictor, StandaloneDatabaseProvider(context))

    val limitBytes get() = evictor.maxBytes

    /** 改上限：调小时马上删到新上限以内 */
    fun setLimit(bytes: Long) = synchronized(cache) {
        evictor.maxBytes = bytes
        evictor.trim(cache)
    }

    /** 删掉这些库的缓存（库变成私密时） */
    fun removeRoots(isGone: (String) -> Boolean) {
        cache.keys.filter { isGone(it.substringBefore(':')) }.forEach(cache::removeResource)
    }

    fun clear() = cache.keys.toList().forEach(cache::removeResource)

    fun bytes(): Long = cache.cacheSpace

    companion object {
        /** 设置里可选的上限（MB），0 = 不缓存 */
        val CHOICES = listOf(0, 512, 1024, 2048, 4096)

        /**
         * 这一项要不要存进缓存：要存就返回缓存键，不存返回 null。
         * [url] 是播放地址，[route] 是当前连电脑的线路（null = 没连上）。
         */
        fun keyFor(root: Root, file: FileEntry, url: String, route: Route?, private: Boolean, limitBytes: Long): String? = when {
            limitBytes <= 0 || private || root.isLocal -> null
            route == null || route == Route.LAN -> null
            !url.startsWith("http") || "/api/stream" !in url -> null // 转码流、手机上的文件
            // 从「最近」「收藏」打开的可能没带大小和时间：认不出文件改没改过，不存，免得读到旧的
            file.size <= 0 || file.mtime <= 0 -> null
            else -> "${root.key}:${file.path}:${file.size}:${file.mtime}"
        }
    }
}

/** 和 Media3 自带的 LeastRecentlyUsedCacheEvictor 一样按最近使用删，但上限可以改 */
@OptIn(UnstableApi::class)
private class LruEvictor(@Volatile var maxBytes: Long) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { a, b ->
        if (a.lastTouchTimestamp != b.lastTouchTimestamp) a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp) else a.compareTo(b)
    }
    private var size = 0L

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() {}
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != androidx.media3.common.C.LENGTH_UNSET.toLong()) evict(cache, length)
    }
    override fun onSpanAdded(cache: Cache, span: CacheSpan) { spans.add(span); size += span.length; evict(cache, 0) }
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) { spans.remove(span); size -= span.length }
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) { onSpanRemoved(cache, oldSpan); onSpanAdded(cache, newSpan) }

    fun trim(cache: Cache) = evict(cache, 0)

    private fun evict(cache: Cache, need: Long) {
        while (size + need > maxBytes && spans.isNotEmpty()) cache.removeSpan(spans.first())
    }
}
