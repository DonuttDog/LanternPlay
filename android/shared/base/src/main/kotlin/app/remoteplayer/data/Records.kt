package app.remoteplayer.data

import app.remoteplayer.util.SafeFile
import java.io.File

/**
 * 手机 App 和电脑播放器自己的记录文件（手机的播放记录和下载列表，两端的小说和私密页）的读写，都走 [SafeFile]：
 * 写到一半断电也不会坏，坏了还有一份备份。坏掉的那份另存成 .bad，免得下一次保存把它覆盖掉。
 */
object Records {
    /** 出错时写到哪里的日志，两端启动时各自设置 */
    @Volatile var log: (String) -> Unit = {}

    private fun badOf(f: File) = File(f.path + ".bad")

    /** 没有这个文件，或正式文件和备份都读不出来时返回 null */
    fun <T> load(f: File, parse: (String) -> T): T? = runCatching {
        SafeFile.read(f, parse) { broken, e ->
            warn("${f.name} 读不出来，改用备份", e)
            runCatching { broken.copyTo(badOf(f), overwrite = true) }
        }
    }.getOrNull()

    fun save(f: File, text: String) {
        runCatching { SafeFile.write(f, text) }.onFailure { warn("${f.name} 没有存下来", it) }
    }

    /** 用户清除记录时：留底的坏文件里可能还有被清掉的内容，一起删 */
    fun dropBroken(f: File) { badOf(f).delete() }

    fun delete(f: File) { SafeFile.delete(f); dropBroken(f) }

    /** 只写原因的类型：解析错误的说明里会带上文件内容 */
    private fun warn(what: String, e: Throwable) { log("$what（${e.javaClass.simpleName}）") }
}
