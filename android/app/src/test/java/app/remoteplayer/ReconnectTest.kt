package app.remoteplayer

import app.remoteplayer.net.Connection
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ReconnectTest {
    /** 断网恢复时网络常常连着变两次：第一次变化时开始的探测失败了，不能让第二次变化也跟着放弃（以前要等半分钟） */
    @Test fun networkChangeDuringProbeIsNotLost() {
        val calls = AtomicInteger()
        val first = CountDownLatch(1); val go = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/api/info") { x ->
            val ok = calls.incrementAndGet() > 1
            if (!ok) { first.countDown(); go.await(5, TimeUnit.SECONDS) }
            val body = (if (ok) """{"app":"RemotePlayer","paired":true}""" else """{"error":"还没好"}""").toByteArray()
            x.sendResponseHeaders(if (ok) 200 else 503, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val s = fakeSettings()
            s.serverUrl.set("http://127.0.0.1:${server.address.port}"); s.token.set("t")
            val c = Connection(s)
            c.invalidate()
            first.await(5, TimeUnit.SECONDS)
            c.invalidate() // 网络又变了，这时第一次还没探测完
            Thread.sleep(200)
            go.countDown()
            repeat(60) { if (c.link.value == null) Thread.sleep(50) }
            assertNotNull(c.link.value)
        } finally { server.stop(0) }
    }

    /** 第一次没连上可能只是慢了一下：过两秒自己再找，不能让首页一直写着连不上（以前要等半分钟） */
    @Test fun firstFailureRetriesSoon() {
        val calls = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/info") { x ->
            val ok = calls.incrementAndGet() > 1
            val body = (if (ok) """{"app":"RemotePlayer","paired":true}""" else """{"error":"还没好"}""").toByteArray()
            x.sendResponseHeaders(if (ok) 200 else 503, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val s = fakeSettings()
            s.serverUrl.set("http://127.0.0.1:${server.address.port}"); s.token.set("t")
            val c = Connection(s)
            assertNull(c.current())
            repeat(100) { if (c.link.value == null) Thread.sleep(50) }
            assertNotNull(c.link.value)
        } finally { server.stop(0) }
    }

    /** 换网时旧连接上没回音的请求马上断开、换新连接，不陪着等到超时（以前打开文件夹要干等 60 秒再报错） */
    @Test fun networkChangeCutsDeadConnections() {
        val calls = AtomicInteger(); val stuck = CountDownLatch(1); val never = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/api/info") { x -> val b = """{"app":"RemotePlayer","paired":true}""".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        server.createContext("/api/lyrics") { x ->
            if (calls.incrementAndGet() == 1) { stuck.countDown(); never.await(30, TimeUnit.SECONDS) }
            runCatching { val b = "[00:01.00]词".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        }
        server.start()
        try {
            val s = fakeSettings(); s.serverUrl.set("http://127.0.0.1:${server.address.port}"); s.token.set("t")
            val c = Connection(s)
            val client = okhttp3.OkHttpClient.Builder().connectionPool(c.pool).socketFactory(c.sockets).retryOnConnectionFailure(false).build()
            val got = Executors.newSingleThreadExecutor().submit<Throwable?> {
                runCatching { client.newCall(okhttp3.Request.Builder().url("http://127.0.0.1:${server.address.port}/api/lyrics").build()).execute().close() }.exceptionOrNull()
            }
            stuck.await(5, TimeUnit.SECONDS)
            c.networkChanged()
            val e = got.get(3, TimeUnit.SECONDS)
            assertNotNull(e); org.junit.Assert.assertTrue("算断线，会自己再来一次", Connection.worthRetry(e!!))
            repeat(60) { if (c.link.value == null) Thread.sleep(50) }
            assertNotNull("之后新开的连接不受影响", c.link.value)
        } finally { never.countDown(); server.stop(0) }
    }

    /** 在外面：家里的地址不回音，不用等它超时，外网那条先通就先用 */
    @Test fun doesNotWaitForHomeAddressWhenAway() {
        val home = java.net.ServerSocket(0) // 连得上但从不回答
        val s = fakeSettings()
        s.serverUrl.set("http://127.0.0.1:${home.localPort}"); s.token.set("t")
        val remote = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        remote.createContext("/api/info") { x -> val b = """{"app":"RemotePlayer","paired":true}""".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        remote.start()
        try {
            val c = Connection(s)
            c.tailnetBases = { listOf("http://127.0.0.1:${remote.address.port}") }
            val t = System.nanoTime(); val l = c.current(); val ms = (System.nanoTime() - t) / 1_000_000
            assertNotNull(l)
            org.junit.Assert.assertEquals(app.remoteplayer.net.Route.TAILNET, l!!.route)
            org.junit.Assert.assertTrue("用了 $ms 毫秒", ms in 350..1400)
        } finally { remote.stop(0); home.close() }
    }
}
