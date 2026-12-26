package app.remoteplayer.desktop.util

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 简单日志：%APPDATA%\RemotePlayer\desktop.log，超过 1MB 时清空重写。方便排查用户遇到的问题。 */
object Log {
    private val file = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "RemotePlayer/desktop.log")
    private val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

    @Synchronized
    fun i(msg: String) {
        runCatching {
            file.parentFile.mkdirs()
            if (file.length() > 1_000_000) file.writeText("")
            file.appendText("${LocalDateTime.now().format(fmt)} $msg\n")
        }
    }
}
