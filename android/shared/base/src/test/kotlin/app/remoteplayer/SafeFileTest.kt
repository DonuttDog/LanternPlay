package app.remoteplayer

import app.remoteplayer.util.SafeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import kotlin.concurrent.thread

class SafeFileTest {
    private fun tmpDir() = kotlin.io.path.createTempDirectory("safefile").toFile()

    @Test fun replacesExistingFileAndKeepsBackup() {
        val f = File(tmpDir(), "a.json")
        SafeFile.write(f, "1")
        SafeFile.write(f, "2")
        assertEquals("2", f.readText())
        // 备份是新内容：清掉的记录不能还躺在备份里
        assertEquals("2", SafeFile.bakOf(f).readText())
        SafeFile.delete(f)
        assertNull(SafeFile.read(f, { it }))
    }

    @Test fun fallsBackToBackup() {
        val f = File(tmpDir(), "a.json")
        SafeFile.write(f, "1")
        SafeFile.write(f, "2")
        f.writeText("坏了")
        var broken = false
        assertEquals(2, SafeFile.read(f, { it.trim().toInt() }, { _, _ -> broken = true }))
        assertEquals(true, broken)
        // 替换到一半断电：正式文件没了、.tmp 还在 → 用备份
        f.delete(); File(f.path + ".tmp").writeText("")
        assertEquals(2, SafeFile.read(f, { it.trim().toInt() }))
        // 用户自己删掉的（没有 .tmp）：从头开始，不拿备份变回来
        File(f.path + ".tmp").delete()
        assertNull(SafeFile.read(f, { it.trim().toInt() }))
    }

    // 防抖保存和退出时的 flush 同时写：不能互相踩坏
    @Test fun concurrentWritesStayValid() {
        val f = File(tmpDir(), "a.json")
        val ts = (1..8).map { n -> thread { repeat(30) { SafeFile.write(f, "$n".repeat(2000)) } } }
        ts.forEach { it.join() }
        val s = f.readText()
        assertEquals(2000, s.length)
        assertEquals(1, s.toSet().size)
    }
}
