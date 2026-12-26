package app.remoteplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 私密库的名单在 PrivateState 里是 internal，两端拿不到，编译器会拦。这里补上编译器拦不住的绕法：
 * 从 eachLibrary 拼回一份名单、自己造一个 PrivateState 或改成已解锁的、直接看电脑存盘的内容，
 * 还有绕过 PrivateActions 直接改设置（会漏掉清记录、清图片）。
 */
class PrivateUseTest {
    private val ways = listOf(
        """eachLibrary\s*\{\s*it\s*\}""", """eachLibrary\s*\{\s*(\w+)\s*->\s*\1\s*\}""",
        """eachLibrary\s*\{[^}]*(\b(add|put|plus)\w*\s*\(|\+=|\]\s*=[^=])""", """eachLibrary\s*\(""",
        """privacy\s*\.\s*data\b""", """\bPrivateState(\.of)?\(""", """\bcopy\([^)]*\bunlocked\s*=""",
        """\b(savePrivate|saveAllowed|saveOff)\b""",
    ).map(::Regex)

    private fun wrong(code: String) = code.replace(Regex("""//.*"""), "").let { t -> ways.any { it.containsMatchIn(t) } }

    @Test fun onlyAskedThroughPrivateState() {
        val dirs = listOf("../../app/src/main", "../../desktop/src/main", "../../shared-ui").map(::File)
        val files = dirs.flatMap { d -> d.walkTopDown().filter { it.extension == "kt" }.toList().also { assertTrue("找不到源码 $d", it.isNotEmpty()) } }
        // 两端的 Privacy 负责把存盘的内容变成 PrivateState
        val bad = files.filter { it.name != "Privacy.kt" && wrong(it.readText()) }.map { it.path }
        assertEquals("判断问 PrivateState（isPrivate、isPrivateLibrary、hidden、blocks），改设置走 PrivateActions", emptyList<String>(), bad)
    }

    /** 这个检查自己管用 */
    @Test fun catchesHandWrittenChecks() {
        for (c in listOf("priv.eachLibrary { it }.toSet()", "priv.eachLibrary { id -> id }", "app.privacy.data.value.roots", "PrivateState.of(setOf(k))", "PrivateState(mapOf())",
            "priv.eachLibrary { id -> list.add(id) }", "priv.eachLibrary(list::add)", "priv.eachLibrary { list += it }", "priv.eachLibrary { map[it] = true }",
            "app.privacy.savePrivate(id, path, false)", "privacy.saveAllowed(what, true)", "app.privacy.saveOff()", "priv.copy(unlocked = true).hidden(k, p)", "privacy::saveOff"))
            assertTrue(c, wrong(c))
        for (c in listOf("if (priv.count == 0) a", "priv.eachLibrary { Root.of(it).title }", "priv.isPrivate(k, path)", "priv.eachLibrary { k -> libs.any { it.id == k } }.count { it }", "val unlocked = priv.unlocked", "Row(unlocked = true)")) assertTrue(c, !wrong(c))
    }
}
