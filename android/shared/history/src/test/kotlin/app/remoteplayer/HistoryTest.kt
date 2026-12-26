package app.remoteplayer

import app.remoteplayer.data.Favorite
import app.remoteplayer.data.History
import app.remoteplayer.data.HistoryPart
import app.remoteplayer.data.HistoryScope
import app.remoteplayer.data.NextUp
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.SavedPosition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private fun full(vararg roots: String): History {
        fun <V> all(v: V) = roots.associate { "$it:x:y" to v } // 路径里也有冒号
        val p = SavedPosition(1, 2, 3)
        return History(
            positions = all(p), watched = all(0).keys, nextUp = all(NextUp("a", 1)), reading = all(ReadSpot("a", 1, 2, 3)), listening = all(p),
            favorites = roots.map { Favorite(it, "a", "a", false) }, offContinue = all(5L), continueCleared = 9,
            unsynced = all(0).keys, unsyncedDone = all(0).keys, clearedAt = all(5L),
        )
    }

    /** 上面的样例要填满：给 [History] 加了新的一项却没填，后面的检查看不到它，所以先在这里失败 */
    @Test fun sampleFillsEverything() {
        val all = Json { encodeDefaults = true }.encodeToJsonElement(History.serializer(), full("a")).jsonObject
        assertEquals(emptySet<String>(), all.filterValues { it == JsonArray(emptyList()) || it == JsonObject(emptyMap()) || it == JsonPrimitive(0) || it == JsonPrimitive("") || it == JsonPrimitive(false) || it == JsonNull }.keys)
    }

    /** 每一项都归在某一类里：加了新的一项却忘了说怎么清，这里会失败 */
    @Test fun everythingCanBeCleared() {
        val parts = HistoryPart.entries.toSet()
        assertEquals(History(), full("a", "b").without(parts, HistoryScope.All))
        assertEquals(full("b"), full("a", "b").without(parts, HistoryScope.Only("a")))
        assertEquals(full("p"), full("a", "p").without(parts, HistoryScope.Normal { root, _ -> root == "p" }))
    }

    @Test fun partsAreSeparate() {
        val h = full("a")
        fun off(p: HistoryPart) = h.without(setOf(p), HistoryScope.Only("a"))
        assertEquals(h.copy(reading = emptyMap()), off(HistoryPart.READING))
        assertEquals(h.copy(listening = emptyMap()), off(HistoryPart.LISTENING))
        assertEquals(h.copy(offContinue = emptyMap()), off(HistoryPart.CONTINUE))
        assertEquals(h.copy(favorites = emptyList()), off(HistoryPart.FAVORITES))
        assertEquals(h.copy(positions = emptyMap(), watched = emptySet(), nextUp = emptyMap(), unsynced = emptySet(), unsyncedDone = emptySet(), clearedAt = emptyMap()), off(HistoryPart.VIDEO))
        // 这几类不在 History 里，由各端自己清
        for (p in listOf(HistoryPart.RECENT_VIDEO, HistoryPart.RECENT_MUSIC, HistoryPart.PRIVATE_LISTS, HistoryPart.QUEUE)) assertEquals(h, off(p))
    }

    /** 范围连路径一起看：不在这个库名下、但在它文件夹里的也算 */
    @Test fun scopeSeesPaths() {
        val at = SavedPosition(1, 2, 3)
        val h = History(positions = mapOf("file:D:/密/1.mkv" to at, "file:D:/别的/1.mkv" to at, "p:1.mkv" to at))
        val inside = { root: String, path: String -> root == "file" && path.startsWith("D:/密/") }
        fun left(s: HistoryScope) = h.without(setOf(HistoryPart.VIDEO), s).positions.keys
        assertEquals(setOf("file:D:/别的/1.mkv"), left(HistoryScope.Only("p", inside)))
        assertEquals(setOf("file:D:/密/1.mkv", "p:1.mkv"), left(HistoryScope.Normal { r, p -> r == "p" || inside(r, p) }))
    }

    @Test fun progress() {
        val r = app.remoteplayer.data.Root("a", "")
        val h = History(positions = mapOf("a:1" to SavedPosition(30, 120, 1), "a:2" to SavedPosition(30, 0, 1)))
        assertEquals(0.25f, h.progressOf(r, "1")); assertEquals(null, h.progressOf(r, "2")); assertEquals(null, h.leftOf(r, "2")); assertEquals(null, h.progressOf(r, "3"))
    }
}
