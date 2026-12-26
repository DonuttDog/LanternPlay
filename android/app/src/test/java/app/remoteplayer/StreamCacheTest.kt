package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.net.Route
import app.remoteplayer.playback.StreamCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamCacheTest {
    private val root = Root("lib-1", "动画")
    private val file = FileEntry("第1集.mkv", "番/第1集.mkv", size = 123, mtime = 456)
    private val url = "https://100.64.0.2:8688/api/stream?root=lib-1&path=%E7%95%AA&token=x"
    private val gb = 1L shl 30

    @Test fun cachesOnlyRemoteDirectStreams() {
        assertEquals("lib-1:番/第1集.mkv:123:456", StreamCache.keyFor(root, file, url, Route.TAILNET, false, gb))
        assertEquals("lib-1:番/第1集.mkv:123:456", StreamCache.keyFor(root, file, url, Route.REMOTE, false, gb))
        assertNull(StreamCache.keyFor(root, file, url, Route.LAN, false, gb)) // 在家
        assertNull(StreamCache.keyFor(root, file, url, null, false, gb)) // 没连上
        assertNull(StreamCache.keyFor(root, file, url, Route.TAILNET, true, gb)) // 私密库
        assertNull(StreamCache.keyFor(root, file, url, Route.TAILNET, false, 0)) // 关了
        assertNull(StreamCache.keyFor(root, file, url.replace("/api/stream", "/api/transcode"), Route.TAILNET, false, gb)) // 转码
        assertNull(StreamCache.keyFor(root, file, "file:///data/x.mkv", Route.TAILNET, false, gb)) // 已下载
        assertNull(StreamCache.keyFor(Root("local-1", "本机"), file, url, Route.TAILNET, false, gb)) // 本机库
        assertNull(StreamCache.keyFor(root, FileEntry("第1集.mkv", "番/第1集.mkv"), url, Route.TAILNET, false, gb)) // 不知道大小和时间
        // 电脑上的文件改了（大小或时间变了）就是另一个键，不会读到旧的
        assertEquals("lib-1:番/第1集.mkv:999:456", StreamCache.keyFor(root, file.copy(size = 999), url, Route.TAILNET, false, gb))
    }
}
