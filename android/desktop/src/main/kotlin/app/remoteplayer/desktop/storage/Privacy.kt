package app.remoteplayer.desktop.storage

import app.remoteplayer.data.PinBackoff
import app.remoteplayer.data.PinHasher
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateSettings
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import app.remoteplayer.desktop.net.External
import app.remoteplayer.desktop.win.Win32
import app.remoteplayer.util.SafeFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64

/** 电脑上的开关在 privacy.json 里叫什么。改了的话，以前的选择就读不出来了 */
val DESK_ALLOW: Map<PrivateAllow, String> = mapOf(
    PrivateAllow.PROGRESS to "progress",
    PrivateAllow.HISTORY to "history",
    PrivateAllow.RECENT_THUMBS to "recentThumbs",
    PrivateAllow.DESKTOP_LYRICS to "desktopLyrics",
    PrivateAllow.MEDIA_INFO to "mediaInfo",
    PrivateAllow.CAPTURE to "capture",
)
/** 没改过时放开的：只有「记住进度」 */
private val DESK_DEFAULT = setOf(PrivateAllow.PROGRESS)

/** 自动锁上的时机（秒）：0 = 窗口最小化或收到后台就锁，-1 = 只在手动锁上或退出时 */
val LOCK_DELAYS = listOf(0, 60, 300, 1800, -1)
fun lockDelayTitle(s: Int) = when (s) {
    0 -> tr(MR.strings.as_soon_as_its_minimized_or_sent_to_the)
    60 -> tr(MR.strings.n1_minute_after_minimizing_or_going_to)
    300 -> tr(MR.strings.n5_minutes_after_minimizing_or_going_to)
    1800 -> tr(MR.strings.n30_minutes_after_minimizing_or_going_to)
    else -> tr(MR.strings.only_when_i_lock_it_or_exit_the_player)
}

@Serializable
data class PrivacyData(
    /** 私密库：库 id -> 文件夹路径（路径用来认出从资源管理器直接打开的文件） */
    val roots: Map<String, String> = emptyMap(),
    val salt: String = "",
    val hash: String = "",
    val fails: Int = 0,
    /** 上次输错的时刻，开机后多少毫秒（以前的 failedAt 存的是系统时间，改时间就能跳过等待，不再用） */
    val failedUptime: Long = 0,
    /** 放开的项目（[DESK_ALLOW] 里的名字）；没有这一项 = 用默认值 */
    val allow: Set<String>? = null,
    val lockDelaySec: Int = 60,
    /** 藏起私密库：锁着时首页、设置里都不提私密库，长按首页标题才能解锁 */
    val hideEntry: Boolean = false,
) {
    private val allowed get() = allow?.let { a -> DESK_ALLOW.filterValues { it in a }.keys } ?: DESK_DEFAULT
    val hasPin: Boolean get() = hash.isNotEmpty()

    /** 能不能显示、露名字、记录，都问它 */
    internal fun state(unlocked: Boolean) = PrivateState(roots, allowed, unlocked, hasPin, hideEntry, direct = External.KEY)
}

/**
 * 这台电脑上的私密媒体库：输入密码才看得到，不留播放记录。
 * 这里只管存设置、密码和锁；能不能显示、记录的规则在 core 的 [PrivateState]。
 * 只管本机播放器里的显示，与共享给手机无关；文件本身在资源管理器里照样看得到。
 */
class Privacy(private val file: File, private val uptime: () -> Long = { Win32.uptimeMs() }) : PrivateSettings {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true; coerceInputValues = true }
    // 读不出来时退回备份；都不行才当作没有私密库，并把坏文件挪开留底（下次保存不会覆盖它，还能手动找回）
    private val _data = MutableStateFlow(
        SafeFile.read(file, { json.decodeFromString<PrivacyData>(it) }) { f, e ->
            app.remoteplayer.desktop.util.Log.i("私密库设置读不出来，改用备份（${e.javaClass.simpleName}）")
            runCatching { Files.copy(f.toPath(), File(f.path + ".broken-" + System.currentTimeMillis()).toPath()) }
        } ?: PrivacyData(),
    )
    /** 存盘的内容。界面不要直接用，看 [state] */
    internal val data: StateFlow<PrivacyData> = _data.asStateFlow()
    private val _state = MutableStateFlow(_data.value.state(unlocked = false))
    /** 现在的情况，变了会通知 */
    val state: StateFlow<PrivateState> = _state.asStateFlow()
    override val now: PrivateState get() = _state.value
    private val _lockDelay = MutableStateFlow(_data.value.lockDelaySec)
    val lockDelaySec: StateFlow<Int> = _lockDelay.asStateFlow()

    val hasPin: Boolean get() = now.hasPin

    fun isPrivate(key: String) = now.isPrivateLibrary(key)
    /** 这个文件是不是私密的：私密库里的、以及从资源管理器打开但位于私密库文件夹里的 */
    fun isPrivateItem(root: Root, path: String): Boolean = now.isPrivate(root.key, path)

    /** 能不能留下进入首页、同步给手机的记录（私密的不能） */
    fun recordable(root: Root, path: String): Boolean = now.recordable(root.key, path)

    override fun saveAllowed(what: PrivateAllow, on: Boolean) = save(_data.value.let { d ->
        val cur = DESK_ALLOW.filterKeys(now::allows).values.toSet()
        val name = DESK_ALLOW.getValue(what)
        d.copy(allow = if (on) cur + name else cur - name)
    })

    fun setLockDelay(sec: Int) = save(_data.value.copy(lockDelaySec = sec))
    fun setHideEntry(on: Boolean) = save(_data.value.copy(hideEntry = on))

    override fun savePrivate(id: String, path: String, on: Boolean) = save(_data.value.let { it.copy(roots = if (on) it.roots + (id to path) else it.roots - id) })

    /** 媒体库换了位置：私密的那份记录也要跟着改，否则从资源管理器打开里面的文件就认不出是私密的 */
    fun moved(id: String, path: String) { if (isPrivate(id)) savePrivate(id, path, true) }

    fun setPin(pin: String) {
        val salt = PinHasher.newSalt()
        val e = Base64.getEncoder()
        save(_data.value.copy(salt = e.encodeToString(salt), hash = e.encodeToString(PinHasher.hash(pin, salt)), fails = 0, failedUptime = 0))
        setUnlocked(true)
    }

    /** 不再使用密码：所有库恢复普通（放开的项目和锁定时机保留） */
    override fun saveOff() { save(PrivacyData(allow = _data.value.allow, lockDelaySec = _data.value.lockDelaySec)); setUnlocked(false) }

    /** 试一次密码；成功返回 null，否则返回要显示的原因。哈希较慢，放到后台线程调用 */
    fun unlock(pin: String): String? {
        val d = _data.value
        val wait = PinBackoff.leftMs(d.fails, d.failedUptime, uptime())
        if (wait > 0) return trn(MR.plurals.too_many_wrong_tries_try_again_in_2, (wait / 1000 + 1).toInt(), wait / 1000 + 1)
        val dec = Base64.getDecoder()
        if (PinHasher.matches(pin, dec.decode(d.salt), dec.decode(d.hash))) {
            if (d.fails > 0) save(d.copy(fails = 0, failedUptime = 0))
            setUnlocked(true)
            return null
        }
        save(d.copy(fails = d.fails + 1, failedUptime = uptime()))
        return PinBackoff.waitMs(d.fails + 1).let { if (it > 0) trn(MR.plurals.wrong_pin_try_again_in_seconds, (it / 1000).toInt(), it / 1000) else tr(MR.strings.wrong_pin) }
    }

    fun lock() = setUnlocked(false)
    private fun setUnlocked(on: Boolean) = _state.update { it.copy(unlocked = on) }

    private fun save(d: PrivacyData) {
        _data.value = d
        _state.update { d.state(it.unlocked) }
        _lockDelay.value = d.lockDelaySec
        SafeFile.write(file, json.encodeToString(PrivacyData.serializer(), d))
    }
}
