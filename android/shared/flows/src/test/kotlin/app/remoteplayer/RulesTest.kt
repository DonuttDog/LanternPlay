package app.remoteplayer

import app.remoteplayer.data.MediaType
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.NaturalOrder
import app.remoteplayer.util.TextDecode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 与服务端共用的规则样例（仓库根目录 testdata/rules.json）；服务端那边是 index/rules_test.go、textenc_test.go */
class RulesTest {
    private val rules: JsonObject = Json.parseToJsonElement(File("../../../testdata/rules.json").readText()).jsonObject

    private fun JsonObject.strings(key: String) = this[key]!!.jsonArray.map { it.jsonPrimitive.content }
    private fun JsonArray.strings() = map { it.jsonPrimitive.content }

    @Test fun extensions() {
        val exts = rules["exts"]!!.jsonObject
        assertEquals(exts.strings("video").toSet(), MediaExts.video)
        assertEquals(exts.strings("audio").toSet(), MediaExts.music)
        assertEquals(exts.strings("image").toSet(), MediaExts.image)
        assertEquals(exts.strings("book").toSet(), MediaExts.book)
        assertEquals(exts.strings("subtitle").toSet(), MediaExts.subs)
        assertTrue("电脑播放器多认的图形字幕只是加在后面", MediaExts.playerSubs.containsAll(MediaExts.subs))
        val names = mapOf("video" to MediaType.VIDEO, "audio" to MediaType.AUDIO, "image" to MediaType.IMAGE, "book" to MediaType.BOOK)
        for (c in rules["typeOf"]!!.jsonArray) {
            val (name, type) = c.jsonArray.strings()
            assertEquals(name, names[type], MediaExts.typeOf(name))
        }
    }

    @Test fun notes() {
        val n = rules["notes"]!!.jsonObject
        fun each(key: String, f: (String, Long) -> Unit) =
            n[key]!!.jsonArray.forEach { f(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.content.toLong()) }
        each("yes") { name, size -> assertTrue("$name（$size）应算说明", MediaExts.isNote(name, size)) }
        each("no") { name, size -> assertFalse("$name（$size）应算小说", MediaExts.isNote(name, size)) }
        assertFalse("别的类型不受影响", MediaExts.isNote("说明.mp4", 10))
    }

    @Test fun skip() {
        val s = rules["skip"]!!.jsonObject
        for (n in s.strings("yes")) assertTrue("$n 应跳过", MediaExts.skip(n))
        for (n in s.strings("no")) assertFalse("$n 不应跳过", MediaExts.skip(n))
    }

    @Test fun subtitles() {
        for (c in rules["subtitles"]!!.jsonArray) {
            val o = c.jsonObject
            val video = o["video"]!!.jsonPrimitive.content
            assertEquals(video, o.strings("want"), MediaExts.subsFor(video, o.strings("subs")))
        }
    }

    @Test fun covers() {
        val c = rules["songCovers"]!!.jsonObject
        val songs = c.strings("songs").toSet()
        for (n in c.strings("yes")) assertTrue("$n 应算歌曲封面", MediaExts.isCover(n, songs))
        for (n in c.strings("no")) assertFalse("$n 不应算歌曲封面", MediaExts.isCover(n, songs))
        for (n in c.strings("noSongs")) assertFalse("没有歌时 $n 是普通图片", MediaExts.isCover(n, emptySet()))
        for (f in rules["folderCover"]!!.jsonArray) {
            val o = f.jsonObject
            val want = o["want"]!!.jsonPrimitive.content.ifEmpty { null }
            assertEquals(o.strings("files").toString(), want, MediaExts.pickFolderCover(o.strings("files")))
        }
    }

    @Test fun naturalOrder() {
        for (xs in rules["naturalOrder"]!!.jsonArray) {
            val want = xs.jsonArray.strings()
            assertEquals(want, want.reversed().sortedWith(NaturalOrder))
        }
    }

    @Test fun decode() {
        for (c in rules["decode"]!!.jsonArray) {
            val o = c.jsonObject
            val hex = o["hex"]!!.jsonPrimitive.content
            val bytes = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            assertEquals(o["name"]!!.jsonPrimitive.content, o["text"]!!.jsonPrimitive.content, TextDecode.decode(bytes))
        }
    }
}
