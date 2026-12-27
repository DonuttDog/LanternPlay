package app.remoteplayer

import app.remoteplayer.download.Offline
import app.remoteplayer.net.ApiException
import app.remoteplayer.playback.MIXED_QUEUE
import app.remoteplayer.util.Errors
import app.remoteplayer.util.SaidException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/** 哪些报错原样给用户看，不能靠有没有汉字来定 */
class ErrorsTest {
    init { PhoneTexts.use() }

    @Test fun saidInAnyLanguage() {
        assertEquals("File not found", Errors.friendly(ApiException(404, "File not found"), "换成这个"))
        assertEquals("文件不存在", Errors.friendly(ApiException(404, "文件不存在"), "换成这个"))
        assertEquals("Could not save", Errors.friendly(SaidException("Could not save"), "换成这个"))
    }

    @Test fun rawErrorsAreReplaced() {
        assertEquals("换成这个", Errors.friendly(ApiException(500, "HTTP 500", said = false), "换成这个"))
        assertEquals("换成这个", Errors.friendly(IOException("unexpected end of stream"), "换成这个"))
        assertEquals("换成这个", Errors.friendly(IOException("系统给的话"), "换成这个"))
        assertEquals("换成这个", Errors.friendly(SaidException(" "), "换成这个"))
        assertEquals(true, Errors.friendly(IOException("x", SocketTimeoutException("timeout")), "换成这个").startsWith("连接超时"))
    }

    /** 存在旧版本留下的数据里，改了就认不出来 */
    @Test fun savedMarks() {
        assertEquals("电脑上找不到这个文件了", Offline.GONE)
        assertEquals("播放队列", MIXED_QUEUE)
    }
}
