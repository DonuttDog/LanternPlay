package app.remoteplayer.update

import app.remoteplayer.i18n.*
import io.sigpipe.jbsdiff.Patch
import java.io.File
import java.security.MessageDigest

/** 增量更新：用装着的旧安装包加差异包（bsdiff 格式）合成新安装包。不依赖 Android，便于测试 */
object ApkPatch {
    /** 合成到 [out] 并核对 SHA-256；对不上时抛异常，[out] 不能用 */
    fun apply(old: File, patch: File, out: File, sha256: String) {
        out.outputStream().buffered().use { Patch.patch(old.readBytes(), patch.readBytes(), it) }
        check(sha256(out) == sha256) { tr(MR.strings.the_rebuilt_package_failed_verification) }
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
