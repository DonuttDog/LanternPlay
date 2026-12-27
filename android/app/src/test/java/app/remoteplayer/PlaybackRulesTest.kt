package app.remoteplayer

import androidx.media3.common.PlaybackException
import app.remoteplayer.storage.RemoteQuality
import app.remoteplayer.storage.ResumeMode
import app.remoteplayer.playback.AfterRemote
import androidx.media3.common.C
import app.remoteplayer.playback.AutoQuality
import app.remoteplayer.playback.StallClock
import app.remoteplayer.playback.WaitRules
import app.remoteplayer.playback.PlayerFactory.NetRetry
import app.remoteplayer.playback.ErrorRules
import app.remoteplayer.playback.OnError
import app.remoteplayer.playback.ResumePrompt
import app.remoteplayer.playback.ResumeRules
import app.remoteplayer.playback.StartRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRulesTest {
    init { PhoneTexts.use() }

    @Test fun startPlan() {
        // 看着的时候「每次询问」：停着问
        StartRules.plan(isVideo = true, fromMs = null, play = true, auto = false, watching = true, ResumeMode.ASK, savedMs = 60_000).let {
            assertEquals(ResumePrompt(60_000, ask = true), it.prompt); assertEquals(0L, it.fromMs); assertFalse(it.start); assertTrue(it.canResume)
        }
        // 自动下一个 / 后台：退成自动继续，不弹问话
        StartRules.plan(true, null, true, auto = true, watching = true, ResumeMode.ASK, 60_000).let {
            assertEquals(ResumeMode.RESUME_WITH_TOAST, it.mode); assertEquals(60_000L, it.fromMs); assertTrue(it.start)
        }
        StartRules.plan(true, null, true, false, watching = false, ResumeMode.ASK, 60_000).let { assertEquals(60_000L, it.fromMs) }
        // 总是从头
        StartRules.plan(true, null, true, false, true, ResumeMode.ALWAYS_START, 60_000).let {
            assertEquals(null, it.prompt); assertEquals(0L, it.fromMs); assertFalse(it.canResume)
        }
        // 指定了位置（拖动、重试）就不续播；歌曲不续播
        StartRules.plan(true, 5_000, true, false, true, ResumeMode.RESUME_WITH_TOAST, 60_000).let { assertEquals(5_000L, it.fromMs); assertEquals(null, it.prompt) }
        StartRules.plan(false, null, true, false, true, ResumeMode.RESUME_WITH_TOAST, 60_000).let { assertEquals(0L, it.fromMs); assertFalse(it.canResume) }
        // 没有记录
        StartRules.plan(true, null, false, false, true, ResumeMode.ASK, null).let { assertEquals(null, it.prompt); assertFalse(it.start) }
    }

    @Test fun startQuality() {
        assertEquals(0, StartRules.quality(remote = false, RemoteQuality.SAVER) { 2 })
        assertEquals(1, StartRules.quality(remote = true, RemoteQuality.SAVER) { 2 })
        assertEquals(2, StartRules.quality(remote = true, RemoteQuality.AUTO) { 2 })
        assertEquals(0, StartRules.quality(remote = true, RemoteQuality.ORIGINAL) { 2 })
    }

    @Test fun afterRemoteProgress() {
        assertEquals(AfterRemote.Nothing, ResumeRules.afterRemote(changed = false, 90_000, ResumeMode.RESUME_WITH_TOAST, 0))
        assertEquals(AfterRemote.Ask(90_000), ResumeRules.afterRemote(true, 90_000, ResumeMode.ASK, 0))
        assertEquals(AfterRemote.Nothing, ResumeRules.afterRemote(true, null, ResumeMode.ASK, 0)) // 别处看完了：问也没意义
        assertEquals(AfterRemote.Seek(90_000, showPrompt = true), ResumeRules.afterRemote(true, 90_000, ResumeMode.RESUME_WITH_TOAST, 10_000))
        assertEquals(AfterRemote.Seek(0, showPrompt = false), ResumeRules.afterRemote(true, null, ResumeMode.RESUME_WITH_TOAST, 60_000)) // 看完了：从头
        assertEquals(AfterRemote.Nothing, ResumeRules.afterRemote(true, 11_000, ResumeMode.RESUME_WITH_TOAST, 10_000)) // 差不到 3 秒不跳
    }

    @Test fun whenToSaveProgress() {
        assertFalse(ResumeRules.shouldSave(0, asking = false, ended = true, sinceLoadMs = 10_000))
        assertFalse(ResumeRules.shouldSave(60_000, asking = true, ended = false, sinceLoadMs = 10_000))
        assertFalse(ResumeRules.shouldSave(60_000, asking = false, ended = false, sinceLoadMs = 1_000))
        assertTrue(ResumeRules.shouldSave(60_000, asking = false, ended = true, sinceLoadMs = 100))
        assertTrue(ResumeRules.shouldSave(60_000, asking = false, ended = false, sinceLoadMs = 2_000))
    }

    @Test fun errorFallbacks() {
        val io = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        val ioUnknown = PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        val decode = PlaybackException.ERROR_CODE_DECODING_FAILED
        fun d(code: Int, local: Boolean = false, downloaded: Boolean = false, transcoding: Boolean = false, retries: Int = 0) =
            ErrorRules.decide(code, "E", local, downloaded, transcoding, retries)
        assertTrue(d(decode, local = true) is OnError.Fail)
        assertEquals("下载的文件读不出来（连接失败），可以在「已下载」里删掉重新下", (d(io, downloaded = true) as OnError.Fail).reason)
        assertEquals(OnError.Reconnect, d(io)); assertEquals(OnError.Reconnect, d(io, retries = 1))
        assertEquals(OnError.Fail("网络错误（连接失败），请检查电脑是否在线", network = true), d(io, retries = 2))
        assertEquals(OnError.Reconnect, d(ioUnknown)) // 未知 IO 错误只重试一次……
        assertEquals(OnError.Transcode, d(ioUnknown, retries = 1)) // ……然后当成手机放不了，交给电脑转码
        assertEquals(OnError.Transcode, d(decode))
        assertEquals(OnError.Fail("放不了（手机解不了这种编码）"), d(decode, transcoding = true)) // 转码了还不行就是真放不了
        assertEquals(OnError.Reconnect, d(io, downloaded = true, transcoding = true)) // 转码时走的是网络，不是下载的文件
    }

    @Test fun errorReasonsSayWhatHappened() {
        val missing = PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        val http = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        fun reason(o: OnError) = (o as OnError.Fail).reason
        // 本机文件、下载的文件不见了：说清楚，不说成「网络错误」
        assertEquals("找不到这个文件：可能被删了或移走了", reason(ErrorRules.decide(missing, "E", local = true, downloaded = false, transcoding = false, netRetries = 0)))
        assertTrue(reason(ErrorRules.decide(missing, "E", local = false, downloaded = true, transcoding = false, netRetries = 0)).startsWith("手机上下载的文件不见了"))
        // 电脑回了 404 / 401：不重试，直接说原因
        assertTrue(reason(ErrorRules.decide(http, "E", false, false, false, 0, httpStatus = 404)).startsWith("电脑上找不到这个文件"))
        assertTrue(reason(ErrorRules.decide(http, "E", false, false, false, 0, httpStatus = 401)).startsWith("电脑拒绝了这台手机"))
        // 403 可能只是这条线路不行：先重试换线路，最后再报
        assertEquals(OnError.Reconnect, ErrorRules.decide(http, "E", false, false, false, 0, httpStatus = 403))
        assertTrue(reason(ErrorRules.decide(http, "E", false, false, false, 2, httpStatus = 403)).startsWith("电脑不允许访问（HTTP 403）"))
        // 500：先重试两次，再报
        assertEquals(OnError.Reconnect, ErrorRules.decide(http, "E", false, false, false, 0, httpStatus = 500))
        assertEquals(OnError.Fail("电脑出错了（HTTP 500），可以稍后再试", network = true), ErrorRules.decide(http, "E", false, false, false, 2, httpStatus = 500))
        // 认不出的错误码用名字
        assertEquals("ERROR_CODE_X", ErrorRules.describe(-12345, "ERROR_CODE_X"))
    }

    @Test fun autoQuality() {
        var t = 0L
        val q = AutoQuality { t }
        assertEquals(0, q.startLevel("hotel"))
        assertFalse(q.recovered()); t += 30_000; assertFalse(q.recovered()); t += 30_000
        assertTrue("2 分钟里第 3 次卡顿要降档", q.recovered())
        q.lowered(1)
        assertFalse("降档后重新计数", q.recovered())
        t += 5 * 60_000; assertEquals("下一个视频直接从降过的档开始", 1, q.startLevel("hotel"))
        t += 21 * 60_000; assertEquals("20 分钟没再降就升回一档", 0, q.startLevel("hotel"))
        q.lowered(2); assertEquals(0, q.startLevel("mobile")) // 换了网络：从原画试
        // 卡顿间隔超过 2 分钟不累计
        assertFalse(q.recovered()); t += 70_000; assertFalse(q.recovered()); t += 70_000; assertFalse(q.recovered())
        assertEquals(10_000L, q.stallLimitMs(readyOnce = false)); assertEquals(6_000L, q.stallLimitMs(readyOnce = true))
    }

    /** 断网（一个字节都收不到）不算网慢：等多久都不降画质；网回来以后重新计时 */
    @Test fun outageIsNotSlowness() {
        val dead = StallClock(6_000, start = 100)
        repeat(60) { assertFalse(dead.tick(1_000, 100)) }
        assertTrue(dead.dead)
        repeat(3) { assertFalse("网刚回来，还没来得及缓冲够", dead.tick(1_000, 200L + it)) }

        val slow = StallClock(6_000, start = 0)
        var bytes = 0L
        repeat(5) { bytes += 50_000; assertFalse(slow.tick(1_000, bytes)) }
        bytes += 50_000
        assertTrue("一直在收、就是不够快：照旧 6 秒降档", slow.tick(1_000, bytes))
        assertFalse(slow.dead)
    }

    @Test fun waitsForNetworkOnlyWhenItHelps() {
        assertTrue(WaitRules.worth(local = false, network = true, httpStatus = 0))
        assertFalse(WaitRules.worth(local = false, network = true, httpStatus = 403)) // 电脑明确不给
        assertFalse(WaitRules.worth(local = false, network = false, httpStatus = 0)) // 文件本身放不了
        assertFalse(WaitRules.worth(local = true, network = true, httpStatus = 0))
        assertEquals(listOf(3_000L, 5_000L, 15_000L), listOf(0, 1, 50).map(WaitRules::nextMs))
    }

    @Test fun retryAfterDrop() {
        val gone = java.io.IOException(java.net.SocketException("Connection reset"))
        val silent = java.io.IOException(java.net.SocketTimeoutException("timeout"))
        assertEquals(0, NetRetry.delay("/api/stream", gone, 0)) // 连接断了：马上接着读
        assertEquals(1_500, NetRetry.delay("/api/stream", silent, 0)) // 没回音的连接要过一秒才认得出来
        assertEquals(5_000, NetRetry.delay("/api/stream", silent, 5_000))
        assertEquals(C.TIME_UNSET, NetRetry.delay("/api/stream", silent, C.TIME_UNSET))
        assertEquals("转码流接不上，默认会从头重放", C.TIME_UNSET, NetRetry.delay("/api/transcode", gone, 0))
    }
}
