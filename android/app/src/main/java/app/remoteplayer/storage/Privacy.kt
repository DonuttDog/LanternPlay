package app.remoteplayer.storage

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.remoteplayer.data.PinBackoff
import app.remoteplayer.data.PinHasher
import app.remoteplayer.data.PinResult
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateSettings
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import dev.icerock.moko.resources.StringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 手机上的开关存盘叫什么。改了的话，以前的选择就读不出来，会悄悄回到默认 */
internal val PHONE_ALLOW: Map<PrivateAllow, String> = mapOf(
    PrivateAllow.DESKTOP_LYRICS to "allowDesktopLyrics",
    PrivateAllow.STATUS_LYRICS to "allowStatusLyrics",
    PrivateAllow.MEDIA_INFO to "allowMediaInfo",
    PrivateAllow.CAPTURE to "allowScreenshot",
    PrivateAllow.PIP to "allowPip",
    PrivateAllow.HISTORY to "allowHistory",
    PrivateAllow.RECENT_THUMBS to "allowRecentThumbs",
    PrivateAllow.PROGRESS to "allowProgress",
)

/** 没改过时放开的：只在解锁后的私密页里用到的几项。会露到 App 外面的默认都不放开 */
private val PHONE_DEFAULT = setOf(PrivateAllow.PROGRESS, PrivateAllow.HISTORY, PrivateAllow.RECENT_THUMBS)

/** 读出放开了哪些。[saved] 按名字读一个开关，没存过时返回第二个参数 */
internal fun readAllowed(saved: (key: String, default: Boolean) -> Boolean): Set<PrivateAllow> =
    PHONE_ALLOW.filter { (what, key) -> saved(key, what in PHONE_DEFAULT) }.keys.toSet()

/** 私密库图片（缩略图、看过的图片）在手机上的缓存留多久 */
enum class PrivateCacheKeep(private val titleText: StringResource, private val summaryText: StringResource) {
    UNTIL_LOCK(MR.strings.delete_when_locked, MR.strings.smooth_while_unlocked_deleted_as_soon),
    WEEK(MR.strings.delete_after_7_days_unused, MR.strings.private_libraries_you_open_often_dont),
    KEEP(MR.strings.keep, MR.strings.only_deleted_when_you_clear_it);

    val title get() = tr(titleText)
    val summary get() = tr(summaryText)
}

/** 私密库缓存是否该删了（纯函数，便于测试）。[locked] = 刚刚锁上 */
fun privateCacheExpired(keep: PrivateCacheKeep, locked: Boolean, lastUseMs: Long, nowMs: Long): Boolean = when (keep) {
    PrivateCacheKeep.UNTIL_LOCK -> locked
    PrivateCacheKeep.WEEK -> lastUseMs > 0 && nowMs - lastUseMs > 7L * 24 * 3600 * 1000
    PrivateCacheKeep.KEEP -> false
}

/** 在后台待了 [awayMs] 后回到前台，是否该锁上（[delaySec] 是「退到后台多久后锁上」，0 = 立即）。纯函数，便于测试 */
fun shouldLockAfter(awayMs: Long, delaySec: Int): Boolean = delaySec >= 0 && awayMs > 0 && awayMs >= delaySec * 1000L

/**
 * 私密媒体库：被标记的库平时不显示，要输入密码或指纹才能打开。
 * 默认不留记录、不在 App 外显示内容、不许截屏；每一项都可以由用户单独放开（[PrivateAllow]）。
 * 这里只管存设置、密码、锁和图片缓存；能不能显示、露名字、记录的规则在 core 的 [PrivateState]。
 * 解锁状态只在内存里，App 退到后台一段时间后自动锁上。
 */
class Privacy(context: Context) : PrivateSettings {
    private val sp = context.getSharedPreferences("privacy", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        PrivateState.of(sp.getStringSet("roots", emptySet())!!.toSet())
            .copy(allowed = readAllowed(sp::getBoolean), hasPin = sp.contains("hash"), hideEntry = sp.getBoolean("hideEntry", false)),
    )
    /** 现在的情况，变了会通知。手机上问的都是整个库：从别的 App 打开的文件看不出在哪个文件夹 */
    val state: StateFlow<PrivateState> = _state.asStateFlow()
    override val now: PrivateState get() = _state.value

    private val _biometric = MutableStateFlow(sp.getBoolean("biometric", true))
    val biometric: StateFlow<Boolean> = _biometric.asStateFlow()

    /** 退到后台多久后锁上（秒），0 表示立即 */
    private val _lockDelay = MutableStateFlow(sp.getInt("lockDelay", 60))
    val lockDelaySec: StateFlow<Int> = _lockDelay.asStateFlow()

    override fun saveAllowed(what: PrivateAllow, on: Boolean) {
        _state.update { it.copy(allowed = if (on) it.allowed + what else it.allowed - what) }
        sp.edit { putBoolean(PHONE_ALLOW.getValue(what), on) }
    }

    /** 这个库的 [what] 现在是否被限制 */
    fun blocks(key: String?, what: PrivateAllow) = key != null && now.blocks(key, "", what)

    private val main = Handler(Looper.getMainLooper())
    private val lockTask = Runnable { lock() }
    /** 退到后台的时刻（elapsedRealtime，含深睡时间）；0 = 在前台 */
    private var stoppedAt = 0L

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                main.removeCallbacks(lockTask)
                // Handler 的计时在手机深睡时不走：息屏几小时后回来，定时任务可能还没触发。回到前台时按真实经过的时间补锁
                val away = if (stoppedAt == 0L) 0L else SystemClock.elapsedRealtime() - stoppedAt
                stoppedAt = 0L
                if (now.unlocked && shouldLockAfter(away, _lockDelay.value)) lock()
            }
            override fun onStop(owner: LifecycleOwner) {
                stoppedAt = SystemClock.elapsedRealtime()
                if (!now.unlocked) return
                val d = _lockDelay.value
                if (d <= 0) lock() else main.postDelayed(lockTask, d * 1000L)
            }
        })
    }

    fun isPrivate(root: Root) = isPrivate(root.key)
    fun isPrivate(key: String) = now.isPrivateLibrary(key)

    fun setHideEntry(on: Boolean) { _state.update { it.copy(hideEntry = on) }; sp.edit { putBoolean("hideEntry", on) } }

    /** 私密库此刻是否不可见 */
    fun hidden(root: Root) = now.hidden(root.key, "")

    override fun savePrivate(id: String, path: String, on: Boolean) {
        _state.update { it.with(id, path, on) }
        sp.edit { putStringSet("roots", now.eachLibrary { it }.toSet()) }
    }

    fun setPin(pin: String) {
        require(PinHasher.valid(pin))
        val salt = PinHasher.newSalt()
        sp.edit {
            putString("salt", salt.b64()); putString("hash", PinHasher.hash(pin, salt).b64())
            putInt("fails", 0); remove("failUptime"); remove("failAt") // failAt：0.18 及以前按系统时间记的
        }
        _state.update { it.copy(hasPin = true) }
    }

    /** 关闭密码：所有库都取消私密 */
    override fun saveOff() {
        sp.edit {
            remove("salt"); remove("hash"); remove("roots"); putInt("fails", 0); remove("hideEntry")
            PHONE_ALLOW.forEach { (what, key) -> putBoolean(key, what in PHONE_DEFAULT) } // 以后重新启用时从默认开始
        }
        _state.value = PrivateState(allowed = PHONE_DEFAULT)
    }

    fun verify(pin: String): PinResult {
        val fails = sp.getInt("fails", 0)
        val wait = PinBackoff.leftMs(fails, sp.getLong("failUptime", 0), SystemClock.elapsedRealtime())
        if (wait > 0) return PinResult.Wait(((wait + 999) / 1000).toInt())
        val salt = sp.getString("salt", null)?.unb64() ?: return PinResult.Wrong(0)
        val hash = sp.getString("hash", null)?.unb64() ?: return PinResult.Wrong(0)
        return if (PinHasher.matches(pin, salt, hash)) {
            sp.edit { putInt("fails", 0) }
            PinResult.Ok
        } else {
            val f = fails + 1
            sp.edit { putInt("fails", f); putLong("failUptime", SystemClock.elapsedRealtime()) }
            val w = PinBackoff.waitMs(f)
            if (w > 0) PinResult.Wait((w / 1000).toInt()) else PinResult.Wrong(PinBackoff.FREE_TRIES - f)
        }
    }

    fun setBiometric(on: Boolean) { _biometric.value = on; sp.edit { putBoolean("biometric", on) } }
    fun setLockDelay(sec: Int) { _lockDelay.value = sec; sp.edit { putInt("lockDelay", sec) } }

    fun unlock() { main.removeCallbacks(lockTask); _state.update { it.copy(unlocked = true) }; touch() }
    fun lock() {
        main.removeCallbacks(lockTask)
        val was = now.unlocked
        _state.update { it.copy(unlocked = false) }
        if (was) { touch(); expireCache(locked = true) }
    }

    // ---- 私密库图片缓存 ----
    private val _cacheKeep = MutableStateFlow(
        runCatching { PrivateCacheKeep.valueOf(sp.getString("cacheKeep", null)!!) }.getOrDefault(PrivateCacheKeep.UNTIL_LOCK),
    )
    val cacheKeep: StateFlow<PrivateCacheKeep> = _cacheKeep.asStateFlow()
    fun setCacheKeep(k: PrivateCacheKeep) { _cacheKeep.value = k; sp.edit { putString("cacheKeep", k.name) } }

    /** 删除私密库图片缓存，由 App 设置 */
    var clearCache: () -> Unit = {}

    /** 记一下最近一次用私密库的时间（解锁、锁上时） */
    private fun touch() = sp.edit { putLong("lastUse", System.currentTimeMillis()) }

    /** 按保留方式检查要不要删；App 启动时和锁上时调用 */
    fun expireCache(locked: Boolean) {
        if (privateCacheExpired(_cacheKeep.value, locked, sp.getLong("lastUse", 0), System.currentTimeMillis())) clearCache()
    }

    private fun ByteArray.b64() = android.util.Base64.encodeToString(this, android.util.Base64.NO_WRAP)
    private fun String.unb64() = android.util.Base64.decode(this, android.util.Base64.NO_WRAP)
}
