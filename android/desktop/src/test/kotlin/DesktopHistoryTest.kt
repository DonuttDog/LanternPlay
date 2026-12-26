import app.remoteplayer.data.Favorite
import app.remoteplayer.data.NextUp
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.Root
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.storage.DesktopStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 记录收进共用模块以后：旧文件照样能读，写出来的旧版也能读；清除时各清各的 */
class DesktopHistoryTest {
    private val pub = Root("lib-a", "电影")
    private val priv = Root("lib-p", "另一个")
    private fun temp() = kotlin.io.path.createTempDirectory("desk").toFile()
    private fun withPrivate() = DesktopStore(temp()).also { it.private.setPrivate(priv.key, "C:/p", clear = false) }

    // 0.27.0 的样子，用来确认旧版能读现在写的文件
    @Serializable data class OldPosition(val posMs: Long, val durMs: Long, val at: Long)
    @Serializable data class OldData(
        val positions: Map<String, OldPosition>, val watched: Set<String>, val nextUp: Map<String, NextUp>, val reading: Map<String, ReadSpot>,
        val listening: Map<String, OldPosition>, val favorites: List<Favorite>, val offContinue: Map<String, Long>, val continueCleared: Long, val volume: Int,
    )

    private val old = """{
        "volume": 37,
        "recents": [{"root":"lib-a","path":"剧/1.mkv","name":"1.mkv","at":9,"title":"电影"}],
        "positions": {"lib-a:剧/1.mkv":{"posMs":600000,"durMs":3600000,"at":100}},
        "watched": ["lib-a:剧/0.mkv"],
        "nextUp": {"lib-a:剧":{"path":"剧/1.mkv","time":7,"after":null}},
        "reading": {"lib-a:漫画":{"path":"漫画/3.jpg","index":2,"count":9,"updated":5,"before":1}},
        "listening": {"lib-a:书.mp3":{"posMs":700000,"durMs":7200000,"at":200}},
        "favorites": [{"root":"lib-a","path":"剧/1.mkv","name":"1.mkv","folder":false}],
        "offContinue": {"lib-a:x.mkv":3},
        "continueCleared": 2
    }"""

    @Test fun oldFileReadsAndOldVersionReadsBack() {
        val dir = temp()
        val file = File(dir, "desktop.json").apply { writeText(old) }
        val s = DesktopStore(dir)
        assertEquals(37, s.data.value.volume)
        assertEquals(1, s.data.value.recents.size)
        s.records.position(pub, "剧/1.mkv")!!.let { assertEquals(listOf(600_000L, 3_600_000L, 100L), listOf(it.positionMs, it.durationMs, it.updated)) }
        assertEquals(700_000L, s.records.listening(pub, "书.mp3")?.positionMs)
        assertEquals(ReadSpot("漫画/3.jpg", 2, 9, 5, 1), s.records.readSpot(pub, "漫画"))
        assertTrue(s.records.isFavorite(pub, "剧/1.mkv"))
        s.flush()
        val lenient = Json { ignoreUnknownKeys = true }
        assertEquals(lenient.decodeFromString<OldData>(old), lenient.decodeFromString<OldData>(file.readText()))
        assertFalse("不多套一层", "\"history\"" in file.readText())
        assertEquals(s.history, DesktopStore(dir).history)
    }

    /** 普通库的三个清除按钮不动私密库的，私密库的在私密页里清 */
    @Test fun clearingNormalKeepsPrivate() {
        val s = withPrivate()
        for (r in listOf(pub, priv)) {
            s.records.savePosition(r, "a.mkv", 600_000, 3_600_000); s.records.setWatched(r, "b.mkv", true); s.records.setNextUp(r, "", "c.mkv")
            s.records.saveReadSpot(r, "漫画", "漫画/9.jpg", 9, 20)
            s.records.saveListening(r, "书.mp3", 600_000, 7_200_000)
        }
        s.records.clearPositions(); s.records.clearReading(); s.records.clearRecents(music = true)
        val h = s.history
        for (keys in listOf(h.positions.keys, h.watched, h.nextUp.keys, h.reading.keys, h.listening.keys)) assertEquals(setOf(priv.key), keys.map { it.substringBefore(':') }.toSet())
        s.records.clearAllHistory()
        assertTrue(s.history.run { positions.isEmpty() && watched.isEmpty() && nextUp.isEmpty() && reading.isEmpty() && listening.isEmpty() })
    }

    /** 私密库不许记进度、并清掉已有的：「看过」的勾也去掉；普通库的不动 */
    @Test fun progressOffClearsWatched() {
        val s = withPrivate()
        s.records.savePosition(priv, "p.mkv", 3_599_000, 3_600_000); s.records.savePosition(pub, "a.mkv", 3_599_000, 3_600_000)
        s.private.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true)
        assertEquals(setOf(pub.itemKey("a.mkv")), s.history.watched)
        assertNotNull(s.privacy.data.value.roots[priv.key])
    }

    /** 清除记录、设为私密并清掉记录，都留着收藏；不再管理这个库才删 */
    @Test fun onlyForgetTakesFavorites() {
        val s = DesktopStore(temp())
        s.records.toggleFavorite(priv, "a.mkv", "a.mkv", false); s.records.toggleFavorite(pub, "a.mkv", "a.mkv", false)
        s.records.savePosition(priv, "a.mkv", 600_000, 3_600_000)
        s.records.clearHistoryOf(priv.key)
        assertNull(s.records.position(priv, "a.mkv")); assertTrue(s.records.isFavorite(priv, "a.mkv"))
        s.records.savePosition(priv, "a.mkv", 600_000, 3_600_000)
        s.private.setPrivate(priv.key, "C:/p", clear = true)
        assertNull(s.records.position(priv, "a.mkv")); assertTrue(s.records.isFavorite(priv, "a.mkv"))
        s.private.removeLibrary(priv.key)
        assertFalse(s.records.isFavorite(priv, "a.mkv")); assertTrue(s.records.isFavorite(pub, "a.mkv"))
    }
}
