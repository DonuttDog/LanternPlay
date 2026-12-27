package app.remoteplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    init { PhoneTexts.use() }

    @Test
    fun versionCompare() {
        val u = app.remoteplayer.update.Updater
        assertTrue(u.isNewer("0.2.0", "0.1.0"))
        assertTrue(u.isNewer("0.10.0", "0.9.9"))
        assertTrue(u.isNewer("1.0", "0.99.99"))
        assertFalse(u.isNewer("0.1.0", "0.1.0"))
        assertFalse(u.isNewer("0.1.0", "0.2.0"))
    }

    @Test fun installRules() {
        val r = app.remoteplayer.update.InstallRules
        val next = app.remoteplayer.update.InstallRules.Next.entries.associateBy { it.name }
        fun check(want: String, silent: Boolean, busy: Boolean, forced: Boolean) =
            org.junit.Assert.assertEquals(next[want], r.next(silent, busy, forced))
        check("NOW", silent = true, busy = false, forced = false)
        check("WAIT", silent = true, busy = true, forced = false) // 正在看或听：不打断
        check("NOW", silent = true, busy = true, forced = true)
        // 系统不支持或不答应：总是走原来的安装界面
        for (busy in listOf(false, true)) for (forced in listOf(false, true)) check("SYSTEM", silent = false, busy = busy, forced = forced)
    }

    @Test fun reopenOnlyAfterOwnUpdate() {
        val r = app.remoteplayer.update.InstallRules
        assertTrue(r.shouldReopen("0.27.0", 1_000, "0.27.0", 20_000))
        assertFalse(r.shouldReopen("", 0, "0.27.0", 20_000)) // 别的途径装的，或者用户已经离开
        assertFalse(r.shouldReopen("0.27.0", 1_000, "0.26.0", 20_000)) // 没换成
        assertFalse(r.shouldReopen("0.27.0", 1_000, "0.27.0", 3_600_000)) // 很久以前留下的
        assertFalse(r.shouldReopen("0.27.0", 50_000, "0.27.0", 20_000)) // 时间被往回调过
    }

    // 问电脑失败时说清楚原因（GitHub 也查不到时，说那边的 404 对用户没用）
    @Test fun pcFailureMessage() {
        val u = app.remoteplayer.update.Updater
        assertTrue(u.pcFailure(app.remoteplayer.net.OfflineException("内置组网正在连接，稍后再试")).endsWith("内置组网正在连接，稍后再试"))
        org.junit.Assert.assertEquals("电脑端服务版本太旧，不支持更新（HTTP 404）", u.pcFailure(app.remoteplayer.util.SaidException("电脑端服务版本太旧，不支持更新（HTTP 404）")))
        assertTrue(u.pcFailure(java.net.ConnectException("refused")).startsWith("连不上电脑"))
    }
}
