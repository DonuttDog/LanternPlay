package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.PlayRules
import app.remoteplayer.playback.Previous
import app.remoteplayer.playback.QueueItem
import app.remoteplayer.playback.QueueSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayRulesTest {
    init { ChineseTexts.use() }

    private val items = listOf("1.mp3", "2.mp4", "3.mp3").map { QueueItem(Root.of("lib-a"), FileEntry(it, it, 1, 1)) }
    private fun q(pos: Int) = PlayQueue(items, pos = pos)
    private fun back(pos: Int, at: Long, keeps: Boolean, restart: Boolean = true, ok: (QueueItem) -> Boolean = { true }) =
        when (val p = PlayRules.previous(q(pos), at, keeps, minMs = 5_000, restart, ok)) {
            is Previous.Go -> p.queue.current!!.file.name
            is Previous.Restart -> if (p.canReturn) "从头，能回去" else "从头"
            Previous.Blocked -> "放不出来"
        }

    @Test fun previous() {
        assertEquals("刚开始放的歌", "2.mp4", back(2, 3_000, keeps = false))
        assertEquals("放了一会儿的歌", "从头", back(2, 3_001, keeps = false))
        assertEquals("滑动换歌", "2.mp4", back(2, 60_000, keeps = false, restart = false))
        assertEquals("视频和长音频放到哪都直接换", "1.mp3", back(1, 60_000, keeps = true))
        assertEquals("跳过放不出来的", "1.mp3", back(2, 0, keeps = false) { !it.isVideo })
        assertEquals("前面有，都放不出来", "放不出来", back(2, 60_000, keeps = true) { false })
        assertEquals("第一个，不绕到最后", "从头", back(0, 1_000, keeps = false))
        assertEquals("从头，能回去", back(0, 5_000, keeps = true)); assertEquals("从头", back(0, 4_999, keeps = true))
    }

    @Test fun undoRemove() {
        val before = QueueSnapshot(q(1), "歌", 9_000, 60_000, playing = true)
        val current = before.queue.remove(1)
        assertNull("移出正在放的，没换过：回到那一刻", before.undoRemove(1, current, current))
        assertEquals("换过歌了：只放回去", items, before.undoRemove(1, current, current.jumpTo(0))?.items)
        val other = before.queue.remove(0)
        assertEquals(items, before.undoRemove(0, other, other)?.items)
    }

    @Test fun stopAfterFailures() {
        assertFalse(PlayRules.shouldStop(4, 10)); assertTrue(PlayRules.shouldStop(5, 10))
        assertTrue("两项都放不了就停，不来回跳", PlayRules.shouldStop(2, 2))
    }

    @Test fun added() {
        assertEquals("接下来播放「歌」", PlayRules.added(listOf("歌"), next = true))
        assertEquals("已加入队列 3 个", PlayRules.added(listOf("a", "b", "c"), next = false))
    }
}
