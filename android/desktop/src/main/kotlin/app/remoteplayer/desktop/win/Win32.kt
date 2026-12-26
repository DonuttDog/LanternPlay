package app.remoteplayer.desktop.win

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser
import java.awt.Component

/** jna-platform 的 User32 没有 EnableWindow，单独声明 */
private interface User32Extra : com.sun.jna.win32.StdCallLibrary {
    fun EnableWindow(hWnd: HWND, enable: Boolean): Boolean
    fun AllowSetForegroundWindow(pid: Int): Boolean
    fun SetWindowDisplayAffinity(hWnd: HWND, affinity: Int): Boolean

    companion object {
        val INSTANCE: User32Extra = Native.load("user32", User32Extra::class.java, com.sun.jna.win32.W32APIOptions.DEFAULT_OPTIONS)
    }
}

private interface Dwm : com.sun.jna.win32.StdCallLibrary {
    fun DwmSetWindowAttribute(hWnd: HWND, attr: Int, value: com.sun.jna.ptr.IntByReference, size: Int): Int

    companion object {
        val INSTANCE: Dwm = Native.load("dwmapi", Dwm::class.java)
    }
}

private interface Wts : com.sun.jna.win32.StdCallLibrary {
    fun WTSQuerySessionInformationW(server: Pointer?, session: Int, infoClass: Int, buf: com.sun.jna.ptr.PointerByReference, bytes: com.sun.jna.ptr.IntByReference): Boolean
    fun WTSFreeMemory(p: Pointer)

    companion object {
        val INSTANCE: Wts = Native.load("wtsapi32", Wts::class.java)
    }
}

/** 少量 Win32 调用：嵌入 mpv 画面、桌面歌词鼠标穿透。 */
object Win32 {
    private const val WS_EX_LAYERED = 0x00080000
    private const val WS_EX_TRANSPARENT = 0x00000020
    private const val WS_EX_TOOLWINDOW = 0x00000080
    private const val WS_EX_NOACTIVATE = 0x08000000

    /** 开机后过了多少毫秒；改系统时间不影响它 */
    fun uptimeMs(): Long = runCatching { com.sun.jna.platform.win32.Kernel32.INSTANCE.GetTickCount64() }.getOrElse { System.nanoTime() / 1_000_000 }

    /** 屏幕此刻是不是锁着（Win+L）。问不出来时当作没锁 */
    fun sessionLocked(): Boolean = runCatching {
        val buf = com.sun.jna.ptr.PointerByReference()
        val n = com.sun.jna.ptr.IntByReference()
        // WTSSessionInfoEx = 25，-1 = 当前会话。结构：Level、（对齐）、SessionId、SessionState、SessionFlags
        if (!Wts.INSTANCE.WTSQuerySessionInformationW(null, -1, 25, buf, n)) return false
        try {
            n.value >= 20 && buf.value.getInt(0) == 1 && buf.value.getInt(16) == 0 // WTS_SESSIONSTATE_LOCK
        } finally { Wts.INSTANCE.WTSFreeMemory(buf.value) }
    }.getOrDefault(false)

    fun hwndOf(c: Component): Long = Pointer.nativeValue(Native.getComponentPointer(c))

    /**
     * mpv 会在我们给的窗口里再建一个子窗口来画画面，鼠标会被它吃掉。
     * 把它设为禁用后，Windows 会把鼠标消息交给父窗口（我们的 Canvas），点击、双击、移动都能收到。
     */
    fun disableChildren(parent: Long) {
        val h = HWND(Pointer(parent))
        User32.INSTANCE.EnumChildWindows(h, { child, _ ->
            User32Extra.INSTANCE.EnableWindow(child, false)
            true
        }, null)
    }

    /** 标题栏深浅和界面一致 */
    fun darkTitleBar(c: Component, dark: Boolean = true) {
        Dwm.INSTANCE.DwmSetWindowAttribute(HWND(Native.getComponentPointer(c)), 20, com.sun.jna.ptr.IntByReference(if (dark) 1 else 0), 4)
    }

    /** Windows「应用模式」是不是深色 */
    fun systemDark(): Boolean = runCatching {
        com.sun.jna.platform.win32.Advapi32Util.registryGetIntValue(
            com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme",
        ) == 0
    }.getOrDefault(true)

    /** 进入全屏前的窗口样式和位置 */
    private var beforeFull: Pair<Int, com.sun.jna.platform.win32.WinDef.RECT>? = null

    /**
     * 全屏：去掉标题栏和边框并铺满所在屏幕；退出时原样恢复（包括最大化状态）。
     * 不用系统自带的全屏：那样标题栏还露着。
     */
    fun fullscreen(c: Component, on: Boolean) {
        val u = User32.INSTANCE
        val h = HWND(Native.getComponentPointer(c))
        val flags = WinUser.SWP_FRAMECHANGED or WinUser.SWP_NOZORDER or WinUser.SWP_NOOWNERZORDER
        if (on) {
            if (beforeFull != null) return
            val style = u.GetWindowLong(h, WinUser.GWL_STYLE)
            val old = com.sun.jna.platform.win32.WinDef.RECT().also { u.GetWindowRect(h, it) }
            beforeFull = style to old
            val mi = WinUser.MONITORINFO()
            u.GetMonitorInfo(u.MonitorFromWindow(h, WinUser.MONITOR_DEFAULTTONEAREST), mi)
            u.SetWindowLong(h, WinUser.GWL_STYLE, style and (WS_CAPTION or 0x00040000).inv()) // WS_THICKFRAME
            val r = mi.rcMonitor
            u.SetWindowPos(h, null, r.left, r.top, r.right - r.left, r.bottom - r.top, flags)
        } else beforeFull?.let { (style, r) ->
            beforeFull = null
            u.SetWindowLong(h, WinUser.GWL_STYLE, style)
            u.SetWindowPos(h, null, r.left, r.top, r.right - r.left, r.bottom - r.top, flags)
        }
    }

    /**
     * 截屏、录屏、屏幕共享时看不到这个窗口（WDA_EXCLUDEFROMCAPTURE，Windows 10 2004 起；更早的系统上是一块黑色）。
     * 只是防止无意中被拍到，不是安全边界。
     */
    fun excludeFromCapture(c: Component, on: Boolean): Boolean =
        User32Extra.INSTANCE.SetWindowDisplayAffinity(HWND(Native.getComponentPointer(c)), if (on) 0x11 else 0)

    /** 允许已经在运行的实例把自己的窗口放到最前（由刚启动的、有前台权限的进程调用） */
    fun allowForeground() { User32Extra.INSTANCE.AllowSetForegroundWindow(-1) }

    private const val WS_CAPTION = 0x00C00000
    private val SHELL = setOf("Progman", "WorkerW", "Shell_TrayWnd", "XamlExplorerHostIslandWindow", "Windows.UI.Core.CoreWindow")

    /** 前台是不是别的程序的全屏窗口（游戏、全屏视频），而且和 [c] 在同一块屏幕上 */
    fun foreignFullscreen(c: Component?): Boolean {
        val u = User32.INSTANCE
        val fg = u.GetForegroundWindow() ?: return false
        val pid = com.sun.jna.ptr.IntByReference()
        u.GetWindowThreadProcessId(fg, pid)
        if (pid.value.toLong() == ProcessHandle.current().pid()) return false
        val cls = CharArray(128)
        u.GetClassName(fg, cls, cls.size)
        if (Native.toString(cls) in SHELL) return false
        // 最大化的普通窗口有标题栏；全屏游戏（独占或无边框）没有
        if (u.GetWindowLong(fg, WinUser.GWL_STYLE) and WS_CAPTION == WS_CAPTION) return false
        val mon = u.MonitorFromWindow(fg, WinUser.MONITOR_DEFAULTTONEAREST) ?: return false
        if (c != null && c.isDisplayable) {
            val mine = u.MonitorFromWindow(HWND(Native.getComponentPointer(c)), WinUser.MONITOR_DEFAULTTONEAREST)
            if (mine != null && mine != mon) return false
        }
        val mi = WinUser.MONITORINFO()
        u.GetMonitorInfo(mon, mi)
        val r = com.sun.jna.platform.win32.WinDef.RECT()
        u.GetWindowRect(fg, r)
        return r.left <= mi.rcMonitor.left && r.top <= mi.rcMonitor.top && r.right >= mi.rcMonitor.right && r.bottom >= mi.rcMonitor.bottom
    }

    /** 桌面歌词：锁定时让鼠标点击穿透到下面的窗口；始终不出现在任务栏、不抢焦点 */
    fun setClickThrough(c: Component, through: Boolean) {
        val h = HWND(Native.getComponentPointer(c))
        var ex = User32.INSTANCE.GetWindowLong(h, WinUser.GWL_EXSTYLE)
        ex = ex or WS_EX_LAYERED or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE
        ex = if (through) ex or WS_EX_TRANSPARENT else ex and WS_EX_TRANSPARENT.inv()
        User32.INSTANCE.SetWindowLong(h, WinUser.GWL_EXSTYLE, ex)
    }
}
