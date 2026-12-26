package app.remoteplayer.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.remoteplayer.net.Api
import app.remoteplayer.util.Format
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegMediaSourceFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory

/**
 * 创建带 FFmpeg 扩展（NextLib）的 ExoPlayer：
 * - 解码：系统/硬件解码优先，不支持的编码（AC3、DTS、APE、WMA…）自动退回 FFmpeg 软解。
 * - 解封装：ExoPlayer 不认识的容器（wmv、rmvb、ape…）交给 FFmpeg 解封装。
 */
@OptIn(UnstableApi::class)
object PlayerFactory {
    /** 交给 FFmpeg 解封装的扩展名 */
    private val ffmpegContainers = setOf("wmv", "asf", "wma", "rm", "rmvb", "ape", "wv", "dsf", "aif", "aiff", "m2ts", "mpeg", "mpg", "alac")

    /** [cache]：不在家时的播放缓存（见 [StreamCache]）；带缓存键的媒体项经过它。[onBytes]：从电脑收到了这么多字节（在下载线程上调用） */
    fun create(context: Context, api: Api, onBytes: (Int) -> Unit = {}, cache: () -> StreamCache?): ExoPlayer {
        val http = OkHttpDataSource.Factory(api.client).setTransferListener(object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = onBytes(bytesTransferred)
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
        })
        val dataSource = DefaultDataSource.Factory(context, http)
        val cached = { c: StreamCache ->
            DefaultMediaSourceFactory(
                CacheDataSource.Factory().setCache(c.cache).setUpstreamDataSourceFactory(http)
                    // 缓存读写出错时直接从电脑读，不让播放失败
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
            ).setLoadErrorHandlingPolicy(NetRetry)
        }
        val renderers = NextRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            // 倍速交给系统 AudioTrack 处理：按下就立刻变速。默认做法要先把已处理好的几百毫秒声音放完才生效，
            // 画面跟着声音时钟走，按住倍速时会先顿一下再突然加速
            .setEnableAudioTrackPlaybackParams(true)
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(RoutingFactory(DefaultMediaSourceFactory(dataSource).setLoadErrorHandlingPolicy(NetRetry), FfmpegMediaSourceFactory(dataSource)) { cache()?.let(cached) })
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }

    /** 断线后怎么重试（次数、间隔用 Media3 默认的：缓冲还没放完就一直试） */
    internal object NetRetry : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            delay(info.loadEventInfo.dataSpec.uri.path, info.exception, super.getRetryDelayMsFor(info))

        fun delay(path: String?, e: Throwable, normal: Long): Long = when {
            // 转码流不能从断的地方接：默认会从这条流的开头重放，画面跳回很久以前。报错给 Playback，由它从现在的位置重新转
            path?.endsWith("/api/transcode") == true -> C.TIME_UNSET
            // 等到超时的连接已经没用了，OkHttp 要过一秒才认得出来，马上重试还会用它
            normal != C.TIME_UNSET && generateSequence(e) { it.cause }.any { it is java.net.SocketTimeoutException } -> maxOf(normal, 1500)
            else -> normal
        }
    }

    private class RoutingFactory(
        private val default: DefaultMediaSourceFactory,
        private val ffmpeg: FfmpegMediaSourceFactory,
        private val cachedFactory: () -> DefaultMediaSourceFactory?,
    ) : MediaSource.Factory {
        /** 第一次用到时才建（建缓存要扫一遍缓存目录）；缓存关着时不建，打开后下一项起生效 */
        private var cachedMemo: DefaultMediaSourceFactory? = null
        private fun cached() = cachedMemo ?: cachedFactory()?.also { cachedMemo = it }
        override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider): MediaSource.Factory = apply { default.setDrmSessionManagerProvider(p) }
        override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy): MediaSource.Factory = apply { default.setLoadErrorHandlingPolicy(p) }
        override fun getSupportedTypes(): IntArray = default.supportedTypes
        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            val uri = mediaItem.localConfiguration?.uri
            val transcoded = uri?.path?.contains("/api/transcode") == true
            val ext = Format.ext(mediaItem.mediaId.ifEmpty { uri?.getQueryParameter("path") ?: "" })
            return when {
                !transcoded && ext in ffmpegContainers -> ffmpeg.createMediaSource(mediaItem) // FFmpeg 解封装的不走缓存
                mediaItem.localConfiguration?.customCacheKey != null -> (cached() ?: default).createMediaSource(mediaItem)
                else -> default.createMediaSource(mediaItem)
            }
        }
    }
}
