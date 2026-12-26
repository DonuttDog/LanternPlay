package app.remoteplayer

import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.Repeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlayQueueTest {
    private val abcd = listOf("a", "b", "c", "d")
    private fun q(start: Int = 0, repeat: Repeat = Repeat.OFF) = PlayQueue.of(abcd, start, false, repeat)

    @Test fun sequence() {
        assertEquals("c", q(1).afterEnd()!!.current)
        assertNull(q(3).afterEnd())
        assertEquals("a", q(3, Repeat.ALL).afterEnd()!!.current)
        assertEquals("b", q(1, Repeat.ONE).afterEnd()!!.current)
        // 手动切换不受循环方式影响，到头绕回去
        assertEquals("c", q(1, Repeat.ONE).next().current)
        assertEquals("a", q(3).next().current)
        assertNull("第一个前面没有了，不绕到最后", q(0).previous())
        assertEquals("a", q(1).previous()?.current)
        assertEquals("a", q(3).previous { it == "a" }?.current)
        assertNull(q(3).previous { it == "d" })
        assertNull(PlayQueue<String>().previous())
        assertNull(PlayQueue<String>().afterEnd())
        assertEquals(-1, PlayQueue<String>().next().index)
    }

    @Test fun shuffleRounds() {
        val r = Random(7)
        repeat(50) {
            var x: PlayQueue<String> = PlayQueue.of(abcd, 2, true, Repeat.ALL, r)
            assertEquals("c", x.current)
            val round = MutableList(1) { x.current }
            repeat(3) { x = x.afterEnd(r)!!; round += x.current }
            assertEquals(abcd.toSet(), round.toSet())
            // 下一轮重新洗牌，不连着放同一个
            assertNotEquals(round.last(), x.afterEnd(r)!!.current)
            // 随机但不循环：放完一轮就停
            assertNull(x.copy(repeat = Repeat.OFF).afterEnd(r))
        }
    }

    @Test fun addRemoveMove() {
        val n = q(1).add(listOf("x", "y"), next = true)
        assertEquals(listOf("a", "b", "x", "y", "c", "d"), n.items); assertEquals("b", n.current); assertEquals("x", n.next().current)
        val s = PlayQueue(abcd, listOf(2, 0, 1, 3), 1, shuffle = true).add(listOf("x"), next = true)
        assertEquals("a", s.current); assertEquals("x", s.next().current); assertEquals("b", s.next().next().current)
        assertEquals("y", q(1).add(listOf("y"), next = false).next().next().next().current)
        assertEquals("x", PlayQueue<String>().add(listOf("x"), next = true).current)

        assertEquals("b", q(1).remove(0).current)
        assertEquals("c", q(1).remove(1).current)
        assertEquals("a", q(3).remove(3).current)
        assertTrue(PlayQueue.of(listOf("a"), 0, false, Repeat.OFF).remove(0).isEmpty)

        assertEquals("b", q(1).move(1, 3).current); assertEquals(listOf("a", "c", "d", "b"), q(1).move(1, 3).items)
        val m = PlayQueue(abcd, listOf(3, 1, 0, 2), 1, shuffle = true).move(0, 1)
        assertEquals("b", m.current); assertEquals(listOf("d", "b", "a", "c"), m.inOrder)
    }

    @Test fun filter() {
        val s = PlayQueue(abcd, listOf(2, 0, 1, 3), 1, shuffle = true)
        val f = s.filter { it != "c" }
        assertEquals("a", f.current); assertEquals(listOf("a", "b", "d"), f.inOrder); assertEquals(listOf("a", "b", "d"), f.items)
        assertEquals("b", s.filter { it != "a" }.current)
        assertTrue(s.filter { false }.isEmpty)
    }

    @Test fun shuffleToggleKeepsCurrent() {
        val on = q(2).withShuffle(true)
        assertEquals("c", on.current); assertEquals(abcd.toSet(), on.inOrder.toSet())
        val off = on.next().withShuffle(false)
        assertEquals(on.next().current, off.current); assertEquals(abcd, off.inOrder)
    }

    @Test fun skipTo() {
        assertEquals("c", q(0).skipTo { it >= "c" }!!.current)
        assertNull(q(2).skipTo { it == "a" })
        assertEquals("a", q(2, Repeat.ALL).skipTo { it == "a" }!!.current)
        val one = q(0, Repeat.ONE).skipTo { it == "b" }!!
        assertEquals("b", one.current); assertEquals(Repeat.ONE, one.repeat)
        assertNull(q(0, Repeat.ALL).skipTo { false })
    }

    /** 自己排过的才算 edited；移出后撤销，放回原位，正在放的不变 */
    @Test fun editedAndPutBack() {
        val s = q(1)
        assertTrue(!s.edited)
        assertTrue(!s.next().edited && !s.withShuffle(true).edited)
        assertTrue(s.move(0, 2).edited && s.remove(0).edited && s.add(listOf("x"), next = true).edited)
        assertTrue(PlayQueue<String>().add(listOf("x"), next = false).edited)

        assertEquals(s.items to "b", s.remove(3).putBack(s, 3).let { it.items to it.current })
        assertEquals(s.items to "b", s.remove(0).putBack(s, 0).let { it.items to it.current })
        // 期间换过歌：队列放回去，歌不变
        assertEquals(s.items to "d", s.remove(0).next().next().putBack(s, 0).let { it.items to it.current })
        // 期间又加了一首：放不回原位，排到最后，新加的不丢
        assertEquals(listOf("b", "c", "d", "x", "a"), s.remove(0).add(listOf("x"), next = false).putBack(s, 0).items)
        // 随机：播放顺序也恢复
        val r = PlayQueue(abcd, listOf(2, 0, 1, 3), 1, shuffle = true)
        assertEquals(r.inOrder to "a", r.remove(3).putBack(r, 3).let { it.inOrder to it.current })
    }
}
