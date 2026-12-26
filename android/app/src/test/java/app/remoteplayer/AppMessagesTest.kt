package app.remoteplayer

import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Notice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppMessagesTest {
    /** 提示淡出时按钮还点得到：连点两下「撤销」只能撤销一次，不然同一首歌会放回队列两次 */
    @Test fun undoOnce() {
        var n = 0
        val undo = Notice.undo("已移出") { n++ }
        AppMessages.show(undo)
        AppMessages.act(undo); AppMessages.act(undo)
        assertEquals(1, n); assertNull(AppMessages.current)
        // 已经换成别的提示了：旧的不再起作用
        val old = Notice.undo("旧的") { n++ }
        AppMessages.show(old); AppMessages.show("新的"); AppMessages.act(old)
        assertEquals(1, n)
    }
}
