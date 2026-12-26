package app.remoteplayer.util

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * 不会写坏的小文件（设置、进度、队列这类 JSON）：
 * - 先完整写到 .tmp 并刷到磁盘，再一步替换掉正式文件。Windows 上 File.renameTo 不能覆盖已有文件，
 *   以前的「先删旧的再改名」在中间被杀或断电时会把文件弄丢。
 * - 再同样写一份 .bak（内容和正式文件相同）；正式文件读不出来时用它。
 *   备份存的是新内容而不是上一版：否则「清除记录」之后，被清掉的记录还留在 .bak 里。
 * - 同一个文件的写入互斥（防抖保存和退出时的 flush 可能同时写）。
 */
object SafeFile {
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lockOf(f: File) = locks.getOrPut(f.absolutePath) { Any() }

    fun bakOf(f: File) = File(f.path + ".bak")

    fun write(f: File, text: String) = synchronized(lockOf(f)) {
        f.absoluteFile.parentFile?.mkdirs()
        val bytes = text.toByteArray(Charsets.UTF_8)
        replace(f, bytes)
        runCatching { replace(bakOf(f), bytes) }
    }

    /** 删除文件和它的备份 */
    fun delete(f: File) = synchronized(lockOf(f)) { f.delete(); bakOf(f).delete() }

    private fun replace(f: File, bytes: ByteArray) {
        val tmp = File(f.path + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        // 杀毒软件、备份软件可能短暂占着目标文件，替换失败就稍等再试
        var last: Exception? = null
        repeat(5) { i ->
            try {
                try {
                    Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                return
            } catch (e: Exception) {
                last = e
                Thread.sleep(50L * (i + 1))
            }
        }
        throw last!!
    }

    /**
     * 读取并解析：正式文件解析失败时退回 .bak；两个都不行返回 null。
     * 正式文件不在时，只有留着替换到一半的 .tmp（写的时候断电）才用 .bak；否则当成是用户有意删掉的
     * （例如教程里「忘了密码就删掉 privacy.json」），返回 null 从头开始，不拿备份把它变回来。
     * [onBroken] 会拿到坏掉的正式文件，调用方可以把它挪开留底，免得下次保存把它覆盖掉。
     */
    fun <T> read(f: File, parse: (String) -> T, onBroken: (File, Throwable) -> Unit = { _, _ -> }): T? {
        if (f.exists()) {
            try {
                return parse(f.readText())
            } catch (e: Exception) {
                onBroken(f, e)
            }
        } else if (!File(f.path + ".tmp").exists()) return null
        val bak = bakOf(f)
        return if (bak.exists()) runCatching { parse(bak.readText()) }.getOrNull() else null
    }
}
