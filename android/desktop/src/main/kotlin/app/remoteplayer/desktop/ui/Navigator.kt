package app.remoteplayer.desktop.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import dev.icerock.moko.resources.StringResource

sealed interface Screen {
    data object Home : Screen
    data class Browse(val root: Root, val path: String = "") : Screen
    /** [root] 为 null：首页的搜索，所有库一起找 */
    data class Search(val root: Root?) : Screen
    /** 正在播放：视频显示画面，歌曲显示封面和歌词 */
    data object Player : Screen
    /** [files] 是同一文件夹里的图片 */
    data class Image(val root: Root, val files: List<FileEntry>, val index: Int) : Screen
    /** 看小说 */
    data class Novel(val root: Root, val path: String) : Screen
    /** 私密库专页：继续、最近、书架和各个私密库 */
    data object Private : Screen
    /** 设置：[page] 是左边选中的分类；[lib] 不为空时显示这个媒体库的详细设置 */
    data class Settings(val page: SettingsPage = SettingsPage.LIBRARIES, val lib: String? = null) : Screen

    /** 页面属于哪个库（不属于任何库的返回 null） */
    val library: Root? get() = when (this) {
        is Browse -> root; is Search -> root; is Image -> root; is Novel -> root
        is Settings -> lib?.let(Root::of) // 某个库的设置详情
        else -> null
    }
}

/** 设置的分类（左边的导航） */
enum class SettingsPage(private val titleText: StringResource, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    LIBRARIES(MR.strings.libraries, Icons.Rounded.VideoLibrary),
    DEVICES(MR.strings.phones, Icons.Rounded.PhoneAndroid),
    REMOTE(MR.strings.access_away_from_home, Icons.Rounded.Public),
    PRIVACY(MR.strings.privacy_and_private_libraries, Icons.Rounded.Lock),
    APPEARANCE(MR.strings.appearance, Icons.Rounded.Palette),
    PLAYBACK(MR.strings.playback_and_lyrics, Icons.Rounded.PlayCircle),
    HOTKEYS(MR.strings.keyboard_shortcuts, Icons.Rounded.Keyboard),
    SYSTEM(MR.strings.window_and_system, Icons.Rounded.DesktopWindows),
    ABOUT(MR.strings.about, Icons.Rounded.Info);

    val title get() = tr(titleText)
}

/** 现在在哪个页面，窗口是什么样子。只管切换：要不要先输密码、打开后放什么由 [AppState] 决定 */
class Navigator {
    /** 每次打开页面给一个编号，用来保存它的滚动位置、搜索词 */
    data class Entry(val id: Int, val screen: Screen)
    private var nextId = 1
    private val stack = mutableStateListOf(Entry(0, Screen.Home))
    val entries: List<Entry> get() = stack
    val screen: Screen get() = stack.last().screen
    val canGoBack: Boolean get() = stack.size > 1

    var fullscreen by mutableStateOf(false)
    var windowVisible by mutableStateOf(true)
    /** 小窗播放：缩小并置顶 */
    var mini by mutableStateOf(false)

    /** 换掉当前页面而不是叠一层（设置里切换分类时用：返回直接离开设置） */
    fun replace(s: Screen) { stack[stack.lastIndex] = Entry(nextId++, s) }

    /** 设置里换分类：从媒体库详情换过去时，连同下面的设置页一起换掉，返回时直接回到打开设置之前的地方 */
    fun switchSettings(page: SettingsPage) {
        if (stack.size > 2 && screen is Screen.Settings && stack[stack.lastIndex - 1].screen is Screen.Settings) stack.removeAt(stack.lastIndex)
        replace(Screen.Settings(page))
    }

    fun open(s: Screen) {
        if (s != Screen.Player && screen == Screen.Player) { fullscreen = false; mini = false }
        // 同一种页面不叠太深：看图时打开另一张就替换
        if (s is Screen.Image && screen is Screen.Image) stack[stack.lastIndex] = Entry(nextId++, s)
        else if (s is Screen.Novel && screen is Screen.Novel) stack[stack.lastIndex] = Entry(nextId++, s)
        else if (s != screen) stack.add(Entry(nextId++, s))
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (screen != Screen.Player) { fullscreen = false; mini = false }
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        fullscreen = false; mini = false
    }

    fun toggleMini() { fullscreen = false; mini = !mini }
}
