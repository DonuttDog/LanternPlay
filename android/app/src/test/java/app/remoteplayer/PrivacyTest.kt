package app.remoteplayer

import app.remoteplayer.data.PinBackoff
import app.remoteplayer.data.PinHasher
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.storage.readAllowed
import app.remoteplayer.storage.shouldLockAfter
import app.remoteplayer.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyTest {
    @Test fun pinHashMatchesOnlySamePin() {
        val salt = PinHasher.newSalt()
        val h = PinHasher.hash("2468", salt, iter = 1000)
        assertTrue(PinHasher.matches("2468", salt, h, iter = 1000))
        assertFalse(PinHasher.matches("2469", salt, h, iter = 1000))
        // 换盐结果不同
        assertFalse(PinHasher.matches("2468", PinHasher.newSalt(), h, iter = 1000))
    }

    @Test fun pinValidation() {
        assertTrue(PinHasher.valid("1234"))
        assertTrue(PinHasher.valid("123456789012"))
        assertFalse(PinHasher.valid("123"))
        assertFalse(PinHasher.valid("1234567890123"))
        assertFalse(PinHasher.valid("12a4"))
    }

    @Test fun backoffStartsAfterFiveFailures() {
        for (i in 0 until 5) assertEquals(0L, PinBackoff.waitMs(i))
        assertEquals(30_000L, PinBackoff.waitMs(5))
        assertEquals(60_000L, PinBackoff.waitMs(6))
        assertEquals(600_000L, PinBackoff.waitMs(50))
    }

    /** 开关的存盘名一个都不能变：对不上就会悄悄回到默认，把用户关掉的重新打开 */
    @Test fun savedSwitchesKeepTheirNames() {
        val names = mapOf(
            PrivateAllow.DESKTOP_LYRICS to "allowDesktopLyrics", PrivateAllow.STATUS_LYRICS to "allowStatusLyrics", PrivateAllow.MEDIA_INFO to "allowMediaInfo",
            PrivateAllow.CAPTURE to "allowScreenshot", PrivateAllow.PIP to "allowPip", PrivateAllow.HISTORY to "allowHistory",
            PrivateAllow.RECENT_THUMBS to "allowRecentThumbs", PrivateAllow.PROGRESS to "allowProgress",
        )
        assertEquals(PrivateAllow.entries.toSet(), names.keys)
        val default = readAllowed { _, d -> d }
        // 进度、最近看过和缩略图只在解锁后的私密页里用到，默认记；会露到 App 外面的默认都不放开
        assertEquals(setOf(PrivateAllow.PROGRESS, PrivateAllow.HISTORY, PrivateAllow.RECENT_THUMBS), default)
        for ((what, key) in names) {
            assertEquals("关掉 $key", default - what, readAllowed { k, d -> if (k == key) false else d })
            assertEquals("打开 $key", default + what, readAllowed { k, d -> if (k == key) true else d })
        }
    }

    @Test fun parsesGithubRelease() {
        val json = """
            {"tag_name":"v0.7.5","assets":[
              {"name":"RemotePlayer-PC-0.7.5.zip","size":1,"browser_download_url":"https://x/pc.zip"},
              {"name":"RemotePlayer-0.7.5.apk","size":123,"browser_download_url":"https://x/a.apk"}]}
        """.trimIndent()
        val r = Updater.parseGithubRelease(json)!!
        assertEquals("0.7.5", r.version)
        assertEquals("RemotePlayer-0.7.5.apk", r.name)
        assertEquals(123L, r.size)
        assertEquals("https://x/a.apk", r.url)
        assertTrue(Updater.isNewer(r.version, "0.7.1"))
        assertNull(Updater.parseGithubRelease("""{"tag_name":"v1","assets":[]}"""))
    }
}

class PrivateCacheTest {
    private val day = 24 * 3600 * 1000L

    @org.junit.Test fun keepModes() {
        val now = 100 * day
        org.junit.Assert.assertTrue(app.remoteplayer.storage.privateCacheExpired(app.remoteplayer.storage.PrivateCacheKeep.UNTIL_LOCK, true, now, now))
        org.junit.Assert.assertFalse(app.remoteplayer.storage.privateCacheExpired(app.remoteplayer.storage.PrivateCacheKeep.UNTIL_LOCK, false, 0, now))
        org.junit.Assert.assertTrue(app.remoteplayer.storage.privateCacheExpired(app.remoteplayer.storage.PrivateCacheKeep.WEEK, false, now - 8 * day, now))
        org.junit.Assert.assertFalse(app.remoteplayer.storage.privateCacheExpired(app.remoteplayer.storage.PrivateCacheKeep.WEEK, true, now - 2 * day, now))
        org.junit.Assert.assertFalse(app.remoteplayer.storage.privateCacheExpired(app.remoteplayer.storage.PrivateCacheKeep.KEEP, true, now - 80 * day, now))
    }

    // 自动锁：按回到前台时真实离开了多久判断（Handler 的计时在深睡时不走）
    @Test fun lockAfterAway() {
        assertTrue(shouldLockAfter(3 * 3600_000L, 60)) // 息屏几小时
        assertTrue(shouldLockAfter(60_000, 60))
        assertFalse(shouldLockAfter(59_000, 60))
        assertFalse(shouldLockAfter(0, 0)) // 没离开过
        assertTrue(shouldLockAfter(1, 0)) // 立即锁
    }
}
