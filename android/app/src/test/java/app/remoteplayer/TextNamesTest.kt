package app.remoteplayer

import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 界面文字的名字不能和依赖库的重名：安卓把同名的合成一份，库里有更细的语言（zh-rCN）时会盖掉我们的 */
class TextNamesTest {
    @Test fun noNameSharedWithLibraries() {
        val ours = "app.remoteplayer.i18n.R"
        val jar = java.io.File(Class.forName("$ours\$string").protectionDomain!!.codeSource.location.toURI())
        val classes = ZipFile(jar).use { z -> z.entries().toList().map { it.name.removeSuffix(".class").replace('/', '.') } }
        for (kind in listOf("string", "plurals")) {
            fun names(c: String) = Class.forName(c, false, javaClass.classLoader).fields.map { it.name }.toSet()
            val mine = names("$ours\$$kind")
            val libs = classes.filter { it.endsWith(".R\$$kind") && !it.startsWith("app.remoteplayer.") }
            assertTrue("$kind 只有 ${mine.size} 条、${libs.size} 个库，没查到东西", mine.size > 20 && libs.isNotEmpty())
            assertEquals("换个名字", emptyMap<String, Any>(), libs.associateWith { names(it).intersect(mine) }.filterValues { it.isNotEmpty() })
        }
    }
}
