package app.remoteplayer

import app.remoteplayer.data.Below
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaFolder
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextUp
import app.remoteplayer.util.RandomPick
import app.remoteplayer.util.RandomPick.Seen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RandomPickTest {
    private fun video(path: String, vararg names: String) = MediaFolder(path, names.size, names.toList())
    private fun videos(vararg f: MediaFolder, base: String = "") = RandomPick.works(f.toList(), base, "库", MediaType.VIDEO)
    private fun pics(vararg p: String, base: String = "") = RandomPick.works(p.map { MediaFolder(it, 20) }, base, "库", MediaType.IMAGE)
    private val none = Seen(emptyMap(), emptySet())

    @Test fun 一部剧的几季合成一个_从第一季第一集开始() {
        val w = videos(video("剧/第十季", "第1集.mp4"), video("剧/第二季", "第2集.mp4", "第1集.mp4"), video("剧/第一季", "第10集.mp4", "第2集.mp4", "第1集.mp4"), video("别的剧", "EP1.mp4", "EP2.mp4"))
        assertEquals(listOf("剧", "别的剧"), w.map { it.title })
        assertEquals(listOf("剧/第一季/第1集.mp4", "剧/第一季/第2集.mp4", "剧/第一季/第10集.mp4", "剧/第二季/第1集.mp4", "剧/第二季/第2集.mp4", "剧/第十季/第1集.mp4"), w[0].parts)
        val s = videos(video("Show S02 1080p", "Show.S02E01.mkv", "Show.S02E02.mkv"), video("Show S01 1080p", "Show.S01E01.mkv", "Show.S01E02.mkv"))
        assertEquals("Show" to "Show S01 1080p/Show.S01E01.mkv", s.single().title to s.single().parts[0])
    }

    @Test fun 放电影的文件夹每部各算一个() {
        val w = videos(video("电影", "星际穿越.mkv", "八佰.mkv"), video("", "零散.mp4"))
        assertEquals(setOf("电影/星际穿越.mkv", "电影/八佰.mkv", "零散.mp4"), w.map { it.parts.single() }.toSet())
    }

    @Test fun 一个文件夹里有几部剧_还混着电影() {
        val w = videos(video("混", "甲 第1集.mp4", "甲 第2集.mp4", "乙 第1集.mp4", "乙 第2集.mp4", "八佰.mkv", "NCOP.mkv"))
        assertEquals(listOf("混/甲 第1集.mp4", "混/乙 第1集.mp4", "混/八佰.mkv").sorted(), w.map { it.parts[0] }.sorted())
        val one = videos(video("剧", "第1集.mp4", "第2集.mp4", "PV.mp4", "八佰.mkv"))
        assertEquals(listOf("剧/第1集.mp4", "剧/八佰.mkv"), one.map { it.parts[0] })
    }

    @Test fun 特典不单独挑_只有特典时才挑() {
        assertEquals(listOf("剧"), videos(video("剧", "第1集.mp4", "第2集.mp4"), video("剧/SP", "x.mp4"), video("剧/特典映像", "y.mp4")).map { it.title })
        assertEquals(listOf("甲", "乙"), pics("漫/甲", "漫/乙", "漫/乙/Scans").map { it.title })
        assertEquals(listOf("x"), videos(video("SP", "x.mp4")).map { it.title })
        // 别处的正片不影响
        assertEquals(2, videos(video("甲/SP", "x.mp4"), video("乙", "第1集.mp4", "第2集.mp4")).size)
    }

    @Test fun 漫画分话的合成一个_单话的各算一个() {
        val w = pics("作者/长篇/第10话", "作者/长篇/第2话 重逢", "作者/长篇/第1话 开端", "作者/单话甲", "作者/单话乙")
        assertEquals(listOf("长篇", "单话甲", "单话乙"), w.map { it.title })
        assertEquals(listOf("作者/长篇/第1话 开端", "作者/长篇/第2话 重逢", "作者/长篇/第10话"), w[0].parts)
        assertEquals(listOf("某某"), pics("某某 2", "某某 1").map { it.title })
        // 展会编号、年份不是第几话
        assertEquals(2, pics("(C99) [甲] 作品", "(C97) [乙] 作品").size)
        assertEquals(2, pics("(第12回某展) 甲", "(第13回某展) 乙").size)
        assertEquals(2, pics("旅行 2023", "旅行 2024").size)
        // 全部打乱时随便哪一话
        assertEquals(3, RandomPick.works(listOf("长篇/第1话", "长篇/第2话", "甲").map { MediaFolder(it, 9) }, "", "库", MediaType.IMAGE, whole = true).size)
    }

    @Test fun 专辑分好几张碟() {
        val w = RandomPick.works(listOf("歌/专辑甲/CD2", "歌/专辑甲/CD1", "歌/专辑乙", "歌").map { MediaFolder(it, 9) }, "歌", "歌", MediaType.AUDIO)
        assertEquals(listOf("专辑甲", "专辑乙", "歌"), w.map { it.title })
        assertEquals(listOf("歌/专辑甲/CD1", "歌/专辑甲/CD2"), w[0].parts)
    }

    @Test fun 没看过的优先_一轮不重复() {
        val w = pics("甲", "乙", "丙", "丁")
        val seen = Seen(mapOf("甲" to 5L), setOf("乙"))
        repeat(30) { s ->
            val r = Random(s); val drawn = linkedSetOf<String>()
            val got = List(4) { RandomPick.choose(w, seen, drawn, r)!! }
            assertEquals(setOf("丙", "丁"), got.take(2).map { it.part }.toSet())
            assertEquals(setOf("甲", "乙"), got.drop(2).map { it.part }.toSet())
            assertTrue(got.first { it.part == "甲" }.again); assertFalse(got.first { it.part == "乙" }.again)
            // 新一轮：第一个不是刚挑过的那个
            assertTrue(RandomPick.choose(w, seen, drawn, r)!!.part != got.last().part)
        }
        assertNull(RandomPick.choose(emptyList(), none, linkedSetOf()))
        val one = linkedSetOf<String>()
        repeat(3) { assertEquals("甲", RandomPick.choose(pics("甲"), none, one)!!.part) }
    }

    @Test fun 看到一半的接着看_看完的从头() {
        val w = videos(video("剧/第1季", "第1集.mp4", "第2集.mp4"), video("剧/第2季", "第1集.mp4", "第2集.mp4")).single()
        fun at(seen: Seen) = RandomPick.start(w, seen).let { it.part to it.again }
        assertEquals("剧/第1季/第1集.mp4" to false, at(none))
        val key = { p: String -> "a:$p" }
        val half = mapOf(key("剧/第1季/第1集.mp4") to 3L, key("剧/第1季/第2集.mp4") to 9L, "b:剧/第2季/第2集.mp4" to 99L)
        assertEquals("剧/第1季/第2集.mp4" to true, at(RandomPick.seen("a", half, emptySet())))
        assertEquals("剧/第2季/第2集.mp4" to true, at(RandomPick.seen("a", half, emptySet(), mapOf("a:剧/第2季" to NextUp("剧/第2季/第2集.mp4", 20), "b:剧/第1季" to NextUp("剧/第1季/第1集.mp4", 50)))))
        // 第一季看完了：接第二季
        assertEquals("剧/第2季/第1集.mp4" to true, at(Seen(emptyMap(), w.parts.take(2).toSet())))
        assertEquals("剧/第1季/第1集.mp4" to false, at(Seen(emptyMap(), w.parts.toSet())))
    }

    @Test fun 手机上的文件整理成一样的列表() {
        fun f(p: String) = FileEntry(p.substringAfterLast('/'), p)
        val files = listOf("零散.mp4", "剧/第1集.mp4", "专辑/a.mp3", "专辑/1.jpg", "专辑/2.jpg", "专辑/3.jpg", "漫/1.jpg", "漫/2.jpg", "漫/3.jpg", "两张/1.jpg", "两张/2.jpg", "书/x.txt").map(::f)
        assertEquals(Below(1, 1, 1), RandomPick.below(files, ""))
        assertEquals(listOf(MediaType.VIDEO, MediaType.AUDIO, MediaType.IMAGE), RandomPick.below(files, "").types)
        assertEquals(listOf(MediaFolder("", 1, listOf("零散.mp4")), MediaFolder("剧", 1, listOf("第1集.mp4"))), RandomPick.folders(files, MediaType.VIDEO))
        assertEquals(listOf(MediaFolder("漫", 3)), RandomPick.folders(files, MediaType.IMAGE))
    }

    @Test fun 只有一部剧的几季时没得挑() {
        assertTrue(RandomPick.single(listOf("第1季", "第2季", "SP"), own = false))
        assertFalse(RandomPick.single(listOf("第1季", "第2季"), own = true))
        assertFalse(RandomPick.single(listOf("甲", "乙"), own = false))
        assertFalse(RandomPick.single(listOf("第1季"), own = false))
        assertFalse(RandomPick.single(emptyList(), own = false))
    }
}
