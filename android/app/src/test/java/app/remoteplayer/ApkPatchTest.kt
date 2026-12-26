package app.remoteplayer

import app.remoteplayer.update.ApkPatch
import io.sigpipe.jbsdiff.Diff
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class ApkPatchTest {
    @get:Rule val tmp = TemporaryFolder()

    private val oldBytes = Random(1).nextBytes(200_000)
    private val newBytes = oldBytes.copyOfRange(0, 90_000) + Random(2).nextBytes(5_000) + oldBytes.copyOfRange(100_000, 200_000)

    private fun file(name: String, bytes: ByteArray) = File(tmp.root, name).apply { writeBytes(bytes) }
    private fun patch() = File(tmp.root, "p").apply { outputStream().use { Diff.diff(oldBytes, newBytes, it) } }

    @Test fun rebuildsNewFile() {
        val p = patch()
        assertTrue(p.length() < 20_000)
        val out = File(tmp.root, "out")
        ApkPatch.apply(file("old", oldBytes), p, out, ApkPatch.sha256(file("new", newBytes)))
        assertArrayEquals(newBytes, out.readBytes())
    }

    // 手机上装的不是出差异包时的那个安装包（例如自己编译的同版本号）：必须报错，不能拿去安装
    @Test fun wrongBaseFails() {
        val other = oldBytes.copyOf().also { it[10] = (it[10] + 1).toByte() }
        assertThrows(IllegalStateException::class.java) {
            ApkPatch.apply(file("old", other), patch(), File(tmp.root, "out"), ApkPatch.sha256(file("new", newBytes)))
        }
    }

    @Test fun brokenPatchFails() {
        val cut = patch().readBytes().let { it.copyOf(it.size / 2) }
        assertThrows(Exception::class.java) {
            ApkPatch.apply(file("old", oldBytes), file("cut", cut), File(tmp.root, "out"), ApkPatch.sha256(file("new", newBytes)))
        }
    }

    @Test fun sha256Hex() = assertEquals(
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        ApkPatch.sha256(file("abc", "abc".toByteArray())),
    )
}
