package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.data.SortBy
import app.remoteplayer.data.SortOrder
import app.remoteplayer.util.Pinyin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SortOrderTest {
    private fun f(name: String, size: Long = 0, mtime: Long = 0, added: Long = 0) = FileEntry(name, name, size, mtime, added = added)
    private fun d(name: String, mtime: Long = 0, added: Long = 0) = FolderEntry(name, name, mtime, added = added)
    private fun SortOrder.of(vararg xs: FileEntry) = files(xs.toList()).map { it.name }

    /** 英文和汉字混在一起按 A 到 Z；数字在最前，按数值 */
    @Test fun pinyin() {
        val want = listOf("03 序", "2046", "阿甲", "bad", "Beyond", "北京", "晴天", "Zoo", "周末")
        assertEquals(want, SortOrder(SortBy.PINYIN).folders(want.reversed().map { d(it) }).map { it.name })
        assertEquals(want.reversed(), SortOrder(SortBy.PINYIN, desc = true).folders(want.map { d(it) }).map { it.name })
    }

    @Test fun pinyinKeepsNumbersNatural() {
        val want = listOf("第1集", "第2集", "第02集", "第10集", "第10集 下", "第100集")
        assertEquals(want, SortOrder(SortBy.PINYIN).folders(want.reversed().map { d(it) }).map { it.name })
    }

    /** 读音一样的字不穿插：李、里各自排在一起 */
    @Test fun sameSoundStaysTogether() {
        val got = SortOrder(SortBy.PINYIN).folders(listOf("里程", "李白", "里弄", "李子").map { d(it) }).map { it.name.first() }
        assertEquals(2, got.zipWithNext().count { it.first == it.second })
    }

    @Test fun shorterNameFirstAndCaseIgnored() {
        assertTrue(Pinyin.key("晴天") < Pinyin.key("晴天 现场"))
        assertEquals(Pinyin.key("ABC"), Pinyin.key("abc"))
    }

    /** 时间一样的按名字从前往后，倒过来排时也是；不知道添加时间的用修改时间 */
    @Test fun byTime() {
        val xs = arrayOf(f("第10集", mtime = 5, added = 90), f("第2集", mtime = 9, added = 90), f("旧版电脑端", mtime = 95), f("早", mtime = 99, added = 1))
        assertEquals(listOf("旧版电脑端", "第2集", "第10集", "早"), SortOrder(SortBy.ADDED, desc = true).of(*xs))
        assertEquals(listOf("第10集", "第2集", "旧版电脑端", "早"), SortOrder(SortBy.MTIME).of(*xs))
    }

    /** 按大小排时，文件夹仍按名字从前往后 */
    @Test fun bySize() {
        val o = SortOrder(SortBy.SIZE, desc = true)
        assertEquals(listOf("大", "小"), o.of(f("小", 1), f("大", 9)))
        assertEquals(listOf("a2", "a10"), o.folders(listOf(d("a10"), d("a2"))).map { it.name })
    }

    /** 换一种排序时用它习惯的方向，再点同一种不变 */
    @Test fun pick() {
        assertEquals(SortOrder(SortBy.ADDED, desc = true), SortOrder().pick(SortBy.ADDED))
        assertEquals(SortOrder(SortBy.PINYIN), SortOrder(SortBy.SIZE, desc = true).pick(SortBy.PINYIN))
        assertEquals(SortOrder(SortBy.NAME, desc = true), SortOrder(SortBy.NAME, desc = true).pick(SortBy.NAME))
    }
}
