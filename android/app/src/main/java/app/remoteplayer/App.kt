package app.remoteplayer

import android.app.Application
import android.content.Context
import app.remoteplayer.data.FreshFeed
import app.remoteplayer.data.MediaEvents
import app.remoteplayer.data.MediaEventsHost
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextEpisode
import app.remoteplayer.data.PrivateActions
import app.remoteplayer.data.PrivateHost
import app.remoteplayer.data.ProgressSync
import app.remoteplayer.data.Records
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.startTexts
import app.remoteplayer.text.AppWords
import app.remoteplayer.text.Words
import app.remoteplayer.download.DownloadKeeper
import app.remoteplayer.download.Downloads
import app.remoteplayer.download.FollowRules
import app.remoteplayer.download.Following
import app.remoteplayer.library.LocalLibraries
import app.remoteplayer.library.LocalThumbFetcher
import app.remoteplayer.library.MediaRepo
import app.remoteplayer.lyrics.LyricDisplay
import app.remoteplayer.net.Api
import app.remoteplayer.net.Discovery
import app.remoteplayer.net.RetryImages
import app.remoteplayer.net.TailnetClient
import app.remoteplayer.novel.NovelSpeech
import app.remoteplayer.novel.StuckRegex
import app.remoteplayer.playback.Playback
import app.remoteplayer.playback.StreamCache
import app.remoteplayer.storage.CacheDirs
import app.remoteplayer.storage.External
import app.remoteplayer.storage.LocalStore
import app.remoteplayer.storage.Privacy
import app.remoteplayer.storage.PrivateCacheKeep
import app.remoteplayer.storage.Settings
import app.remoteplayer.update.UpdateHost
import app.remoteplayer.update.Updater
import app.remoteplayer.storage.AppLanguage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

class App : Application(), SingletonImageLoader.Factory {
    lateinit var settings: Settings; private set
    lateinit var language: AppLanguage; private set
    lateinit var api: Api; private set
    lateinit var store: LocalStore; private set
    val novels get() = store.novels
    val privateStore get() = store.shelf
    lateinit var local: LocalLibraries; private set
    lateinit var repo: MediaRepo; private set
    lateinit var playback: Playback; private set
    lateinit var speech: NovelSpeech; private set
    lateinit var privacy: Privacy; private set
    /** 设为私密、取消、改私密库的开关、移除库 */
    lateinit var privateActions: PrivateActions; private set
    lateinit var tailnet: TailnetClient; private set
    lateinit var downloads: Downloads; private set
    lateinit var fresh: FreshFeed; private set
    lateinit var following: Following; private set
    lateinit var nextEpisode: NextEpisode; private set
    /** 「打开了」「放完了」都告诉它 */
    lateinit var events: MediaEvents; private set
    /** 视频看到哪，和电脑同步 */
    lateinit var progress: ProgressSync; private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        startTexts(this)
        Words.current = AppWords
        Records.log = { android.util.Log.w("RemotePlayer", it) }
        settings = Settings(this)
        language = AppLanguage(this, settings).also { it.start() }
        privacy = Privacy(this)
        api = Api(settings)
        store = LocalStore(this, { privacy.now }) { music -> !(if (music) settings.noMusicHistory.value else settings.noVideoHistory.value) }
        store.records.movePrivateOut()
        privacy.clearCache = { inBackground(::clearPrivateCache) }
        privateActions = PrivateActions(privacy, store.records, PhonePrivateHost())
        // 刚启动一定是锁着的：上次如果在解锁状态下被杀掉（划掉、系统回收、重启），这里补上锁时该做的清理
        privacy.expireCache(locked = true)
        local = LocalLibraries(this)
        downloads = Downloads(this, api, settings)
        downloads.onActive = { DownloadKeeper.start(this) }
        following = Following(this, api, downloads)
        following.guess = { root, folder -> FollowRules.guessAnchor(root.key, folder, store.history.positions, store.data.value.recents) }
        downloads.onUserRemoved = { following.removedByUser(it) }
        downloads.onUserWanted = { root, paths -> following.wantedByUser(root, paths) }
        store.records.onVideoCleared = { scope -> following.forgetHistory { scope.covers(it, "") } }
        // 手机上的文件夹没有「新加的」；私密库的不问，打开了什么也不告诉电脑
        fresh = FreshFeed(api, { !(if (it == MediaType.AUDIO) settings.noMusicHistory.value else settings.noVideoHistory.value) }) { !it.isLocal && !External.isExternal(it.key) && !privacy.isPrivate(it) }
        repo = MediaRepo(this, api, local, downloads, settings, privacy::isPrivate, store::sortOf, showsBooks = { it.key !in settings.novelHiddenRoots.value })
        speech = NovelSpeech(this, settings, novels)
        settings.restoreLibraries()
        val mainScope = MainScope()
        nextEpisode = NextEpisode(mainScope, store.records) { root, folder ->
            // 从别的 App 打开的文件，不知道旁边还有什么
            if (External.isExternal(root.key)) null else runCatching { repo.list(root, folder) }.getOrNull()
        }
        events = MediaEvents(store.records, store.rules, nextEpisode, PhoneEventsHost(), fresh::opened)
        progress = ProgressSync(api, store.records, store.rules, events, retries = true)
        // 连上电脑：补传离线时看的，离线看完的重算下一集
        mainScope.launch { api.connection.link.collect { if (it != null && store.history.unsynced.isNotEmpty()) progress.sendUnsynced() } }
        mainScope.launch { api.connection.link.collect { if (it != null) nextEpisode.settle() } }
        playback = Playback(this, api, repo, settings, store, privacy, events, progress) { streamCache }
        watchNetwork()
        playback.connect()
        LyricDisplay.start(this, playback, privacy, settings)
        Updater.start(PhoneUpdateHost())
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        language.sync()
    }

    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /**
     * 小说里写得太慢的规则超时后，安卓没有办法让它停下，会一直算到 App 关闭。退到后台一分钟后，没在播放也没在下载，
     * 就退出进程，和系统回收后台 App 一样：回来时从原来的页面接着看。记录都在 15 秒内存好了。
     */
    private val quitIfStuck: Runnable = object : Runnable {
        override fun run() {
            if (!StuckRegex.any()) return
            if (playback.ui.value.isPlaying || speech.now.value?.playing == true || downloads.status.value.running) { main.postDelayed(this, 60_000); return }
            android.util.Log.i("RemotePlayer", "小说规则还在后台算，退出进程")
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    /** Wi-Fi ↔ 流量切换时重新选路（局域网 / 远程） */
    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        api.connection.phoneHasIpv6 = {
            runCatching {
                cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.any { la ->
                    val a = la.address
                    a is java.net.Inet6Address && !a.isLinkLocalAddress && !a.isSiteLocalAddress &&
                        !a.isLoopbackAddress && (a.address[0].toInt() and 0xe0) == 0x20
                }
            }.getOrNull()
        }
        api.connection.discover = { Discovery.scan(this) }
        tailnet = TailnetClient(this, settings)
        api.connection.tailnetBases = { port -> tailnet.bases(port) }
        api.connection.tailnetProblem = { tailnet.problem() }
        // 组网连上时：如果现在没连上电脑（不在家），马上重新选路
        tailnet.onConnected = { if (api.connection.link.value == null) api.connection.invalidate() }
        tailnet.startIfEnabled()
        tailnet.followLink(api.connection.link)
        // 回到前台：连不上电脑有一阵了就马上再找；被系统暂停的下载接着下
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                main.removeCallbacks(quitIfStuck)
                api.connection.onForeground()
                downloads.kick()
            }
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                main.removeCallbacks(quitIfStuck)
                if (StuckRegex.any()) main.postDelayed(quitIfStuck, 60_000)
            }
        })
        var last: android.net.Network? = null
        cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                if (network != last) { last = network; api.connection.networkChanged() }
                downloads.kick(force = true)
            }
            // 从计流量变成不计流量（连上 Wi-Fi）时，等 Wi-Fi 的下载接着下。
            // 这个回调在信号强弱变化时也会频繁触发，所以只看「计不计流量」有没有变
            var unmetered: Boolean? = null
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                val now = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                if (now != unmetered) { unmetered = now; if (now) downloads.kick(force = true) }
            }
            override fun onLost(network: android.net.Network) {
                if (network == last) { last = null; api.connection.networkChanged() }
            }
        })
    }

    /** 不在家时的播放缓存；上限设成 0 时为 null（不建） */
    val streamCache: StreamCache?
        get() = if (settings.streamCacheMb.value <= 0) null else streamCacheInstance

    private val streamCacheInstance by lazy {
        StreamCache(this, cacheDir.resolve(CacheDirs.STREAM), settings.streamCacheMb.value * 1024L * 1024)
    }

    /** 改播放缓存上限；改成 0 时删光 */
    fun setStreamCacheMb(mb: Int) {
        settings.streamCacheMb.set(mb)
        if (mb <= 0) playback.dropCache()
        java.util.concurrent.Executors.newSingleThreadExecutor().execute {
            runCatching { if (mb <= 0) streamCacheInstance.clear() else streamCacheInstance.setLimit(mb * 1024L * 1024) }
        }
    }

    /** 缩略图、封面：走同一个带令牌的 OkHttp 客户端，磁盘缓存 200 MB */
    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader(thumbCache)

    /** 看图时的整张图片单独缓存 500 MB，看漫画不会把列表里的缩略图挤掉 */
    val fullImages: ImageLoader by lazy { imageLoader(fullCache) }

    private fun diskCache(dir: String, mb: Long) = DiskCache.Builder().directory(cacheDir.resolve(dir)).maxSizeBytes(mb * 1024 * 1024).build()
    private val thumbCache by lazy { diskCache("thumbs", 200) }
    private val fullCache by lazy { diskCache("images", 500) }
    /** 私密库的缩略图和图片单独放，可以按「保留方式」整个删掉（见 [PrivateCacheKeep]） */
    private val privateCache by lazy { diskCache(CacheDirs.PRIVATE_IMAGES, 300) }

    /** 两个加载器共用内存缓存，翻回来的图片不用重新解码 */
    private val memoryCache by lazy { MemoryCache.Builder().maxSizePercent(this, 0.2).build() }

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    private fun imageLoader(normal: DiskCache): ImageLoader {
        val sharing = coil3.network.DeDupeConcurrentRequestStrategy()
        return ImageLoader.Builder(this)
            .components {
                add(RetryImages())
                // 看图时翻页器和预取常常同时要同一张：只下一次
                add(OkHttpNetworkFetcherFactory(callFactory = { api.client }, concurrentRequestStrategy = { sharing }))
                add(LocalThumbFetcher.Factory(this@App))
                // 会动的 GIF / WebP
                if (android.os.Build.VERSION.SDK_INT >= 28) add(coil3.gif.AnimatedImageDecoder.Factory()) else add(coil3.gif.GifDecoder.Factory())
            }
            .memoryCache { memoryCache }
            .diskCache { PrivateRouting(normal) }
            .crossfade(true)
            .build()
    }

    /** 按缓存键（图片地址里的 root=）把私密库的图片放进 [privateCache]，其它的放进 [normal] */
    private inner class PrivateRouting(private val normal: DiskCache) : DiskCache by normal {
        private fun of(key: String): DiskCache {
            val root = runCatching { android.net.Uri.parse(key).getQueryParameter("root") }.getOrNull()
            return if (root != null && privacy.isPrivate(root)) privateCache else normal
        }
        override fun openSnapshot(key: String) = of(key).openSnapshot(key)
        override fun openEditor(key: String) = of(key).openEditor(key)
        override fun remove(key: String) = of(key).remove(key)
    }

    /** 手机上缓存占用的空间（字节）；[privateOnly] 只算私密库的图片 */
    fun cacheBytes(privateOnly: Boolean = false): Long =
        (if (privateOnly) listOf(cacheDir.resolve(CacheDirs.PRIVATE_IMAGES), cacheDir.resolve(CacheDirs.PRIVATE_LOCAL)) else listOf(cacheDir))
            .sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }

    /** 删除私密库的图片缓存（内存里的也清掉，锁上后不会再显示出来） */
    fun clearPrivateCache() {
        privateCache.clear()
        memoryCache.clear()
        cacheDir.resolve(CacheDirs.PRIVATE_LOCAL).deleteRecursively()
    }

    private fun inBackground(f: () -> Unit) = java.util.concurrent.Executors.newSingleThreadExecutor().let { e -> e.execute { runCatching(f) }; e.shutdown() }

    private inner class PhoneUpdateHost : UpdateHost {
        override val api get() = this@App.api
        override val settings get() = this@App.settings
        override fun busy() = playback.ui.value.isPlaying || playback.willResume || speech.now.value?.playing == true || downloads.status.value.running
        override fun pauseAll() { playback.pause(); speech.pause() }
    }

    private inner class PhoneEventsHost : MediaEventsHost {
        override fun addRecent(root: Root, path: String, name: String, type: MediaType) =
            store.addRecent(root, path, name, folder = type == MediaType.AUDIO)
        override fun videoPlayed(root: Root, path: String, done: Boolean) = following.played(root, path, done)
    }

    /** 私密设置变了以后，手机上要处理的图片、队列和听书 */
    private inner class PhonePrivateHost : PrivateHost {
        override fun stopRecording(id: String) { playback.stopRecording(id); stopSpeech(id) }
        override fun dropPictures(private: Boolean) = if (!private) privacy.clearCache() else inBackground {
            // 设为私密时，它以前留在普通缓存里的图片也要清掉（普通缓存没法按库删，只能整个清）
            thumbCache.clear(); fullCache.clear(); memoryCache.clear()
            listOf("local-thumbs", "subs", MediaRepo.NOVELS).forEach { cacheDir.resolve(it).deleteRecursively() }
            // 播放缓存可以按库删：只删现在是私密的库
            if (cacheDir.resolve(CacheDirs.STREAM).exists()) streamCacheInstance.removeRoots { privacy.isPrivate(it) }
        }
        override fun saveQueue(private: Boolean) = playback.saveQueue()
        override fun leave(id: String) {
            playback.dropLibrary(id)
            stopSpeech(id)
            local.remove(id)
            following.unfollowAll { it.root == id }
        }
        override fun saveRecords() = store.flush()
        /** 听书停的时候会记位置，要在删记录之前停 */
        private fun stopSpeech(id: String) { if (speech.now.value?.root?.key == id) speech.stop() }
    }

    /**
     * 向电脑要一次媒体库列表，顺便清掉电脑上已经移除的私密库（只是比对几个编号）。
     * 返回电脑没列出来、又不能确定移除了的；连不上电脑时是空的，什么都不动。
     */
    suspend fun refreshLibraries(): List<String> {
        if (!settings.isPaired) return emptyList()
        val info = try { api.info() } catch (_: java.io.IOException) { return emptyList() } catch (_: kotlinx.serialization.SerializationException) { return emptyList() }
        if (!info.paired || info.outdated) return emptyList()
        settings.rememberLibraries(info.roots)
        return privateActions.clearRemoved(info, local.libs.value.map { it.id }.toSet(), downloads::keeps)
    }

    /** 清除缓存：图片（含私密库的）、不在家时的播放缓存、本机视频缩略图、字幕副本、看过的小说、更新包。播放记录、收藏等不受影响 */
    fun clearCaches() {
        thumbCache.clear()
        fullCache.clear()
        clearPrivateCache()
        if (cacheDir.resolve(CacheDirs.STREAM).exists()) streamCacheInstance.clear()
        listOf("local-thumbs", "subs", "updates", MediaRepo.NOVELS).forEach { cacheDir.resolve(it).deleteRecursively() }
    }

    companion object {
        private lateinit var instance: App
        fun get(): App = instance
        fun of(context: Context) = context.applicationContext as App
    }
}
