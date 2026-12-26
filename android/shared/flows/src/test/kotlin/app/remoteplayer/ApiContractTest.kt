package app.remoteplayer

import app.remoteplayer.data.ApiJson
import app.remoteplayer.data.Below
import app.remoteplayer.data.FreshImages
import app.remoteplayer.data.FreshItems
import app.remoteplayer.data.FreshLibraries
import app.remoteplayer.data.Library
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaFolder
import app.remoteplayer.data.MediaFolders
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.RemoteProgress
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.ServerInfo
import app.remoteplayer.data.ShuffledFiles
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 接口契约：服务端测试（server/internal/api/contract_test.go）把真实返回存进 testdata/api/，这里用 App 的模型和 [ApiJson] 解析。
 * 除了值对得上，还检查样例里没有客户端不认识的字段（防止服务端改了名、客户端悄悄拿到默认值）。
 */
class ApiContractTest {
    private fun text(name: String) = File("../../../testdata/api/$name").readText()

    /** 不忽略未知字段的解析：[known] 是客户端有意不读的字段（如给旧手机看的 libraries） */
    private fun <T> strict(name: String, ser: KSerializer<T>, vararg known: String): T {
        val strictJson = Json { ignoreUnknownKeys = false; explicitNulls = false; coerceInputValues = true }
        fun strip(e: JsonElement, depth: Int): JsonElement = when {
            e is JsonObject -> JsonObject(e.filterKeys { depth > 0 || it !in known }.mapValues { strip(it.value, depth + 1) })
            e is JsonArray -> JsonArray(e.map { strip(it, depth) })
            else -> e
        }
        val el = strip(Json.parseToJsonElement(text(name)), 0)
        return strictJson.decodeFromJsonElement(ser, el).also {
            assertEquals("宽松解析（App 实际用的）应得到同样的结果", it, ApiJson.decodeFromString(ser, text(name)))
        }
    }

    @Test fun info() {
        val i = strict("info.json", ServerInfo.serializer(), "libraries")
        assertEquals("RemotePlayer", i.app); assertEquals("PC", i.name); assertTrue(i.paired); assertTrue(!i.outdated)
        assertEquals(listOf("video", "music"), i.roots.map { it.id })
        val v = i.roots.first()
        assertEquals(listOf(2, 3, 1, 1), listOf(v.folders, v.videos, v.songs, v.images))
    }

    @Test fun libraries() {
        val ls = strict("libraries.json", ListSerializer(Library.serializer()))
        assertEquals(listOf("视频", "音乐"), ls.map { it.name })
    }

    @Test fun listing() {
        val l = strict("list.json", Listing.serializer())
        assertEquals("video", l.root); assertEquals("动画", l.path); assertEquals("", l.parent)
        assertEquals(listOf("动画/花絮"), l.folders.map { it.path })
        assertEquals(1, l.folders.first().videos)
        val byName = l.items.associateBy { it.name }
        assertEquals(listOf("图.png", "歌.mp3", "第2集.mkv", "第10集.mkv"), l.items.map { it.name })
        assertEquals(listOf("动画/第2集.srt", "动画/第2集.zh.srt"), byName["第2集.mkv"]!!.subs)
        assertEquals("动画/歌.lrc", byName["歌.mp3"]!!.lyrics)
        assertEquals(MediaType.IMAGE, byName["图.png"]!!.type)
        assertEquals(1767323045000L, byName["第10集.mkv"]!!.mtime)
        assertEquals(3L, byName["第10集.mkv"]!!.size)
    }

    @Test fun below() {
        assertEquals(Below(videos = 1), strict("list.json", Listing.serializer()).below)
        val f = strict("under.json", MediaFolders.serializer()).folders
        assertEquals(listOf(MediaFolder("动画", 2, listOf("第2集.mkv", "第10集.mkv")), MediaFolder("动画/花絮", 1, listOf("片段.mp4"))), f)
        val s = strict("shuffle.json", ShuffledFiles.serializer())
        assertEquals(1 to listOf("动画/花絮/片段.mp4"), s.total to s.items.map { it.path })
    }

    @Test fun search() {
        val s = strict("search.json", SearchResult.serializer())
        assertEquals("video", s.root)
        assertEquals(setOf("第2集.mkv", "第10集.mkv"), s.items.map { it.name }.toSet())
    }

    @Test fun fresh() {
        val f = strict("fresh.json", FreshLibraries.serializer())
        val g = f.libs.getValue("video").associateBy { it.path }
        assertEquals(setOf("新书.txt", "动画", "新专辑", "新漫画"), g.keys)
        assertEquals(2, g.getValue("动画").videos); assertTrue(g.getValue("动画").episodes && g.getValue("动画").folder)
        assertEquals(2, g.getValue("新专辑").songs)
        assertEquals(listOf(FreshImages("新漫画/001.jpg", 2)), g.getValue("新漫画").images)
        assertEquals(MediaType.BOOK, g.getValue("新书.txt").type)
        assertEquals(listOf("动画/第11集.mkv", "动画/第12集.mkv"), strict("fresh-in.json", FreshItems.serializer()).items.map { it.path })
    }

    @Test fun progress() {
        val p = strict("progress.json", RemoteProgress.serializer())
        assertEquals(RemoteProgress(found = true, posMs = 0, durMs = 1_440_000, ageMs = 0, finished = true), p)
    }
}
