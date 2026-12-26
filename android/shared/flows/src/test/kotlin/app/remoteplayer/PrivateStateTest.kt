package app.remoteplayer

import app.remoteplayer.data.Favorite
import app.remoteplayer.data.History
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextUp
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.SavedPosition
import app.remoteplayer.data.Shelf
import app.remoteplayer.novel.NovelRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateStateTest {
    private val state = PrivateState(mapOf("p" to "D:\\密\\"), hasPin = true, direct = "file")

    /** 哪种文件算私密 */
    @Test fun whatIsPrivate() {
        assertTrue(state.isPrivate("p", "a.mkv")); assertTrue(state.isPrivate("p", ""))
        assertTrue(state.isPrivate("file", "d:/密/子/a.mkv")); assertTrue(state.isPrivate("file", "D:\\密\\a.mkv")); assertTrue(state.isPrivate("file", "D:/密"))
        assertFalse(state.isPrivate("file", "D:/密码/a.mkv")); assertFalse(state.isPrivate("a", "D:/密/a.mkv"))
        assertFalse("直接打开的不归在哪个库", state.isPrivateLibrary("file"))
        // 不知道文件夹在哪的库（手机），不能把所有直接打开的都算进来
        assertFalse(state.copy(folders = mapOf("p" to "")).isPrivate("file", "D:/a.mkv"))
        assertFalse(state.copy(direct = "").isPrivate("file", "D:/密/a.mkv"))
    }

    /** 哪种文件 × 锁没锁 × 放开什么 */
    @Test fun everyAnswer() {
        val files = listOf("a" to "a.mkv", "file" to "D:/别的/a.mkv", "p" to "a.mkv", "file" to "D:/密/a.mkv")
        for ((root, path) in files) for (unlocked in listOf(false, true)) for (all in listOf(false, true)) {
            val s = state.copy(unlocked = unlocked, allowed = if (all) PrivateAllow.entries.toSet() else emptySet())
            val private = root == "p" || "密" in path
            val at = "$root:$path 解锁=$unlocked 放开=$all"
            assertEquals(at, private && !unlocked, s.hidden(root, path))
            for (w in PrivateAllow.entries) assertEquals("$at $w", private && !all, s.blocks(root, path, w))
            assertEquals(at, !private || all, s.keepsProgress(root, path))
            assertEquals(at, !private || (all && root == "p"), s.keepsRecent(root, path))
            assertEquals("解锁、放开了也不能到私密页外面 $at", !private, s.recordable(root, path))
        }
        assertEquals(1, state.count); assertEquals(listOf("p"), state.eachLibrary { it })
    }

    @Test fun switchesAreIndependent() {
        for (w in PrivateAllow.entries) {
            val s = state.copy(allowed = setOf(w))
            for (o in PrivateAllow.entries) assertEquals(o != w, s.blocks("p", "a", o))
        }
    }

    @Test fun concealedOnlyWhenHiddenLockedAndThereIsSomethingToHide() {
        val s = state.copy(hideEntry = true)
        assertTrue(s.concealed)
        assertFalse("没开「藏起」：照旧显示「私密媒体库」卡片", s.copy(hideEntry = false).concealed)
        assertFalse("解锁后一切照常", s.copy(unlocked = true).concealed)
        assertFalse("没有密码（关闭了私密功能）就没什么可藏", s.copy(hasPin = false).concealed)
        assertFalse("一个私密库都没有时隐私设置要照常显示，不然密码和这个开关都找不到", s.copy(folders = emptyMap()).concealed)
    }

    /** 首页的继续、下一集、最近、收藏：私密库的、直接打开的私密文件，一样都不出现；解锁了也一样 */
    @Test fun nothingPrivateOnHome() {
        val keys = listOf("a:普", "p:密", "file:D:/密/密")
        fun <V> each(v: (String) -> V) = keys.associate { k -> v(k.substringAfter(':')).let { k to it } }
        val h = History(
            positions = each { SavedPosition(50, 100, 9) }.mapKeys { it.key + ".mkv" }, reading = each { ReadSpot("$it/1.jpg", 1, 9, 9) },
            nextUp = each { NextUp("$it/2.mkv", 9) }, favorites = keys.map { Favorite(it.substringBefore(':'), it.substringAfter(':'), "", true) },
        )
        val books = each { NovelRecord(updated = 9) }.mapKeys { it.key + ".txt" }
        val recents = keys.flatMap { k -> listOf(MediaType.VIDEO, MediaType.AUDIO).map { RecentEntry(k.substringBefore(':'), k.substringAfter(':') + it, "", 5, it) } }
        for (unlocked in listOf(false, true)) {
            val home = Shelf.home(state.copy(unlocked = unlocked), h, books, recents)
            assertTrue(home.going.size >= 4 && home.recents.isNotEmpty() && home.favorites.size == 1)
            val shown = home.going.map { it.root.key } + home.recents.map { it.root } + home.favorites.map { it.root }
            assertEquals(setOf("a"), shown.toSet())
        }
    }
}
