package app.remoteplayer.net

import android.annotation.SuppressLint
import app.remoteplayer.i18n.*
import dev.icerock.moko.resources.StringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import kotlinx.coroutines.selects.select
import okhttp3.Request
import java.net.InetAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import app.remoteplayer.data.FoundServer
import app.remoteplayer.storage.Settings

/**
 * 记着开着的连接，换网时能一起掐断。旧连接在新网络上再也不会有回音，可 OkHttp 看它还有请求没完，会继续把新请求塞进去，
 * 一起干等到超时（外网是 HTTP/2，所有请求共用一条连接）。
 */
class LiveSockets : SocketFactory() {
    private val real = getDefault()
    private val live: MutableSet<Socket> = Collections.newSetFromMap(WeakHashMap())
    private fun keep(s: Socket) = s.also { synchronized(live) { live += it } }

    /** 取出现在开着的（之后新开的不算），由调用者在后台关掉 */
    fun take(): List<Socket> = synchronized(live) { live.toList().also { live.clear() } }

    override fun createSocket(): Socket = keep(real.createSocket())
    override fun createSocket(host: String?, port: Int): Socket = keep(real.createSocket(host, port))
    override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket = keep(real.createSocket(host, port, local, localPort))
    override fun createSocket(host: InetAddress?, port: Int): Socket = keep(real.createSocket(host, port))
    override fun createSocket(host: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket = keep(real.createSocket(host, port, local, localPort))
}

/** 当前通过哪条路连到电脑 */
enum class Route(private val titleText: StringResource) {
    LAN(MR.strings.local_network), REMOTE(MR.strings.direct_over_the_internet), CUSTOM(MR.strings.custom_address), TAILNET(MR.strings.built_in_network);

    val title get() = tr(titleText)
}

data class Link(val base: String, val route: Route)

/**
 * 连接状态。Unknown：还没找过或刚作废（换网、请求失败），下次请求时现场找；Probing：正在找；
 * Online：找到了；Offline：各个地址都试过、都不通（[since] 是那时的时间），后台隔一阵再找。
 */
sealed interface ConnState {
    data object Unknown : ConnState
    data object Probing : ConnState
    data class Online(val link: Link) : ConnState
    data class Offline(val since: Long, val reason: String?) : ConnState
}

/** 候选地址（纯函数，便于测试） */
object Candidates {
    /** host 可以是 IPv4、IPv6（带不带方括号都行）、域名，或带端口的 host:port / [v6]:port */
    fun https(host: String, port: Int): String? {
        val h = host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        if (h.isEmpty()) return null
        return when {
            h.startsWith("[") -> if (h.contains("]:")) "https://$h" else "https://$h:$port"
            h.count { it == ':' } >= 2 -> "https://[$h]:$port" // 裸 IPv6
            h.contains(':') -> "https://$h"
            else -> "https://$h:$port"
        }
    }

    /** 用户输入的局域网地址 → http://host:port（没写端口用 8686）；看不懂返回 null */
    fun lanUrl(input: String): String? {
        val h = input.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (!Regex("[A-Za-z0-9.-]+(:\\d{1,5})?").matches(h)) return null
        return "http://" + if (':' in h) h else "$h:8686"
    }

    fun build(lan: String, custom: String, remote: List<String>, port: Int, tailnet: List<String> = emptyList()): List<Link> {
        val out = mutableListOf<Link>()
        if (lan.isNotBlank()) out += Link(lan.trimEnd('/'), Route.LAN)
        tailnet.forEach { out += Link(it, Route.TAILNET) }
        custom.lines().mapNotNull { https(it, port) }.forEach { out += Link(it, Route.CUSTOM) }
        remote.mapNotNull { https(it, port) }.forEach { out += Link(it, Route.REMOTE) }
        return out.distinctBy { it.base }
    }
}

/** 地址上不是配对的那台电脑（证书指纹对不上，或还没有指纹） */
class PinException(message: String) : CertificateException(message)

/** 一个地址没连上的原因。[unreachable]：只是不通；否则是电脑拒绝了，或者那里不是配对的电脑 */
private class Trouble(val text: String, val unreachable: Boolean = false) {
    companion object { val UNREACHABLE get() = Trouble(tr(MR.strings.network_unavailable), true) }
}

/** 证书固定：只信任配对时记下指纹的那张证书（电脑的自签证书），其他一律拒绝。 */
@SuppressLint("CustomX509TrustManager")
class PinnedTrustManager(private val pin: () -> String) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("不接受客户端证书") // 不翻：不会显示
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val expected = pin()
        val leaf = chain?.firstOrNull() ?: throw CertificateException("没有证书") // 不翻：不会显示
        if (expected.isEmpty()) throw PinException(tr(MR.strings.this_phone_doesnt_have_the_pcs))
        if (!fingerprint(leaf.encoded).equals(expected, ignoreCase = true)) throw PinException(tr(MR.strings.the_certificate_doesnt_match_this_isnt))
    }
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun fingerprint(der: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }
    }
}

/**
 * 管理到电脑的连接：所有请求都写成虚拟地址 http://rp.invalid/...，由拦截器在发出时换成当前可用的地址。
 * 这样网络切换（Wi-Fi ↔ 流量）后，正在播放的媒体、缩略图缓存都不受影响。
 * 选路：先试局域网；0.4 秒没回音就同时尝试自定义地址和电脑上报的公网地址，谁先通用谁（局域网后来通了会切回去）。
 */
class Connection(private val settings: Settings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<ConnState>(ConnState.Unknown)
    /** 连接状态；[link]、[lastError] 由它得出，同步更新 */
    val state: StateFlow<ConnState> = _state.asStateFlow()
    private val _link = MutableStateFlow<Link?>(null)
    val link: StateFlow<Link?> = _link.asStateFlow()
    private val _lastError = MutableStateFlow<String?>(null)
    /** 最近一次全部失败的原因（给界面显示；重新探测期间保留上一次的） */
    val lastError: StateFlow<String?> = _lastError.asStateFlow()
    private val probeLock = Mutex()
    private var retryJob: Job? = null
    /** 网络变了几次（每次 [invalidate] 加一），以及上次「都连不上」是第几次之后找的：变化之前开始找的，结果不算数 */
    private val round = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var failedRound = -1

    private fun set(s: ConnState) {
        _state.value = s
        _link.value = (s as? ConnState.Online)?.link
        when (s) {
            is ConnState.Online -> _lastError.value = null
            is ConnState.Offline -> _lastError.value = s.reason
            else -> {}
        }
    }

    private fun failedWithin(ms: Long) = (_state.value as? ConnState.Offline)?.let { System.currentTimeMillis() - it.since < ms } ?: false

    /**
     * 找不到电脑后在后台再找，找到了界面会自动刷新。第一次只隔 2 秒：可能只是慢了一下（刚开 App、电脑刚睡醒），
     * 核对只等 1.5 秒；还不通就隔 5 秒、10 秒、20 秒……逐次加倍，最长 5 分钟：信号差时常常断十几秒就好了。
     */
    private fun scheduleRetry() {
        if (retryJob?.isActive == true) return
        retryJob = scope.launch {
            var wait = 2_000L
            while (_state.value is ConnState.Offline) {
                delay(wait)
                wait = (wait * 2).coerceIn(5_000L, 300_000L)
                if (_state.value is ConnState.Offline) { set(ConnState.Unknown); probeLocked() }
            }
        }
    }
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true } // null 的列表按空处理

    val trust = PinnedTrustManager { settings.certFingerprint.value }

    /** 在局域网里广播寻找电脑，由 App 提供 */
    var discover: suspend () -> List<FoundServer> = { emptyList() }

    /** 内置组网：经它连电脑的本机转发地址（没连上时为空），以及连不上时的原因；由 App 提供 */
    var tailnetBases: (port: Int) -> List<String> = { emptyList() }
    var tailnetProblem: () -> String? = { null }

    /** 手机当前网络有没有公网 IPv6（null = 不知道），由 App 根据系统网络信息提供 */
    var phoneHasIpv6: () -> Boolean? = { null }

    /**
     * 探测和正常请求共用的连接池。断网前建好的连接在网络恢复后已经不通，OkHttp 却会继续拿来用，
     * 请求只能干等到超时：换网时要一起丢掉。
     */
    val pool = okhttp3.ConnectionPool()

    /** 探测和正常请求开的连接都记在这里 */
    val sockets = LiveSockets()

    /** 探测用的客户端：超时短，带固定证书；不经过地址改写拦截器 */
    private val probeClient: OkHttpClient = OkHttpClient.Builder().connectionPool(pool).socketFactory(sockets)
        .connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS)
        .sslSocketFactory(sslContext(trust).socketFactory, trust)
        .hostnameVerifier { _, _ -> true } // IP 地址没有域名可校验；身份由证书指纹保证
        .build()

    fun candidates(): List<Link> = Candidates.build(
        settings.serverUrl.value, settings.customHosts.value,
        settings.remoteHosts.value.lines().filter { it.isNotBlank() }, settings.remotePort.value,
        tailnetBases(settings.remotePort.value),
    )

    /** 刚找过、确认连不上电脑（还没换网或重新找到） */
    fun knownOffline(): Boolean = _state.value is ConnState.Offline

    /** App 回到前台：找不到电脑已经超过 15 秒就马上再找（电脑可能刚睡醒，不用等后台重试） */
    fun onForeground() { if (knownOffline() && !failedWithin(15_000)) invalidate() }

    /** 手机换了网络（Wi-Fi ↔ 流量、断网）：旧连接都掐断，正在传的会马上在新网络上接着传，不用等到超时 */
    fun networkChanged() = invalidate(sockets.take())

    /** 请求失败、用户点「重试」后调用：后台重新选路 */
    fun invalidate() = invalidate(emptyList())

    private fun invalidate(dead: List<Socket>) {
        round.incrementAndGet()
        set(ConnState.Unknown)
        retryJob?.cancel()
        // 放到后台：这里常在主线程上调用，关 TLS 连接要收发数据
        scope.launch { dead.forEach { runCatching { it.close() } }; dropConnections(); probe() }
    }

    /** 停掉还没探测完的，丢掉闲着的旧连接（正在传的不受影响） */
    private fun dropConnections() { probeClient.dispatcher.cancelAll(); pool.evictAll() }

    /**
     * 用户主动要连电脑的操作（检查更新等）：在线就直接用；之前判定过连不上的，马上重新找一次，
     * 不等后台重试（可能刚换了网、电脑刚重启完）。
     */
    suspend fun reconnect(): Link? {
        _link.value?.let { return it }
        if (_state.value is ConnState.Offline) { set(ConnState.Unknown); retryJob?.cancel() }
        return probe()
    }

    /**
     * 拦截器里同步取得当前地址；没有就现场探测（最多约 5 秒）。
     * 探测过全都连不上之后直接判定连不上（出门在外翻已下载的文件夹时不必每页都等好几秒），
     * 直到换网、点「重试」、下拉刷新（都会调 [invalidate]）或者后台重找找到了电脑。
     */
    fun current(): Link? = when (val s = _state.value) {
        is ConnState.Online -> s.link
        is ConnState.Offline -> null
        else -> runBlocking { probe() }
    }

    /** 重新选路；多处同时调用时只探测一次 */
    suspend fun probe(): Link? = kotlinx.coroutines.withContext(Dispatchers.IO) { probeLocked() }

    private suspend fun probeLocked(): Link? = probeLock.withLock {
        _link.value?.let { return it }
        if (!settings.isPaired) return null
        // 排队等锁的时候别人刚探测完、全都失败：直接用这个结果，不重复探测。
        // 但那次探测开始之后网络又变过的话（断网恢复时常连着变两次），要重新找，不然得等后台半分钟后再试
        if (failedWithin(1500) && failedRound == round.get()) return null
        val now = round.get()
        set(ConnState.Probing)
        val all = candidates()
        val errors = mutableListOf<Trouble>()
        val lan = all.firstOrNull { it.route == Route.LAN }
        // 先核对这个地址上的确实是配对的电脑，再把令牌用明文发过去（在外面的网络里同一个 IP 可能是别人的设备）
        val lanTry: Deferred<Trouble?>? = lan?.let { l ->
            scope.async { (verifyLan(l, 1500) ?: check(l, 1500)).also { e -> if (e != null) synchronized(errors) { errors.add(0, e) } } }
        }
        // 在家时局域网几十毫秒就有回音。在外面它要等 1.5 秒才知道不通，不用干等：过一会儿就同时试外网
        val home = lanTry != null && withTimeoutOrNull(LAN_HEAD_MS) { Outcome(lanTry.await()) }.let { it != null && it.error == null }
        if (home) { set(ConnState.Online(lan)); scope.launch { refreshRemoteInfo() }; return lan }
        val others = all.filter { it.route != Route.LAN }
        val remote = scope.async { race(others, errors) }
        val found: Link? = if (lanTry == null) remote.await() else select {
            lanTry.onAwait { if (it == null) lan.also { remote.cancel() } else remote.await() }
            remote.onAwait { it ?: if (lanTry.await() == null) lan else null }
        }
        // 电脑的局域网地址可能变了（路由器重新分配、换了路由器）：都不通时广播找一次；
        // 已经从外网连上时放到后台找，找到后切回局域网
        val winner = found ?: if (lan != null) relocate() else null
        if (winner == null) {
            failedRound = now
            set(ConnState.Offline(System.currentTimeMillis(), explain(lan != null && errors.isNotEmpty(), others, synchronized(errors) { errors.toList() })))
            scheduleRetry()
            return null
        }
        set(ConnState.Online(winner))
        if (winner.route != Route.LAN && lanTry != null) scope.launch {
            val better = if (lanTry.await() == null) lan else relocate() // 局域网只是慢了一点
            if (better != null && now == round.get() && _state.value is ConnState.Online) set(ConnState.Online(better))
        }
        scope.launch { refreshRemoteInfo() }
        winner
    }

    /** 在局域网里重新找到配对过的电脑，更新保存的地址；找不到返回 null */
    private suspend fun relocate(): Link? {
        for (s in runCatching { discover() }.getOrDefault(emptyList())) {
            if (s.url == settings.serverUrl.value) continue
            if (moveTo(s.url) == null) return Link(s.url, Route.LAN)
        }
        return null
    }

    /** 手动改电脑地址（不用重新配对）。成功返回 null，否则返回原因。 */
    suspend fun changeAddress(input: String): String? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val url = Candidates.lanUrl(input) ?: return@withContext tr(MR.strings.that_address_isnt_valid_try_something)
        val e = moveTo(url)
        if (e == null) set(ConnState.Online(Link(url, Route.LAN)))
        e
    }

    /**
     * 局域网地址是明文 HTTP，令牌会原样发出去。家里没问题，但在外面（酒店、公司）同一个
     * 192.168.x.x 上可能是别人的设备。所以先不带令牌、用 HTTPS 核对配对时记下的证书指纹，
     * 确认这个地址上就是那台电脑，才去做带令牌的检查。通过返回 null，否则返回原因。
     * 很早以前配对、还没有指纹的，没法核对，照旧（第一次连上后会补上指纹）。
     */
    private suspend fun verifyLan(l: Link, timeoutMs: Long): Trouble? {
        if (settings.certFingerprint.value.isEmpty()) return null
        val host = l.base.substringAfter("://").substringBeforeLast(':')
        val o = withTimeoutOrNull(timeoutMs) {
            Outcome(kotlinx.coroutines.runInterruptible(Dispatchers.IO) { identityError(host) })
        } ?: return Trouble.UNREACHABLE
        return o.error
    }

    /** 不带令牌访问 https://host:HTTPS端口，核对证书指纹。是配对的电脑返回 null */
    private fun identityError(host: String): Trouble? {
        val e = runCatching {
            probeClient.newCall(Request.Builder().url("https://$host:${settings.remotePort.value}/api/info").build()).execute().close()
        }.exceptionOrNull() ?: return null
        val pinFail = generateSequence(e) { it.cause }.any { it is PinException }
        return if (pinFail) Trouble(tr(MR.strings.the_pc_at_this_local_address_isnt_the)) else Trouble.UNREACHABLE
    }

    /**
     * 把局域网地址换成 [url]。广播谁都能回应，所以先用 HTTPS 核对配对时记下的证书，
     * 确认是那台电脑之后才会把令牌发过去。
     */
    private suspend fun moveTo(url: String): String? {
        if (settings.certFingerprint.value.isEmpty()) return tr(MR.strings.the_pcs_certificate_is_missing_please)
        val host = url.substringAfter("://").substringBeforeLast(':')
        val same = kotlinx.coroutines.runInterruptible(Dispatchers.IO) { identityError(host) }
        if (same != null) return if (same.unreachable) tr(MR.strings.cant_connect_to_this_address) else tr(MR.strings.this_isnt_the_pc_you_paired_with)
        val l = Link(url, Route.LAN)
        check(l, 3000)?.let { return it.text }
        settings.serverUrl.set(url)
        return null
    }

    /** 全部失败时给出能指导用户的原因 */
    private fun explain(triedLan: Boolean, others: List<Link>, errors: List<Trouble>): String {
        errors.firstOrNull { !it.unreachable }?.let { return it.text } // 电脑明确拒绝、指纹不符等
        if (others.none { it.route == Route.TAILNET }) tailnetProblem()?.let { return it }
        if (others.isEmpty()) return if (triedLan) tr(MR.strings.make_sure_app_is_running_on_the_pc_and) else tr(MR.strings.no_address_available)
        if (others.all { it.route == Route.TAILNET }) return tr(MR.strings.cant_reach_the_pc_through_the_built_in)
        val onlyV6 = others.filter { it.route == Route.REMOTE }.isNotEmpty() &&
            others.all { it.route != Route.REMOTE || it.base.contains('[') } &&
            others.none { it.route == Route.CUSTOM }
        if (onlyV6 && phoneHasIpv6() == false) return tr(MR.strings.this_phones_network_has_no_ipv6_so_it)
        return tr(MR.strings.cant_reach_the_pcs_public_address_most, settings.remotePort.value)
    }

    private suspend fun race(links: List<Link>, errors: MutableList<Trouble>): Link? = coroutineScope {
        if (links.isEmpty()) return@coroutineScope null
        val done = Channel<Link?>(links.size)
        val jobs: List<Deferred<Unit>> = links.map { l ->
            async(Dispatchers.IO) {
                val e = check(l, 5000)
                synchronized(errors) { if (e != null) errors += e }
                done.send(if (e == null) l else null)
            }
        }
        var winner: Link? = null
        repeat(links.size) {
            val r = done.receive()
            if (r != null && winner == null) {
                winner = r
                jobs.forEach { it.cancel() }
                return@coroutineScope r
            }
        }
        jobs.awaitAll()
        winner
    }

    /** 能连通且令牌有效返回 null，否则返回原因 */
    private class Outcome(val error: Trouble?)

    private suspend fun check(l: Link, timeoutMs: Long): Trouble? {
        // 注意：成功时 checkOnce 返回 null，所以要包一层，才能和“超时”（withTimeoutOrNull 的 null）区分开
        val o = withTimeoutOrNull(timeoutMs) { Outcome(kotlinx.coroutines.runInterruptible(Dispatchers.IO) { checkOnce(l) }) }
        return if (o == null) Trouble.UNREACHABLE else o.error
    }

    private fun checkOnce(l: Link): Trouble? =
        runCatching {
            val req = Request.Builder().url(l.base + "/api/info").header("Authorization", "Bearer ${settings.token.value}").header("Accept-Language", Lang.tag).build()
            probeClient.newCall(req).execute().use { r ->
                val body = r.body.string()
                val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                when {
                    r.isSuccessful && o?.get("app")?.jsonPrimitive?.content == "RemotePlayer" ->
                        if (o["paired"]?.jsonPrimitive?.booleanOrNull == true) null else Trouble(tr(MR.strings.this_phone_is_no_longer_paired_please))
                    else -> Trouble(o?.get("error")?.jsonPrimitive?.content ?: "HTTP ${r.code}")
                }
            }
        }.getOrElse { e ->
            android.util.Log.w("RemotePlayer", "探测 ${l.route} 失败: ${e.javaClass.simpleName}: ${e.message}")
            val pinFail = generateSequence(e) { it.cause }.any { it is PinException }
            if (pinFail) Trouble(tr(MR.strings.the_certificate_doesnt_match_this_isnt)) else Trouble.UNREACHABLE
        }

    /** 从电脑读取外网地址、HTTPS 端口和证书指纹，保存下来供离家时使用 */
    suspend fun refreshRemoteInfo() = kotlinx.coroutines.withContext(Dispatchers.IO) { refreshRemoteInfoIo() }

    private fun refreshRemoteInfoIo() {
        val l = _link.value ?: return
        runCatching {
            val req = Request.Builder().url(l.base + "/api/remote").header("Authorization", "Bearer ${settings.token.value}").build()
            probeClient.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return
                val info = json.decodeFromString<RemoteInfo>(r.body.string())
                // 指纹只在局域网（明文配对的同一信任域）里更新，外网连接不能改写它
                if (l.route == Route.LAN && info.fingerprint.isNotEmpty()) settings.certFingerprint.set(info.fingerprint)
                settings.remotePort.set(info.httpsPort)
                settings.remoteHosts.set((info.overlay + info.tailnet + info.ipv6 + listOfNotNull(info.ipv4.ifEmpty { null }, info.ddnsHost.ifEmpty { null })).distinct().joinToString("\n"))
                settings.tailnetHosts.set(info.tailnet.joinToString("\n"))
                _remote.value = info
            }
        }
    }

    private val _remote = MutableStateFlow<RemoteInfo?>(null)
    /** 电脑最近一次报告的远程访问状态 */
    val remote: StateFlow<RemoteInfo?> = _remote.asStateFlow()

    companion object {
        const val VIRTUAL_HOST = "rp.invalid"
        const val VIRTUAL_BASE = "http://$VIRTUAL_HOST"
        /** 先只试局域网这么久 */
        private const val LAN_HEAD_MS = 400L

        /**
         * 多久一个字节都没收到就算这条连接断了（信号差、进隧道时系统不会说）。电脑边做边给的（缩略图、转图片、预览图）要等久一点。
         * 读文件给 10 秒：电脑的硬盘刚睡醒时可能更久，但断了会从原处接着读，第二次它已经醒了。
         */
        fun silentLimitSec(path: String): Int = when (path) {
            "/api/stream" -> 10
            "/api/info", "/api/list", "/api/search", "/api/under", "/api/shuffle", "/api/remote", "/api/progress", "/api/lyrics", "/api/file" -> 20
            "/api/transcode" -> 30
            else -> 60
        }

        /** 请求断在半路，马上再来一次多半就好（纯函数，便于测试）。图片本身坏了的不算 */
        fun worthRetry(e: Throwable): Boolean =
            !e.javaClass.name.startsWith("android.graphics") && e !is java.io.FileNotFoundException && (lostConnection(e, false) || e is java.net.SocketTimeoutException)

        /**
         * 请求失败是不是说明「这个地址不通了」，要重新选路（纯函数，便于测试）。
         * 不算的：被取消的（快速滑过的缩略图）、读取超时（转码可能要等很久）、电脑返回的错误、本来就判定离线的。
         * 连接超时、连不上、连接被重置、证书握手失败都算。
         */
        fun lostConnection(e: Throwable, canceled: Boolean): Boolean = when {
            canceled -> false
            e is ApiException || e is OfflineException -> false
            e is java.net.SocketTimeoutException -> e.message?.contains("connect", ignoreCase = true) == true
            e is java.io.InterruptedIOException -> false
            else -> e is java.io.IOException
        }

        fun sslContext(tm: X509TrustManager): SSLContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
    }
}

@kotlinx.serialization.Serializable
data class RemoteInfo(
    val httpsPort: Int = 8688,
    val fingerprint: String = "",
    val allowPublic: Boolean = false,
    val ipv6: List<String> = emptyList(),
    /** 组网地址（Tailscale 等）：手机装了同一个组网就能连，不用开外网访问 */
    val overlay: List<String> = emptyList(),
    /** 电脑在内置组网（留灯自带的 Tailscale）里的地址 */
    val tailnet: List<String> = emptyList(),
    val ipv4: String = "",
    val ddnsHost: String = "",
    val origin: String = "",
    val device: RemoteDevice = RemoteDevice(),
)

@kotlinx.serialization.Serializable
data class RemoteDevice(val name: String = "", val remote: Boolean = true, val editLyrics: Boolean = true)
