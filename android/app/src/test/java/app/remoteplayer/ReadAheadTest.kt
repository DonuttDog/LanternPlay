package app.remoteplayer

import app.remoteplayer.ui.ReadAhead
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadAheadTest {
    @Test fun nearestFirstOneAtATime() = runBlocking {
        val asked = mutableListOf<Int>()
        val gate = mutableMapOf<Int, CompletableDeferred<Boolean>>()
        val a = ReadAhead(10) { i -> asked += i; gate.getOrPut(i) { CompletableDeferred() }.await() }
        val job = launch { a.run() }
        suspend fun settle() = repeat(20) { yield() }
        a.at(0); settle()
        assertEquals("一次只取一张", listOf(1), asked)
        a.at(4); settle()
        assertEquals("翻走了，正在取的也不扔", listOf(1), asked)
        gate.getValue(1).complete(true); settle()
        assertEquals("接着按新位置取最近的", listOf(1, 5), asked)
        gate.getValue(5).complete(false); settle() // 没取到：先取别的，翻页后再试
        gate.getValue(6).complete(true); settle(); gate.getValue(7).complete(true); settle(); gate.getValue(3).complete(true); settle()
        assertEquals(listOf(1, 5, 6, 7, 3), asked)
        gate[5] = CompletableDeferred(true)
        a.at(6); settle()
        assertEquals("取过的不再取，没取到的再试", listOf(1, 5, 6, 7, 3, 8), asked)
        gate.getValue(8).complete(true); settle(); gate.getValue(9).complete(true); settle()
        assertEquals(listOf(1, 5, 6, 7, 3, 8, 9, 5), asked)
        job.cancel()
    }

    @Test fun staysInside() {
        assertEquals(listOf(1, 2, 3), ReadAhead.order(0, 10))
        assertEquals(listOf(8), ReadAhead.order(9, 10))
        assertEquals(emptyList<Int>(), ReadAhead.order(0, 1))
    }
}
