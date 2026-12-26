package app.remoteplayer.desktop.mpv

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File

/** libmpv 的 C 接口（client.h，API 2.x）。字符串一律按 UTF-8 传递，中文路径才不会乱码。 */
@Suppress("FunctionName")
interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_terminate_destroy(ctx: Pointer)
    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer)
    /** args 必须以 null 结尾 */
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_observe_property(ctx: Pointer, replyUserdata: Long, name: String, format: Int): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_wakeup(ctx: Pointer)
    fun mpv_error_string(error: Int): String

    companion object {
        const val FORMAT_STRING = 1
        const val FORMAT_FLAG = 3
        const val FORMAT_INT64 = 4
        const val FORMAT_DOUBLE = 5

        const val EVENT_NONE = 0
        const val EVENT_SHUTDOWN = 1
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_PROPERTY_CHANGE = 22

        const val END_EOF = 0
        const val END_ERROR = 4

        /** 先找打包目录里的 dll（compose.application.resources.dir），开发时再找 desktop/resources/windows。 */
        val instance: LibMpv by lazy {
            val dirs = listOfNotNull(
                System.getProperty("compose.application.resources.dir"),
                File("resources/windows").absolutePath,
                File("desktop/resources/windows").absolutePath,
            )
            dirs.firstOrNull { File(it, "libmpv-2.dll").exists() }?.let {
                System.setProperty("jna.library.path", it)
            }
            fun load() = Native.load("libmpv-2", LibMpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
            try {
                load()
            } catch (e: UnsatisfiedLinkError) {
                // libmpv 离不开 vulkan-1.dll，它平时由显卡驱动装；没装驱动的电脑和虚拟机里没有，用自带的那份。
                // 不直接放在 libmpv 旁边：那样有驱动的电脑也会先用自带的，而不是驱动那份新的
                val vulkan = dirs.map { File(it, "vulkan/vulkan-1.dll") }.firstOrNull { it.exists() } ?: throw e
                System.load(vulkan.absolutePath)
                load()
            }
        }
    }
}
