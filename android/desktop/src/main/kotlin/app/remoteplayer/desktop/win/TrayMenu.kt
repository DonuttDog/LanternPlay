package app.remoteplayer.desktop.win

import app.remoteplayer.i18n.*
import java.awt.Font
import java.awt.Image
import java.awt.MouseInfo
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.Window
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JDialog
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.SwingUtilities
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener

/**
 * 托盘图标 + 用 Swing 画的右键菜单。
 * Compose 自带的 Tray 用的是 AWT 原生菜单，在中文 Windows 上中文会显示成一排方块，所以自己做。
 */
class TrayMenu(image: Image, private val onOpen: () -> Unit) {
    sealed interface Entry
    data class Item(val label: String, val enabled: Boolean = true, val run: () -> Unit = {}) : Entry
    data object Separator : Entry

    private val font = Font("Microsoft YaHei UI", Font.PLAIN, 13)
    private val popup = JPopupMenu()
    // JPopupMenu 需要挂在一个窗口上，点到别处时才会自动收起；用一个看不见的小窗口承载
    private val host = JDialog().apply {
        isUndecorated = true
        type = Window.Type.UTILITY
        setSize(1, 1)
        isAlwaysOnTop = true
        addWindowFocusListener(object : WindowAdapter() {
            override fun windowLostFocus(e: WindowEvent) { popup.isVisible = false }
        })
    }
    private val icon = TrayIcon(image, tr(MR.strings.app))
    private var shown = false

    init {
        icon.isImageAutoSize = true
        icon.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) { if (e.isPopupTrigger) showMenu() }
            override fun mouseReleased(e: MouseEvent) { if (e.isPopupTrigger) showMenu() }
            override fun mouseClicked(e: MouseEvent) { if (SwingUtilities.isLeftMouseButton(e)) onOpen() }
        })
        popup.addPopupMenuListener(object : PopupMenuListener {
            override fun popupMenuWillBecomeVisible(e: PopupMenuEvent) {}
            override fun popupMenuWillBecomeInvisible(e: PopupMenuEvent) { host.isVisible = false }
            override fun popupMenuCanceled(e: PopupMenuEvent) { host.isVisible = false }
        })
    }

    /** 菜单内容和鼠标悬停提示 */
    fun set(tooltip: String, entries: List<Entry>) {
        icon.toolTip = tooltip
        popup.removeAll()
        entries.forEach { e ->
            when (e) {
                Separator -> popup.addSeparator()
                is Item -> popup.add(JMenuItem(e.label).apply {
                    font = this@TrayMenu.font
                    isEnabled = e.enabled
                    addActionListener { e.run() }
                })
            }
        }
        popup.pack()
    }

    /** 显示或隐藏托盘图标 */
    fun show(visible: Boolean) {
        if (visible == shown || !SystemTray.isSupported()) return
        runCatching { if (visible) SystemTray.getSystemTray().add(icon) else SystemTray.getSystemTray().remove(icon) }
            .onSuccess { shown = visible }
        if (!visible) popup.isVisible = false
    }

    /** 右下角的系统通知（图标需要正在显示） */
    fun notify(title: String, message: String) {
        if (shown) icon.displayMessage(title, message, TrayIcon.MessageType.INFO)
    }

    fun dispose() {
        show(false)
        host.dispose()
    }

    private fun showMenu() {
        // TrayIcon 事件里的坐标在高缩放屏幕上是物理像素，用 MouseInfo 拿逻辑坐标
        val p = MouseInfo.getPointerInfo()?.location ?: return
        host.setLocation(p.x, p.y)
        host.isVisible = true
        host.toFront()
        // 任务栏通常在底部：菜单往上弹；放不下时 JPopupMenu 会自己挪进屏幕
        popup.show(host, 0, -popup.preferredSize.height)
    }
}
