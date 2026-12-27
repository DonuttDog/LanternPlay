package app.remoteplayer.desktop.win

import app.remoteplayer.desktop.util.Log
import app.remoteplayer.i18n.*
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinUser
import dev.icerock.moko.resources.StringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.event.KeyEvent
import javax.swing.SwingUtilities

/** 可以设全局快捷键的动作。默认只占两个键，其余由用户自己设 */
enum class HotAction(val id: String, private val titleText: StringResource, val default: String) {
    LYRICS("lyrics", MR.strings.show_hide_desktop_lyrics, "Ctrl+Alt+L"),
    LYRICS_LOCK("lyricsLock", MR.strings.move_lock_desktop_lyrics, "Ctrl+Alt+K"),
    PLAY("play", MR.strings.play_pause_2, ""),
    PREV("prev", MR.strings.previous, ""),
    NEXT("next", MR.strings.next, ""),
    VOL_UP("volUp", MR.strings.volume_up, ""),
    VOL_DOWN("volDown", MR.strings.volume_down, ""),
    SHOW("show", MR.strings.show_player, ""),
    PANIC("panic", MR.strings.pause_lock_private_libraries_and_hide, "");

    val title get() = tr(titleText)
}

/** 存着的组合键在界面上怎么写 */
fun shownHotkey(s: String): String = if (s.endsWith(SPACE)) s.removeSuffix(SPACE) + tr(MR.strings.space) else s

private const val SPACE = "空格" // 不翻：存在设置里的写法

/** 组合键的文字形式，例如 Ctrl+Alt+L（纯函数，便于测试） */
data class Combo(val mods: Int, val vk: Int) {
    override fun toString(): String = buildList {
        if (mods and CTRL != 0) add("Ctrl")
        if (mods and ALT != 0) add("Alt")
        if (mods and SHIFT != 0) add("Shift")
        add(NAMES.entries.firstOrNull { it.value == vk }?.key ?: "?")
    }.joinToString("+")

    companion object {
        const val ALT = 1
        const val CTRL = 2
        const val SHIFT = 4
        private val NAMES: Map<String, Int> = buildMap {
            for (c in 'A'..'Z') put(c.toString(), c.code)
            for (c in '0'..'9') put(c.toString(), c.code)
            for (i in 1..12) put("F$i", 0x6F + i)
            put("←", 0x25); put("↑", 0x26); put("→", 0x27); put("↓", 0x28)
            put(SPACE, 0x20)
            put("Home", 0x24); put("End", 0x23); put("PageUp", 0x21); put("PageDown", 0x22)
        }

        fun parse(s: String): Combo? {
            if (s.isBlank()) return null
            val parts = s.split('+')
            var m = 0
            for (p in parts.dropLast(1)) m = m or when (p) { "Ctrl" -> CTRL; "Alt" -> ALT; "Shift" -> SHIFT; else -> return null }
            return of(m, NAMES[parts.last()] ?: return null)
        }

        /** 必须带 Ctrl 或 Alt（F 键除外），免得把普通打字的键占掉；不支持的键返回 null */
        fun of(mods: Int, vk: Int): Combo? {
            if (vk !in NAMES.values) return null
            if (mods and (CTRL or ALT) == 0 && vk !in 0x70..0x7B) return null
            return Combo(mods, vk)
        }

        /** AWT 的键码对这些键与 Windows 虚拟键码相同 */
        fun of(e: KeyEvent): Combo? = of(
            (if (e.isControlDown) CTRL else 0) or (if (e.isAltDown) ALT else 0) or (if (e.isShiftDown) SHIFT else 0), e.keyCode,
        )
    }
}

/**
 * 全局快捷键（RegisterHotKey）：窗口不在前台、在游戏里也能用。
 * 键盘上的媒体键不在这里注册：它们由 mpv 的系统媒体控件（SMTC）接收，Windows 会交给最近在播放的程序，
 * 不会像以前那样一直被本程序占着。
 */
class Hotkeys(private val run: (HotAction) -> Unit) {
    private companion object {
        const val MOD_NOREPEAT = 0x4000
        const val WM_APPLY = WinUser.WM_USER + 0x101
    }

    @Volatile private var threadId = 0
    @Volatile private var wanted: Map<HotAction, Combo> = emptyMap()
    private val ready = java.util.concurrent.CountDownLatch(1)
    private val _failed = MutableStateFlow<Set<HotAction>>(emptySet())
    /** 被其他程序占用、没能注册的 */
    val failed: StateFlow<Set<HotAction>> = _failed.asStateFlow()

    init { Thread({ loop() }, "hotkeys").apply { isDaemon = true; start() } }

    fun set(keys: Map<HotAction, Combo>) {
        wanted = keys
        ready.await()
        User32.INSTANCE.PostThreadMessage(threadId, WM_APPLY, WPARAM(0), LPARAM(0))
    }

    private fun loop() {
        val u = User32.INSTANCE
        threadId = Kernel32.INSTANCE.GetCurrentThreadId()
        // 先建好消息队列，之后 PostThreadMessage 才不会丢
        val msg = WinUser.MSG()
        u.PeekMessage(msg, null, 0, 0, 0)
        ready.countDown()
        var registered = emptyList<HotAction>()
        while (u.GetMessage(msg, null, 0, 0) > 0) {
            when (msg.message) {
                WM_APPLY -> {
                    registered.forEach { u.UnregisterHotKey(null, it.ordinal + 1) }
                    val (ok, bad) = wanted.entries.partition { (a, c) -> u.RegisterHotKey(null, a.ordinal + 1, c.mods or MOD_NOREPEAT, c.vk) }
                    registered = ok.map { it.key }
                    _failed.value = bad.map { it.key }.toSet()
                    if (bad.isNotEmpty()) Log.i("快捷键被其他程序占用：" + bad.joinToString { it.value.toString() })
                }
                WinUser.WM_HOTKEY -> HotAction.entries.getOrNull(msg.wParam.toInt() - 1)?.let { a -> SwingUtilities.invokeLater { run(a) } }
            }
        }
    }
}
