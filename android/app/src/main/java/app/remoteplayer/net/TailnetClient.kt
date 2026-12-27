package app.remoteplayer.net

import android.content.Context
import android.os.Build
import app.remoteplayer.BuildConfig
import app.remoteplayer.data.TailnetStatus
import app.remoteplayer.go.tsmobile.Tsmobile
import app.remoteplayer.i18n.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import app.remoteplayer.storage.Settings

/**
 * 内置组网（Tailscale，用户态，不占 VPN）。组网只在 App 进程里：
 * 连电脑时由 Go 库在 127.0.0.1 上开一个转发端口，HTTPS 请求经它送到电脑的组网地址，证书指纹照常校验。
 */
class TailnetClient(private val ctx: Context, private val settings: Settings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val lock = Mutex()
    private val _status = MutableStateFlow(TailnetStatus())
    val status: StateFlow<TailnetStatus> = _status.asStateFlow()
    @Volatile private var started = false
    private var poller: Job? = null
    /** 在家用不上、为了省电先关掉的（见 [followLink]）；离开家要自己开回来 */
    @Volatile private var resting = false
    /** 没能启动时隔多久再试，逐次加倍 */
    @Volatile private var retryMs = RETRY_MIN_MS

    /** 组网设置页开着的个数：要看状态，不能歇着 */
    private val watchers = MutableStateFlow(0)

    /** 组网刚连上时调用（App 用它重新选路） */
    var onConnected: () -> Unit = {}

    private val dir get() = File(ctx.filesDir, "tailnet")

    fun startIfEnabled() { if (settings.tailnet.value) start() }

    /**
     * 连着局域网时组网用不上，却一直保持着到中转服务器的连接，后台听歌、息屏时白白耗电。
     * 所以连上局域网满 [REST_AFTER_MS] 就先关掉，局域网一断马上开回来。
     */
    fun followLink(link: StateFlow<Link?>) {
        scope.launch {
            combine(link, watchers) { l, w -> l?.route == Route.LAN && w == 0 }.distinctUntilChanged().collectLatest { idle ->
                if (idle) {
                    do delay(REST_AFTER_MS) while (!rest())
                } else if (resting) {
                    // 每次重新选路都会断开一下再连上，局域网还在的话不用折腾
                    if (watchers.value == 0) delay(1500)
                    if (resting && settings.tailnet.value) start()
                }
            }
        }
    }

    /** 组网设置页打开、关闭时调用 */
    fun watch(on: Boolean) = watchers.update { it + if (on) 1 else -1 }

    /** 没登录好的不关（还等着用户登录）；返回 false 时过一阵再看 */
    private suspend fun rest(): Boolean = lock.withLock {
        if (!started) return@withLock false
        if (!_status.value.running) return@withLock false
        poller?.cancel()
        started = false
        resting = true
        runCatching { Tsmobile.stop() }
        _status.value = TailnetStatus(state = "resting")
        true
    }

    fun start() {
        scope.launch {
            lock.withLock {
                resting = false
                if (started) return@withLock
                _status.value = TailnetStatus(state = "starting")
                runCatching {
                    if (BuildConfig.DEBUG) File(dir, "control-url").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { Tsmobile.setControlURL(it) }
                    Tsmobile.start(dir.path, Build.MODEL ?: "android")
                }.onFailure {
                    _status.value = TailnetStatus(state = "error", error = it.message ?: it.javaClass.simpleName)
                    retryLater()
                    return@withLock
                }
                started = true
                retryMs = RETRY_MIN_MS
            }
            poll()
        }
    }

    /** 没能启动（比如刚换网、网络还没好）：隔一阵再试，不然要等重开 App 才会再连 */
    private fun retryLater() {
        val wait = retryMs
        retryMs = (wait * 2).coerceAtMost(RETRY_MAX_MS)
        scope.launch {
            delay(wait)
            if (!started && !resting && settings.tailnet.value && _status.value.state == "error") start()
        }
    }

    /** 关闭（登录状态保留） */
    fun stop() {
        poller?.cancel()
        scope.launch {
            lock.withLock {
                if (started) runCatching { Tsmobile.stop() }
                started = false
                resting = false
                _status.value = TailnetStatus()
            }
        }
    }

    fun login() { scope.launch { runCatching { Tsmobile.login() }.onFailure { toError(it) }; refresh() } }

    /** 退出登录：这部手机从组网里移除 */
    fun logout() { scope.launch { runCatching { Tsmobile.logout() }.onFailure { toError(it) }; refresh() } }

    private fun toError(e: Throwable) { _status.value = _status.value.copy(error = e.message ?: tr(MR.strings.something_went_wrong)) }

    /** 立即读一次状态（界面打开时会频繁调用） */
    fun refresh() {
        if (!started) return
        val s = runCatching { json.decodeFromString<TailnetStatus>(Tsmobile.status()) }.getOrNull() ?: return
        if (!started) return // 读的时候刚好关掉了
        val was = _status.value.running
        _status.value = s
        if (s.running && !was) onConnected()
    }

    private fun poll() {
        poller?.cancel()
        poller = scope.launch {
            while (isActive && started) {
                refresh()
                delay(if (_status.value.running) 15_000 else 2_000)
            }
        }
    }

    /** 电脑在组网里的地址：优先用电脑告诉过的；没有时用组网里名字像留灯电脑的设备（证书指纹会确认是不是配对的那台） */
    fun pcAddresses(): List<String> {
        val known = settings.tailnetHosts.value.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val ips = known.ifEmpty { _status.value.peers.filter { it.pc }.flatMap { it.ips } }
        return ips.filter { ':' !in it }.ifEmpty { ips }.distinct().take(3) // 有 IPv4 就只用 IPv4，同一台电脑不必重复试
    }

    /** 经内置组网连电脑的地址（本机转发端口）；组网没连上时为空 */
    fun bases(port: Int): List<String> {
        if (!started || !_status.value.running) return emptyList()
        return pcAddresses().mapNotNull { ip ->
            runCatching { "https://127.0.0.1:" + Tsmobile.forward(if (':' in ip) "[$ip]:$port" else "$ip:$port") }.getOrNull()
        }
    }

    /** 打开了内置组网却用不上时的原因（给连接失败的提示用） */
    fun problem(): String? {
        if (!settings.tailnet.value) return null
        val s = _status.value
        return when {
            s.state == "login" -> tr(MR.strings.youre_not_signed_in_to_the_built_in)
            s.state == "approve" -> tr(MR.strings.the_built_in_network_is_waiting_for_its)
            s.state == "error" -> tr(MR.strings.built_in_network_error, s.error)
            !s.running -> tr(MR.strings.the_built_in_network_is_connecting_try)
            pcAddresses().isEmpty() -> tr(MR.strings.your_pc_isnt_on_the_built_in_network)
            else -> null
        }
    }

    private companion object {
        const val REST_AFTER_MS = 3 * 60_000L
        const val RETRY_MIN_MS = 10_000L
        const val RETRY_MAX_MS = 10 * 60_000L
    }
}
