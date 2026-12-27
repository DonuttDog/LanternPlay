package app.remoteplayer.storage

import app.remoteplayer.data.Library
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.Repeat
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.icerock.moko.resources.StringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 断点续播的默认行为 */
enum class ResumeMode(private val titleText: StringResource) {
    RESUME_WITH_TOAST(MR.strings.resume_and_offer_to_start_over),
    ASK(MR.strings.ask_every_time),
    ALWAYS_START(MR.strings.always_start_from_the_beginning);

    val title get() = tr(titleText)
}

/** 不在局域网时的视频画质 */
enum class RemoteQuality(private val titleText: StringResource, private val summaryText: StringResource) {
    AUTO(MR.strings.auto, MR.strings.starts_in_original_quality_if_it),
    ORIGINAL(MR.strings.always_original, MR.strings.no_conversion_best_quality_if_your_home),
    SAVER(MR.strings.always_720p_to_save_data, MR.strings.the_pc_converts_to_720p_about_2_5_mbps);

    val title get() = tr(titleText)
    val summary get() = tr(summaryText)
}

/** 外观 */
enum class ThemeMode(private val titleText: StringResource) {
    DARK(MR.strings.dark), LIGHT(MR.strings.light), SYSTEM(MR.strings.follow_system);

    val title get() = tr(titleText)
}

/** 播放方式：界面上是一个按钮轮着切换。名字会存盘，不要改 */
enum class PlayMode(private val titleText: StringResource, val shuffle: Boolean, val repeat: Repeat) {
    SEQUENTIAL(MR.strings.play_in_order, false, Repeat.OFF),
    LOOP_ALL(MR.strings.repeat_all, false, Repeat.ALL),
    LOOP_ONE(MR.strings.repeat_one, false, Repeat.ONE),
    SHUFFLE(MR.strings.shuffle, true, Repeat.ALL);

    val title get() = tr(titleText)

    companion object {
        fun of(q: PlayQueue<*>) = if (q.shuffle) SHUFFLE else entries.first { !it.shuffle && it.repeat == q.repeat }
    }
}

/** 放视频时屏幕的方向 */
enum class VideoOrientation(private val titleText: StringResource) {
    FOLLOW(MR.strings.follow_the_phone), AUTO(MR.strings.match_the_video), PORTRAIT(MR.strings.always_portrait), LANDSCAPE(MR.strings.always_landscape);

    val title get() = tr(titleText)
}

/** 用 SharedPreferences 保存的设置，每项都暴露为 StateFlow 供界面观察。 */
class Settings(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    inner class Pref<T>(private val key: String, default: T, private val read: (String, T) -> T, private val write: SharedPreferences.Editor.(String, T) -> Unit) {
        private val flow = MutableStateFlow(read(key, default))
        val value: T get() = flow.value
        val state: StateFlow<T> = flow.asStateFlow()
        fun set(v: T) {
            flow.value = v
            sp.edit { write(key, v) }
        }
    }

    /** 这次打开之前就存过设置：是在用的，不是新装的 */
    val usedBefore = sp.all.isNotEmpty()

    private fun str(k: String, d: String) = Pref(k, d, { key, def -> sp.getString(key, def) ?: def }, { key, v -> putString(key, v) })
    private fun bool(k: String, d: Boolean) = Pref(k, d, { key, def -> sp.getBoolean(key, def) }, { key, v -> putBoolean(key, v) })
    private fun int(k: String, d: Int) = Pref(k, d, { key, def -> sp.getInt(key, def) }, { key, v -> putInt(key, v) })
    private inline fun <reified E : Enum<E>> enum(k: String, d: E) =
        Pref(k, d, { key, def -> runCatching { enumValueOf<E>(sp.getString(key, def.name)!!) }.getOrDefault(def) }, { key, v -> putString(key, v.name) })

    // 连接
    val serverUrl = str("serverUrl", "")
    val serverName = str("serverName", "")
    val token = str("token", "")

    // 远程访问
    /** 电脑 HTTPS 证书的 SHA-256 指纹（局域网配对时记下，之后只信任它） */
    val certFingerprint = str("certFingerprint", "")
    val remotePort = int("remotePort", 8688)
    /** 电脑上报的公网地址（IPv6、IPv4、动态域名），换行分隔 */
    val remoteHosts = str("remoteHosts", "")
    /** 用户填的地址（Tailscale 等组网地址或自己的域名），换行分隔 */
    val customHosts = str("customHosts", "")
    /** 内置组网（Tailscale）开关 */
    val tailnet = bool("tailnet", false)
    /** 电脑在内置组网里的地址，换行分隔 */
    val tailnetHosts = str("tailnetHosts", "")
    /** 不在局域网时的视频画质；旧版打开过「省流」的沿用为总是 720p */
    val remoteQuality = enum("remoteQuality", if (sp.getBoolean("remoteSaver", false)) RemoteQuality.SAVER else RemoteQuality.AUTO)
    /** 不在家时看图先取电脑压小的，放大再取原图 */
    val remoteSmallImages = bool("remoteSmallImages", true)
    /** 不在家时播放过的视频、歌曲最多在手机上存多少（MB），0 = 不存。见 StreamCache */
    val streamCacheMb = int("streamCacheMb", 1024)

    // 外观
    /** 界面语言，见 Lang.choices；空的表示还没定过，由 AppLanguage 定 */
    val language = str("language", "")
    val themeMode = enum("themeMode", ThemeMode.DARK)
    /** 减少动画：只保留必要的过渡，全部直接切换 */
    val reduceMotion = bool("reduceMotion", false)

    // 浏览
    val videoGrid = bool("videoGrid", false)
    /** 看图时点屏幕左右两侧翻页（中间显示/隐藏按钮） */
    val imageTapTurn = bool("imageTapTurn", true)
    /** 看图时音量键翻页（音量 - 下一页，音量 + 上一页） */
    val imageVolumeKeys = bool("imageVolumeKeys", false)
    // 小说
    private val lenient = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private inline fun <reified T> json(k: String, d: T) = Pref(
        k, d, { key, def -> sp.getString(key, null)?.let { runCatching { lenient.decodeFromString<T>(it) }.getOrNull() } ?: def },
        { key, v -> putString(key, lenient.encodeToString(v)) },
    )
    val novelStyle = json("novelStyle", app.remoteplayer.novel.NovelStyle())
    val novelLook = json("novelLook", app.remoteplayer.novel.NovelLook())
    /** 对所有书都生效的文本替换；只对一本书的在 NovelRecord 里 */
    val novelRules = json("novelRules", emptyList<app.remoteplayer.novel.TextRule>())
    val novelSpeech = json("novelSpeech", app.remoteplayer.storage.SpeechStyle())
    /** 哪些库不显示小说（库 ID）。0.16.0 记的是反过来的「novelRoots」（默认都不显示），不再用 */
    val novelHiddenRoots = json("novelHiddenRoots", emptySet<String>())

    /** 最近搜索词，换行分隔，最多 10 条 */
    val searchHistory = str("searchHistory", "")
    fun addSearch(q: String) {
        val t = q.trim(); if (t.isEmpty()) return
        searchHistory.set((listOf(t) + searchHistory.value.lines().filter { it.isNotBlank() && it != t }).take(10).joinToString("\n"))
    }

    // 视频
    val resumeMode = enum("resumeMode", ResumeMode.RESUME_WITH_TOAST)
    val videoAutoNext = bool("videoAutoNext", true)
    val videoMode = enum("videoMode", PlayMode.SEQUENTIAL)
    val videoOrientation = enum("videoOrientation", VideoOrientation.FOLLOW)
    val videoBackgroundAudio = bool("videoBackgroundAudio", false)
    /** 播放视频时回到桌面，自动缩成画中画小窗 */
    val videoAutoPip = bool("videoAutoPip", false)
    val speedStepDp = int("speedStepDp", 80)
    val speedLockDp = int("speedLockDp", 70)
    val seekStepSec = int("seekStepSec", 10)
    /** 按住倍速时的操作提示已经显示过几次（前几次才显示） */
    val speedHintShown = int("speedHintShown", 0)

    // 字幕外观
    val subSize = int("subSize", 2)
    val subColor = enum("subColor", app.remoteplayer.storage.SubtitleStyle.Color.WHITE)
    val subBack = enum("subBack", app.remoteplayer.storage.SubtitleStyle.Back.OUTLINE)
    val subBottomPct = int("subBottomPct", 8)
    /** 使用字幕文件自带的样式（ASS 特效字幕）；关闭时统一用上面的设置 */
    val subEmbedded = bool("subEmbedded", false)

    // 音乐
    val musicMode = enum("musicMode", PlayMode.LOOP_ALL)
    val lyricFontSp = int("lyricFontSp", 18)

    // ---- 歌词显示到 App 外 ----
    /** 桌面歌词（悬浮窗） */
    val desktopLyrics = bool("desktopLyrics", false)
    val desktopLyricsLocked = bool("desktopLyricsLocked", false)
    val desktopLyricsSp = int("desktopLyricsSp", 20)
    /** 旧版保存的悬浮窗位置（像素），-1 表示没有；第一次显示时换算成 [desktopLyricsYPermille] */
    val desktopLyricsY = int("desktopLyricsY", -1)
    /** 悬浮窗距屏幕顶部的位置（屏幕高度的千分之几），横竖屏切换后位置比例不变；-1 表示默认 */
    val desktopLyricsYPermille = int("desktopLyricsYPermille", -1)
    /** 打开留灯本身时也显示桌面歌词 */
    val desktopLyricsInApp = bool("desktopLyricsInApp", false)
    // 桌面歌词样式（颜色为 ARGB）
    val deskPreset = str("deskPreset", "classic")
    val deskFill = int("deskFill", 0xFFFFFFFF.toInt())
    val deskStroke = int("deskStroke", 0xFF000000.toInt())
    val deskStrokeDp = int("deskStrokeDp", 2)
    val deskTextAlpha = int("deskTextAlpha", 100)
    val deskBgAlpha = int("deskBgAlpha", 0)
    val deskTwoLines = bool("deskTwoLines", false)
    val deskAlignStart = bool("deskAlignStart", false)

    fun deskStyle() = app.remoteplayer.music.lyricbar.DeskStyle(
        deskFill.value, deskStroke.value, deskStrokeDp.value, deskTextAlpha.value, deskBgAlpha.value,
        desktopLyricsSp.value, deskTwoLines.value, deskAlignStart.value,
    )

    /** 任何一项样式变化都会发出新的 [DeskStyle] */
    fun deskStyleFlow(): kotlinx.coroutines.flow.Flow<app.remoteplayer.music.lyricbar.DeskStyle> =
        kotlinx.coroutines.flow.combine<Any, app.remoteplayer.music.lyricbar.DeskStyle>(
            listOf(deskFill.state, deskStroke.state, deskStrokeDp.state, deskTextAlpha.state, deskBgAlpha.state, desktopLyricsSp.state, deskTwoLines.state, deskAlignStart.state),
        ) { deskStyle() }

    fun applyDeskPreset(p: app.remoteplayer.music.lyricbar.DeskPreset) {
        deskPreset.set(p.id); deskFill.set(p.fill); deskStroke.set(p.stroke); deskStrokeDp.set(p.strokeDp); deskBgAlpha.set(p.bgAlpha)
    }

    /** 状态栏歌词：Android 16 实时动态通知（vivo 原子岛 / 状态栏胶囊） */
    val statusBarLyrics = bool("statusBarLyrics", false)
    /** 把当前歌词写进媒体信息（标题），锁屏、媒体卡片、蓝牙/车机会显示 */
    val mediaInfoLyrics = bool("mediaInfoLyrics", false)
    /** 允许在歌词页长按修改电脑上的 .lrc */
    val lyricEditEnabled = bool("lyricEditEnabled", false)

    /** 上次从电脑拿到的媒体库列表（JSON），启动时先登记，离线也能显示库名 */
    val pcLibraries = str("pcLibraries", "")
    /** 上次自动查 GitHub 新版本的时间（毫秒） */
    val lastGithubCheck = str("lastGithubCheck", "")

    // 隐私
    /** 设置里的「记录最近听过」关掉了（也不保存上次的音乐队列） */
    val noMusicHistory = bool("noMusicHistory", false)
    /** 设置里的「记录最近看过和进度」关掉了 */
    val noVideoHistory = bool("noVideoHistory", false)

    /** 下载到手机：只在 Wi-Fi（不计流量的网络）下下载 */
    val downloadWifiOnly = bool("downloadWifiOnly", true)
    /** 这一批自己点的下载选了「用流量下载」（下完自动清掉；见 Downloads.allowMetered） */
    val downloadMeteredNow = bool("downloadMeteredNow", false)

    /** 不连电脑，只用手机本机文件夹 */
    val localOnly = bool("localOnly", false)

    fun restoreLibraries() {
        runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .decodeFromString<List<Library>>(pcLibraries.value).forEach { Root.of(it) }
        }
    }

    fun rememberLibraries(libs: List<Library>) {
        pcLibraries.set(kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Library.serializer()), libs))
        libs.forEach { Root.of(it) }
    }

    val isPaired get() = serverUrl.value.isNotEmpty() && token.value.isNotEmpty()

    fun clearPairing() {
        token.set("")
    }
}
