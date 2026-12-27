package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.Root
import app.remoteplayer.data.ShuffledFiles
import app.remoteplayer.data.Watching
import app.remoteplayer.util.Format
import app.remoteplayer.util.RandomPick
import app.remoteplayer.util.RandomPlay
import app.remoteplayer.util.RandomPlay.Records
import app.remoteplayer.util.RandomWay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RandomPlayTest {
    init { ChineseTexts.use() }

    /** 每个测试一个库，挑过的不互相影响 */
    private val root = Root("t" + System.nanoTime(), "库")
    private class Files(vararg paths: String) : RandomPlay.Source {
        val all = paths.map { FileEntry(it.substringAfterLast('/'), it) }
        override suspend fun under(type: MediaType) = RandomPick.folders(all, type)
        override suspend fun shuffled(type: MediaType) = all.filter { it.type == type }.let { ShuffledFiles(it.size, RandomPick.shuffle(it)) }
        override suspend fun files(folder: String) = all.filter { Format.parentOf(it.path) == folder }
    }
    private fun pick(src: Files, type: MediaType, way: RandomWay = RandomWay.SERIES, r: Records = Records()) = runBlocking { RandomPlay.pick(root, "", "库", type, way, src, r) }

    @Test fun 一部剧接着放后面几季_不带别的剧() {
        val src = Files("剧/第1季/第1集.mp4", "剧/第1季/第2集.mp4", "剧/第2季/第1集.mp4", "剧/第2季/第2集.mp4", "剧/第2季/NCOP.mp4")
        val a = pick(src, MediaType.VIDEO)!!
        assertEquals("剧/第1季/第1集.mp4", a.start!!.path)
        assertEquals(listOf("剧/第1季/第1集.mp4", "剧/第1季/第2集.mp4", "剧/第2季/第1集.mp4", "剧/第2季/第2集.mp4"), a.files.map { it.path })
        assertEquals("随机到「剧」", a.note)
        val b = pick(src, MediaType.VIDEO, r = Records(videos = listOf(Watching(root, "剧/第2季/第1集.mp4", 300, 1000, 5))))!!
        assertEquals("剧/第2季/第1集.mp4", b.start!!.path)
        assertEquals("随机到「剧」，接着上次的看", b.note)
    }

    @Test fun 专辑和有声书() {
        val src = Files("甲/CD1/01.mp3", "甲/CD1/02.mp3", "甲/CD2/01.mp3")
        val a = pick(src, MediaType.AUDIO)!!
        assertEquals("甲/CD1/01.mp3" to 3, a.start!!.path to a.files.size)
        val r = Records(listening = mapOf(root.itemKey("甲/CD1/01.mp3") to 3L, root.itemKey("甲/CD1/02.mp3") to 9L))
        assertEquals("甲/CD1/02.mp3", pick(src, MediaType.AUDIO, r = r)!!.start!!.path)
        assertEquals("随机到「甲」，接着上次的放", pick(src, MediaType.AUDIO, r = r)!!.note)
    }

    @Test fun 漫画看到一半的接着看_看完的从头() {
        val src = Files("漫/1.jpg", "漫/2.jpg", "漫/3.jpg", "漫/4.jpg")
        fun at(i: Int) = pick(src, MediaType.IMAGE, r = Records(reading = mapOf(root.itemKey("漫") to ReadSpot("漫/${i + 1}.jpg", i, 4, 9))))!!.let { it.start!!.path to it.again }
        assertEquals("漫/3.jpg" to true, at(2))
        assertEquals("漫/1.jpg" to false, at(3))
        assertEquals("漫/1.jpg" to false, at(0))
    }

    @Test fun 全部打乱() {
        val src = Files("剧/第1集.mp4", "剧/第2集.mp4", "漫/第1话/1.jpg", "漫/第1话/2.jpg", "漫/第1话/3.jpg", "漫/第2话/1.jpg", "漫/第2话/2.jpg", "漫/第2话/3.jpg")
        val v = pick(src, MediaType.VIDEO, RandomWay.ALL)!!
        assertNull(v.start); assertNull(v.note); assertEquals(2, v.files.size)
        // 图片是随便哪一话，从第一张看
        val got = List(2) { pick(src, MediaType.IMAGE, RandomWay.ALL)!! }
        assertEquals(setOf("漫/第1话/1.jpg", "漫/第2话/1.jpg"), got.map { it.start!!.path }.toSet())
        assertEquals("漫/第1话/1.jpg", pick(src, MediaType.IMAGE)!!.start!!.path)
        assertNull(pick(src, MediaType.AUDIO, RandomWay.ALL)); assertNull(pick(src, MediaType.AUDIO))
    }

    @Test fun 太多时说清楚只取了一部分() {
        val many = Files(*Array(1200) { "歌/$it.mp3" })
        assertEquals("一共 1200 个，这次随机取了 1000 个", pick(many, MediaType.AUDIO, RandomWay.ALL)!!.note)
    }
}
