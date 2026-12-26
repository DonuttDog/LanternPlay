package app.remoteplayer

import app.remoteplayer.data.LongAudio
import app.remoteplayer.data.ProgressPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 手机和电脑共用的「看完」规则 */
class ProgressPolicyTest {
    @Test fun finishedRule() {
        // 两小时的片子：剩 3 分钟（片尾字幕）算看完，剩 5 分钟不算
        assertTrue(ProgressPolicy.finished(7_200_000 - 180_000, 7_200_000))
        assertFalse(ProgressPolicy.finished(7_200_000 - 300_000, 7_200_000))
        // 24 分钟一集：剩 15 秒内算看完
        assertTrue(ProgressPolicy.finished(1_440_000 - 10_000, 1_440_000))
        assertFalse(ProgressPolicy.finished(1_440_000 - 90_000, 1_440_000))
        // 20 秒的短视频：不能一打开就算看完
        assertFalse(ProgressPolicy.finished(6_000, 20_000))
        assertTrue(ProgressPolicy.finished(19_000, 20_000))
        assertFalse(ProgressPolicy.finished(0, 0))
    }

    @Test fun localRule() {
        assertEquals(ProgressPolicy.Local.CLEAR, ProgressPolicy.local(3_000, 1_440_000)) // 刚打开就退出
        assertEquals(ProgressPolicy.Local.KEEP, ProgressPolicy.local(600_000, 1_440_000))
        assertEquals(ProgressPolicy.Local.FINISHED, ProgressPolicy.local(1_435_000, 1_440_000))
        assertEquals(ProgressPolicy.Local.FINISHED, ProgressPolicy.local(4_000, 4_400)) // 很短的视频放完也算看完
    }

    @Test fun mergeRule() {
        val now = 1_000_000L
        // 电脑那条更新：采用，时间按电脑那条算
        assertEquals(ProgressPolicy.Merge.Set(60_000, 90_000, now - 1_000), ProgressPolicy.merge(now - 5_000, 60_000, 90_000, 1_000, false, now))
        // 本地更新或一样新：不动
        assertEquals(ProgressPolicy.Merge.Keep, ProgressPolicy.merge(now - 1_000, 60_000, 90_000, 1_000, false, now))
        // 别处看完 / 清掉
        assertEquals(ProgressPolicy.Merge.Clear(true), ProgressPolicy.merge(null, 0, 90_000, 0, true, now))
        assertEquals(ProgressPolicy.Merge.Clear(false), ProgressPolicy.merge(null, 0, 90_000, 0, false, now))
        // 时钟不准导致的负 ageMs 当 0
        assertEquals(ProgressPolicy.Merge.Set(1, 2, now), ProgressPolicy.merge(null, 1, 2, -5_000, false, now))
    }

    @Test fun keepNewest() {
        val m = mapOf("a" to 1L, "b" to 3L, "c" to 2L)
        assertEquals(setOf("b", "c"), ProgressPolicy.newest(m, 2) { it }.keys)
        assertEquals(m, ProgressPolicy.newest(m, 5) { it })
    }

    /** 长音频：够长、放了一会儿、没听完才记 */
    @Test fun longAudioSpot() {
        val hour = 3_600_000L
        assertEquals(600_000L, LongAudio.spot(600_000, hour))
        assertNull("普通的歌不记", LongAudio.spot(200_000, 300_000))
        assertNull("差一点到一刻钟", LongAudio.spot(600_000, LongAudio.MIN_MS - 1))
        assertEquals(600_000L, LongAudio.spot(600_000, LongAudio.MIN_MS))
        assertNull("刚打开", LongAudio.spot(3_000, hour))
        assertNull("听完了", LongAudio.spot(hour - 1_000, hour))
        assertNull("总长还不知道", LongAudio.spot(600_000, 0))
    }
}
