package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.SavedPosition
import app.remoteplayer.download.DlItem
import app.remoteplayer.download.DlState
import app.remoteplayer.download.Follow
import app.remoteplayer.download.FollowRules
import app.remoteplayer.download.Offline
import app.remoteplayer.storage.RecentItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FollowRulesTest {
    private val folder = "番剧/某番"
    private fun ep(n: Int, size: Long = 100) = FileEntry("第${n}集.mkv", "$folder/第${n}集.mkv", size, 1, type = MediaType.VIDEO)
    // 故意打乱顺序，并混进不是视频的文件：按「第2集 < 第10集」的自然顺序排
    private val items = listOf(ep(10), ep(2), ep(1), ep(3), ep(4), ep(5), ep(6), ep(7), ep(8), ep(9)) +
        FileEntry("片尾曲.mp3", "$folder/片尾曲.mp3", 1, 1, type = MediaType.AUDIO) + FileEntry("封面.jpg", "$folder/封面.jpg", 1, 1, type = MediaType.IMAGE)
    private fun follow(anchor: Int?, done: Boolean = false, count: Int = 3, skip: Set<Int> = emptySet()) =
        Follow("lib-1", "动画", folder, count, anchor?.let { ep(it).path }, done, skip.map { ep(it).path }.toSet())
    private fun dl(n: Int, auto: Boolean, size: Long = 100) =
        ep(n).let { e -> DlItem("lib-1", "动画", e.path, e.name, MediaType.VIDEO, size, 1, file = "x$n", state = DlState.DONE, auto = auto) }
    private fun have(vararg xs: DlItem) = xs.associateBy { it.key }
    private fun nums(l: List<FileEntry>) = l.map { it.name.removePrefix("第").removeSuffix("集.mkv").toInt() }
    private fun keyNums(l: List<String>) = l.map { it.substringAfterLast("第").removeSuffix("集.mkv").toInt() }

    @Test fun startsAtFirstEpisodeWithoutHistory() {
        val p = FollowRules.plan(items, follow(null), emptyMap())
        assertEquals(listOf(1, 2, 3), nums(p.want))
        assertEquals(emptyList<String>(), p.drop)
    }

    @Test fun episodesDeletedOnThePcAreCleanedUp() {
        // 电脑上看完就删了第 1、2 集：手机上自动下的这两集也删；还没看到的第 9 集电脑上删了，先留着
        val left = items.filterNot { it.path == ep(1).path || it.path == ep(2).path || it.path == ep(9).path }
        val p = FollowRules.plan(left, follow(4), have(dl(1, auto = true), dl(2, auto = true), dl(3, auto = true), dl(9, auto = true)))
        assertEquals(listOf(1, 2, 3), keyNums(p.drop).sorted())
    }

    @Test fun windowFollowsTheLastPlayedEpisode() {
        // 正在看第 4 集：备好 4、5、6；之前自动下的 2、3 删掉，自己下的 1 不动
        val p = FollowRules.plan(items, follow(4), have(dl(1, auto = false), dl(2, auto = true), dl(3, auto = true), dl(4, auto = true)))
        assertEquals(listOf(5, 6), nums(p.want))
        assertEquals(listOf(2, 3), keyNums(p.drop).sorted())
        // 第 4 集看完了：从第 5 集起；第 4 集本身先留着（往回拖还能看），下次换集时再删
        val q = FollowRules.plan(items, follow(4, done = true), have(dl(4, auto = true), dl(5, auto = true)))
        assertEquals(listOf(6, 7), nums(q.want))
        assertEquals(emptyList<String>(), q.drop)
        // 最后一集附近：后面不够 3 集就只下剩下的
        assertEquals(listOf(10), nums(FollowRules.plan(items, follow(9, done = true), emptyMap()).want))
    }

    @Test fun skipsUserDeletedAndRefetchesChangedFiles() {
        val p = FollowRules.plan(items, follow(1, skip = setOf(2)), have(dl(3, auto = true, size = 50)))
        // 第 2 集被手动删过：不再下；第 3 集电脑上变了（大小不同）：重新下
        assertEquals(listOf(1, 3), nums(p.want))
    }

    @Test fun anchorThatDisappearedIsPlacedByName() {
        // 最近看的第 4 集在电脑上被删了：按名字放回原位，从第 5 集起
        val p = FollowRules.plan(items.filterNot { it.path == ep(4).path }, follow(4, done = true), emptyMap())
        assertEquals(listOf(5, 6, 7), nums(p.want))
    }

    @Test fun anchorOnlyMovesForward() {
        val f = follow(4)
        assertEquals(follow(5), FollowRules.advance(f, ep(5).path, false)) // 往后：跟上
        assertNull(FollowRules.advance(f, ep(2).path, false)) // 回头重看第 2 集：不动
        assertEquals(follow(4, done = true), FollowRules.advance(f, ep(4).path, true)) // 看完了
        assertNull(FollowRules.advance(follow(4, done = true), ep(4).path, false)) // 看完的再放一遍：还算看完
        assertEquals(follow(10), FollowRules.advance(follow(9, done = true), ep(10).path, false)) // 第 10 集排在第 9 集后面
        assertEquals(follow(1), FollowRules.advance(follow(null), ep(1).path, false))
    }

    @Test fun guessesWhereYouAre() {
        val k = { n: Int -> "lib-1:${ep(n).path}" }
        // 第 3 集有进度，之后又放过第 5 集：取更近的那个。第 5 集没有进度也不当成看完（可能只放了几秒）
        val positions = mapOf(k(3) to SavedPosition(1000, 2000, 100), "lib-1:别的/第9集.mkv" to SavedPosition(1, 2, 999))
        val recents = listOf(RecentItem("lib-1", ep(5).path, "第5集.mkv", 200), RecentItem("lib-1", folder, "某番", 300, folder = true))
        assertEquals(ep(5).path to false, FollowRules.guessAnchor("lib-1", folder, positions, recents))
        assertEquals(ep(3).path to false, FollowRules.guessAnchor("lib-1", folder, positions, recents.take(0)))
        assertNull(FollowRules.guessAnchor("lib-2", folder, positions, recents))
        assertEquals("lib-1:${ep(1).path}", Offline.key("lib-1", ep(1).path))
    }

    /** 追到一集时它还在往电脑上复制，下载会失败；复制完（大小或时间变了）要自己再下，没变的不反复试 */
    @Test fun failedEpisodeIsRetriedOnceItChanged() {
        fun failed(n: Int, size: Long = 100, error: String = "文件大小不对") = dl(n, auto = true, size = size).copy(state = DlState.FAILED, error = error)
        val now = items.map { if (it.path == ep(3).path) it.copy(mtime = 5_000) else it }
        val p = FollowRules.plan(now, follow(1, count = 5), have(failed(1), failed(2, size = 50), failed(3), failed(4, error = Offline.GONE), dl(5, auto = true)))
        assertEquals(listOf(2, 3, 4), nums(p.want))
    }
}
