import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.ui.Navigator
import app.remoteplayer.desktop.ui.Screen
import app.remoteplayer.desktop.ui.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {
    private val nav = Navigator()
    private val root = Root("lib-a", "电影")
    private fun screens() = nav.entries.map { it.screen }

    @Test fun opensAndGoesBack() {
        nav.open(Screen.Browse(root)); nav.open(Screen.Browse(root)); nav.open(Screen.Browse(root, "剧"))
        assertEquals("同一页不叠两层", listOf(Screen.Home, Screen.Browse(root), Screen.Browse(root, "剧")), screens())
        assertEquals("每页一个编号", 3, nav.entries.map { it.id }.toSet().size)
        nav.back(); assertEquals(Screen.Browse(root), nav.screen)
        nav.home(); nav.back(); assertEquals(listOf(Screen.Home), screens()); assertFalse(nav.canGoBack)
    }

    /** 看图、看小说时打开另一个：替换，不叠 */
    @Test fun replacesTheSameKind() {
        fun image(n: String) = Screen.Image(root, listOf(FileEntry(n, n)), 0)
        nav.open(image("1.jpg")); nav.open(image("2.jpg"))
        assertEquals(listOf(Screen.Home, image("2.jpg")), screens())
        nav.open(Screen.Novel(root, "a.txt")); nav.open(Screen.Novel(root, "b.txt"))
        assertEquals(listOf(Screen.Home, image("2.jpg"), Screen.Novel(root, "b.txt")), screens())
    }

    /** 离开播放页就退出全屏和小窗 */
    @Test fun leavingThePlayerEndsFullscreen() {
        for (leave in listOf<() -> Unit>({ nav.back() }, { nav.home() }, { nav.open(Screen.Home) })) {
            nav.home(); nav.open(Screen.Player); nav.fullscreen = true
            leave(); assertFalse(nav.fullscreen)
        }
        nav.fullscreen = true; nav.toggleMini(); assertTrue(nav.mini); assertFalse(nav.fullscreen)
    }

    @Test fun settingsCategoryReplacesDetails() {
        nav.open(Screen.Settings()); nav.open(Screen.Settings(lib = root.key))
        nav.switchSettings(SettingsPage.ABOUT)
        assertEquals("返回直接离开设置", listOf(Screen.Home, Screen.Settings(SettingsPage.ABOUT)), screens())
    }
}
