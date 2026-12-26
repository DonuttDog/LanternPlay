package app.remoteplayer.net

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import app.remoteplayer.data.FoundServer

/** 向局域网广播询问，收集回复的留灯服务端（与服务端 discovery 包对应）。 */
object Discovery {
    private const val PORT = 8687
    private const val PROBE = "REMOTEPLAYER_DISCOVER"

    suspend fun scan(context: Context, timeoutMs: Int = 1500): List<FoundServer> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("remoteplayer-discovery").apply { setReferenceCounted(false) }
        val found = LinkedHashMap<String, FoundServer>()
        // 手机自己的 IPv4 网段前缀（前三段），用来挑同网段的电脑地址
        val myPrefixes = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .mapNotNull { a -> a.hostAddress?.takeIf { '.' in it && ':' !in it }?.substringBeforeLast('.') }
                .toSet()
        }.getOrDefault(emptySet())
        try {
            lock.acquire()
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 300
                val data = PROBE.toByteArray()
                val targets = buildSet {
                    add(InetAddress.getByName("255.255.255.255"))
                    NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { ni ->
                        if (ni.isUp && !ni.isLoopback) ni.interfaceAddresses.mapNotNullTo(this) { it.broadcast }
                    }
                }
                repeat(2) { for (t in targets) runCatching { sock.send(DatagramPacket(data, data.size, t, PORT)) } }
                val buf = ByteArray(1024)
                val end = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < end) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    runCatching {
                        val o = Json.parseToJsonElement(String(pkt.data, 0, pkt.length)).jsonObject
                        if (o["app"]?.jsonPrimitive?.content == "RemotePlayer") {
                            val port = o["port"]?.jsonPrimitive?.int ?: 8686
                            val src = pkt.address.hostAddress ?: return@runCatching
                            val addrs = o["addrs"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                            val ip = (listOf(src) + addrs).minBy { rank(it, myPrefixes) }
                            val name = o["name"]?.jsonPrimitive?.content ?: ip
                            val url = "http://$ip:$port"
                            val prev = found[name]
                            if (prev == null || rank(hostOf(prev.url), myPrefixes) > rank(ip, myPrefixes)) found[name] = FoundServer(name, url)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { lock.release() }
        }
        // 同一台电脑可能从多个网卡回包：已按名称去重，每台保留最合适的地址
        found.values.toList()
    }

    private fun hostOf(url: String) = url.substringAfter("://").substringBefore(":")

    /** 地址优先级：与手机同网段 > 常见局域网段 > 其他 > 169.254 本地链路 */
    private fun rank(ip: String, mine: Set<String>): Int = when {
        ip.substringBeforeLast('.') in mine -> 0
        ip.startsWith("192.168.") -> 1
        ip.startsWith("10.") -> 2
        ip.startsWith("172.") -> 3
        ip.startsWith("169.254.") -> 9
        else -> 5
    }
}
