import app.remoteplayer.desktop.ui.components.PixelCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelCacheTest {
    private fun cache(max: Long, free: Long = Long.MAX_VALUE) = PixelCache<Int>(max, free) { it.toLong() }

    @Test fun `超过字节数先丢最久没用的`() {
        val c = cache(100)
        c.put("a", 40); c.put("b", 40)
        c["a"] // 刚用过
        c.put("c", 40)
        assertFalse("b" in c)
        assertEquals(40, c["a"]); assertEquals(40, c["c"]); assertEquals(80, c.bytes)
    }

    @Test fun `一张就超了也留着，下一张来了再丢`() {
        val c = cache(100)
        c.put("a", 10); c.put("大图", 300)
        assertFalse("a" in c); assertEquals(300, c["大图"])
        c.put("b", 10)
        assertFalse("大图" in c); assertEquals(10, c.bytes)
    }

    @Test fun `没有图的也记着，同一个地址再放一次不重复算`() {
        val c = cache(100)
        c.put("无图", null)
        assertTrue("无图" in c); assertNull(c["无图"])
        c.put("a", 30); c.put("a", 50)
        assertEquals(50, c.bytes)
    }

    @Test fun `丢掉的攒够了才提醒回收，清空的也算`() {
        val c = cache(100, free = 90)
        c.put("a", 50); c.put("b", 50)
        assertFalse(c.put("c", 50)) // 丢了 50
        assertTrue(c.put("d", 50)) // 又丢 50，够了
        assertFalse(c.put("e", 50)) // 重新攒
        c.clear()
        assertEquals(0, c.bytes); assertFalse("e" in c)
        assertTrue(c.put("f", 1))
    }
}
