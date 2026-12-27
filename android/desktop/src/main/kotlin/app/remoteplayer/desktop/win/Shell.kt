package app.remoteplayer.desktop.win

import app.remoteplayer.desktop.util.Log
import app.remoteplayer.i18n.*
import app.remoteplayer.util.MediaExts
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER
import java.io.File

/** 与 Windows 外壳打交道：找到并启动服务、桌面快捷方式、「打开方式」。后两项只在用户点了之后才做。 */
object Shell {
    private const val EXE = "RemotePlayerDesktop.exe"

    /** 播放器自己的 exe；开发时用 gradle 运行则为 null */
    val playerExe: File? = runCatching { File(ProcessHandle.current().info().command().get()) }.getOrNull()?.takeIf { it.name.equals(EXE, true) }

    /** 服务 exe：放在 desktop 文件夹的上一级 */
    val serverExe: File? get() = playerExe?.parentFile?.parentFile?.resolve("RemotePlayerServer.exe")?.takeIf { it.isFile }

    /**
     * 放在旁边等着换上的新版本号（desktop.new，见服务端 playerupdate）；没有时为 null。
     * 播放器关掉后，本机服务会在一分钟内把它换上。
     */
    fun stagedVersion(): String? {
        val dir = playerExe?.parentFile?.parentFile?.resolve("desktop.new") ?: return null
        if (!dir.resolve(EXE).isFile) return null
        return versionIn(dir.resolve("app").resolve("RemotePlayerDesktop.cfg")) ?: tr(MR.strings.new_version)
    }

    /** 从启动配置里读 -Drp.version= */
    fun versionIn(cfg: File): String? = runCatching { cfg.readLines() }.getOrNull()
        ?.firstNotNullOfOrNull { line -> line.substringAfter("-Drp.version=", "").takeIf { it.isNotEmpty() }?.substringBefore(' ')?.substringBefore('"') }

    fun startServer(): Boolean {
        val exe = serverExe ?: return false
        return runCatching { ProcessBuilder(exe.path, "-player").directory(exe.parentFile).start() }
            .onFailure { Log.i("启动服务失败：${it.message}") }.isSuccess
    }

    /** 在资源管理器里选中这个文件 */
    fun reveal(f: File) { runCatching { ProcessBuilder("explorer.exe", "/select,", f.path).start() } }

    /** 用过的名字，和安装程序一致：改名、换语言之后，旧的快捷方式照样认得 */
    private val NAMES = listOf("留灯", "LanternPlay", "RemotePlayer") // 不翻：各语言的都要认

    /** 在桌面放一个快捷方式。以前用别的名字建过的（指向同一个程序）改成现在的名字，不留两个 */
    fun createShortcut(): Boolean {
        val exe = playerExe ?: return false
        val name = tr(MR.strings.app)
        fun q(s: String) = "'" + s.replace("'", "''") + "'"
        val script = "\$w = New-Object -ComObject WScript.Shell; \$d = [Environment]::GetFolderPath('Desktop'); " +
            "\$n = Join-Path \$d ${q("$name.lnk")}; " +
            "foreach (\$x in ${(NAMES - name).joinToString(",") { q("$it.lnk") }}) { \$o = Join-Path \$d \$x; " +
            "if ((Test-Path \$o) -and \$w.CreateShortcut(\$o).TargetPath -eq ${q(exe.path)}) { if (Test-Path \$n) { Remove-Item \$o } else { Move-Item \$o \$n } } }; " +
            "\$s = \$w.CreateShortcut(\$n); " +
            "\$s.TargetPath = ${q(exe.path)}; \$s.WorkingDirectory = ${q(exe.parent)}; \$s.Save()"
        val b64 = java.util.Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
        return runCatching {
            ProcessBuilder("powershell.exe", "-NoProfile", "-WindowStyle", "Hidden", "-EncodedCommand", b64).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private const val APP_KEY = "Software\\Classes\\Applications\\$EXE"

    private val types = MediaExts.video + MediaExts.music + MediaExts.image + MediaExts.book
    /** 支持的类型有增加、名字有变化时 +1：登记过的用户下次启动自动更新 */
    const val OPEN_WITH_VERSION = 3

    /** 右键「打开方式」里有没有留灯 */
    fun openWithRegistered(): Boolean = runCatching {
        Advapi32Util.registryGetStringValue(HKEY_CURRENT_USER, "$APP_KEY\\shell\\open\\command", "").contains(playerExe?.path ?: return false)
    }.getOrDefault(false)

    /** 加到右键「打开方式」的列表里（只对当前用户，不改默认程序） */
    fun registerOpenWith(): Boolean {
        val exe = playerExe ?: return false
        return runCatching {
            fun set(key: String, name: String, v: String) {
                Advapi32Util.registryCreateKey(HKEY_CURRENT_USER, key)
                Advapi32Util.registrySetStringValue(HKEY_CURRENT_USER, key, name, v)
            }
            set(APP_KEY, "FriendlyAppName", tr(MR.strings.app))
            set("$APP_KEY\\shell\\open\\command", "", "\"${exe.path}\" \"%1\"")
            for (e in types) {
                set("$APP_KEY\\SupportedTypes", e, "")
                Advapi32Util.registryCreateKey(HKEY_CURRENT_USER, "Software\\Classes\\$e\\OpenWithList\\$EXE")
            }
        }.onFailure { Log.i("登记打开方式失败：${it.message}") }.isSuccess
    }

    fun unregisterOpenWith(): Boolean = runCatching {
        for (e in types) {
            runCatching { Advapi32Util.registryDeleteKey(HKEY_CURRENT_USER, "Software\\Classes\\$e\\OpenWithList\\$EXE") }
        }
        for (k in listOf("\\SupportedTypes", "\\shell\\open\\command", "\\shell\\open", "\\shell", "")) {
            runCatching { Advapi32Util.registryDeleteKey(HKEY_CURRENT_USER, APP_KEY + k) }
        }
    }.isSuccess
}
