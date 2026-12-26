package app.remoteplayer

import app.remoteplayer.download.PartFetch
import app.remoteplayer.download.RemoteFile
import app.remoteplayer.net.Api
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class PartFetchTest {
    private var body = "0123456789"
    private var modified = 1_700_000_000_000L
    private var lastAuth: String? = "没请求过"
    private fun http(ms: Long) = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC))
    private val part = File.createTempFile("rp-part", ".part").apply { delete() }

    /** 和电脑服务（Go 的 http.ServeContent）一样处理 Range、If-Range */
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/f") { x -> serve(x) }
        createContext("/api/info") { x ->
            lastAuth = x.requestHeaders.getFirst("Authorization")
            val b = """{"app":"RemotePlayer","name":"PC"}""".toByteArray()
            x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}/f"

    private fun serve(x: HttpExchange) {
        val all = body.toByteArray()
        val ifRange = x.requestHeaders.getFirst("If-Range")
        val from = x.requestHeaders.getFirst("Range")?.takeIf { ifRange == null || ifRange.replace("GMT", "").trim() == http(modified).replace("GMT", "").trim() }
            ?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
        x.responseHeaders.set("Last-Modified", http(modified))
        when {
            from == null -> if (x.requestMethod == "HEAD") { x.responseHeaders.set("Content-Length", "${all.size}"); x.sendResponseHeaders(200, -1) } else { x.sendResponseHeaders(200, all.size.toLong()); x.responseBody.write(all) }
            from >= all.size -> { x.responseHeaders.set("Content-Range", "bytes */${all.size}"); x.sendResponseHeaders(416, -1) }
            else -> { x.responseHeaders.set("Content-Range", "bytes $from-${all.size - 1}/${all.size}"); x.sendResponseHeaders(206, (all.size - from).toLong()); x.responseBody.write(all, from, all.size - from) }
        }
        x.close()
    }

    @After fun stop() { server.stop(0); part.delete() }

    private fun get(mtime: Long?) = runBlocking { PartFetch(OkHttpClient()).get(url, part, mtime) }

    @Test fun resumesWhenUnchanged() {
        part.writeText("0123")
        val r = get(modified + 123) // 列表里的时间带毫秒，HTTP 里只到秒
        assertEquals("0123456789", part.readText())
        assertEquals(10L, r.size)
        assertEquals(10L, get(modified).size) // 已经下完了：416
        assertEquals("0123456789", part.readText())
    }

    /** 下到一半时电脑上换了同样大小的另一个版本：不能把两个版本拼在一起 */
    @Test fun startsOverWhenChanged() {
        part.writeText("0123")
        val old = modified
        body = "abcdefghij"; modified += 60_000
        assertEquals(modified, get(old).mtime)
        assertEquals("abcdefghij", part.readText())
    }

    @Test fun convertedImagesAlwaysStartOver() {
        part.writeText("0123")
        body = "abcdefghij"
        get(null)
        assertEquals("abcdefghij", part.readText())
    }

    @Test fun knowsWhenFileIsStillFresh() {
        assertFalse(get(null).fresh)
        val head = runBlocking { PartFetch(OkHttpClient()).head(url) }
        assertEquals(RemoteFile(10, modified), head)
        modified = System.currentTimeMillis() - 5_000
        assertTrue(get(null).fresh)
    }

    /** 已经配对时在配对页上输入别的地址：那可能是任何设备，不能把令牌发过去 */
    @Test fun tokenIsNotSentToTypedAddress() {
        val s = fakeSettings()
        s.token.set("秘密".hashCode().toString())
        runBlocking { Api(s).info("http://127.0.0.1:${server.address.port}") }
        assertNull(lastAuth)
    }
}
