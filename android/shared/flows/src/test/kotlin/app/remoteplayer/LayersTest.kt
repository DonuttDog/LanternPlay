package app.remoteplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 手机和电脑各自里面的分层：每个文件夹是一层，只能用 [Side.allowed] 里写的那几层。共用模块之间由编译器管，不在这里查。
 * 装配（手机是 App.kt，电脑是 Services.kt）知道所有层，除了界面，别的层都不要回头去用它，要什么就在创建时传进去。
 * 入口（最外面的其余文件，例如 MainActivity）是系统打开 App 的地方，通知、桌面歌词点了要打开它，所以这几层可以用。
 */
class LayersTest {
    private class Side(val src: String, val pkg: String, val allowed: Map<String, Set<String>>, 
        /** 现在就不合规矩的，改好一处删一处，不许加 */
        val known: Set<String> = emptySet(),
        /** 系统创建的服务和接收器，没有人能给它们传东西，只能自己去装配那里拿 */
        val fromSystem: Set<String> = emptySet(),
    )

    private val phone = Side(
        "../../app/src/main/java/app/remoteplayer", "app.remoteplayer",
        mapOf(
            "util" to setOf(),
            "storage" to setOf("util"),
            "net" to setOf("storage", "util"),
            "download" to setOf("net", "storage", "util", ENTRY),
            "library" to setOf("download", "net", "storage", "util"),
            "playback" to setOf("library", "download", "net", "storage", "util", ENTRY),
            "novel" to setOf("library", "storage", "util", ENTRY),
            "lyrics" to setOf("playback", "novel", "storage", "util", ENTRY),
            "update" to setOf("net", "storage", "util", ENTRY),
            "ui" to setOf("playback", "novel", "lyrics", "update", "library", "download", "net", "storage", "util", ROOT, ENTRY),
        ),
        fromSystem = setOf("download/DownloadKeeper.kt", "download/DownloadService.kt", "playback/PlaybackService.kt", "novel/SpeechService.kt"),
    )

    private val desktop = Side(
        "../../desktop/src/main/kotlin/app/remoteplayer/desktop", "app.remoteplayer.desktop",
        mapOf(
            "util" to setOf(),
            "win" to setOf("util"),
            "mpv" to setOf("util"),
            "net" to setOf("util"),
            "storage" to setOf("net", "win", "util"),
            "novel" to setOf("net", "storage", "util"),
            "playback" to setOf("mpv", "net", "storage", "util"),
            "ui" to setOf("playback", "novel", "storage", "net", "mpv", "win", "util", ROOT),
        ),
    )

    @Test fun phoneLayers() = check(phone)
    @Test fun desktopLayers() = check(desktop)

    private fun check(side: Side) {
        val base = File(side.src)
        val files = base.walkTopDown().filter { it.extension == "kt" }.associate { it.relativeTo(base).invariantSeparatorsPath to code(it.readText()) }
        assertTrue("找不到源码 $base", files.size > 20)
        val layers = files.keys.map(::layerOf).toSet() - ROOT - ENTRY
        assertEquals("新建了文件夹，先在上面写清它能用谁", side.allowed.keys.sorted(), layers.sorted())
        // 两端的包名和共用模块有重的（例如 playback），只看本端自己声明的
        val mine = files.entries.groupBy({ layerOf(it.key) }, { names(it.value) }).mapValues { (_, v) -> v.flatten().toSet() }
        val wrong = files.flatMap { (path, text) ->
            val layer = layerOf(path)
            if (layer == ROOT || layer == ENTRY) emptyList()
            else used(side.pkg, text, mine).filter { it != layer && it !in side.allowed.getValue(layer) && !(it == ROOT && path in side.fromSystem) }.map { "$path 用了 $it" }
        }.toSet()
        val gets = side.fromSystem.filter { ROOT !in used(side.pkg, files[it].orEmpty(), mine) }
        assertEquals("不用装配了，从 fromSystem 里删掉", emptyList<String>(), gets)
        assertEquals("这一层不能用那一层", emptyList<String>(), (wrong - side.known).sorted())
        assertEquals("已经改好了，从名单里删掉", emptyList<String>(), (side.known - wrong).sorted())
    }

    private fun layerOf(path: String) = path.substringBefore('/', if (path == "App.kt" || path == "Services.kt") ROOT else ENTRY)

    private fun used(pkg: String, text: String, mine: Map<String, Set<String>>): Set<String> =
        Regex("""(?<![\w.])${Regex.escape(pkg)}((?:\.[a-z]\w*)*)\.(\w+)""").findAll(text).mapNotNull { m ->
            val (path, name) = m.destructured
            val dirs = path.split('.').filter { it.isNotEmpty() }
            // 最外面的在包 [pkg] 里；函数名是小写开头的，会和最后一段混在一起
            val layer = dirs.firstOrNull() ?: if (name in mine[ROOT].orEmpty()) ROOT else ENTRY
            layer.takeIf { name in mine[it].orEmpty() || dirs.lastOrNull() in mine[it].orEmpty() }
        }.toSet()

    private fun names(text: String) =
        Regex("""^(?:@\w+(?:\([^)]*\))? )*(?:[a-z]+ )*?(?:class|object|interface|val|var|fun|typealias) (?:<[^>]*> )?(?:[\w<>?, *]+\.)?(\w+)""", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }.toList()

    private fun code(text: String) = text.replace(Regex("""/\*[\s\S]*?\*/|//.*"""), "").replace(Regex("""^package .*""", RegexOption.MULTILINE), "")

    /** 这个检查自己管用 */
    @Test fun seesImportsAndFullNames() {
        val mine = mapOf("ui" to setOf("HomeScreen", "tag"), ROOT to setOf("App"), ENTRY to setOf("MainActivity"))
        fun of(t: String) = used("app.remoteplayer", code(t), mine)
        assertEquals(setOf("ui"), of("import app.remoteplayer.ui.HomeScreen"))
        assertEquals(setOf("ui"), of("import app.remoteplayer.ui.components.tag"))
        assertEquals(setOf(ROOT), of("val a = app.remoteplayer.App.get()"))
        assertEquals(setOf(ENTRY), of("import app.remoteplayer.MainActivity"))
        assertEquals("注释里提到不算，共用模块的也不算", emptySet<String>(), of("package app.remoteplayer.ui\n// app.remoteplayer.App\nimport app.remoteplayer.playback.PlayQueue"))
        assertEquals(listOf("App", "tag", "of", "Mode"), names("class App : Application() {\n    val inner = 1\n}\nfun Modifier.tag(s: String) = this\ninternal fun <T> of(t: T) = t\nprivate enum class Mode { A }"))
    }

    private companion object { const val ROOT = "装配"; const val ENTRY = "入口" }
}
