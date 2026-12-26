package app.remoteplayer.desktop.ui.settings

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.net.AdminDevice
import app.remoteplayer.desktop.net.AdminLibrary
import app.remoteplayer.desktop.net.AdminState
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.File
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.SettingsPage
import app.remoteplayer.desktop.ui.components.ErrorState
import app.remoteplayer.desktop.ui.components.Loading
import app.remoteplayer.desktop.ui.components.SearchField
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.theme.Dimens

/** 服务端的设置（媒体库、手机）：只有本机播放器能改，服务端也只接受本机请求 */
class AdminModel(val app: AppState) {
    var state by mutableStateOf<AdminState?>(null)
    var error by mutableStateOf<String?>(null)
    var reload by mutableIntStateOf(0)

    /** 执行一次修改，失败时提示，最后刷新 */
    fun act(block: suspend () -> Unit) {
        app.scope.launch {
            runCatching { block() }.onFailure { app.toast(it.message ?: "操作失败") }
            reload++
        }
    }

    fun updateLibrary(lib: AdminLibrary, body: JsonObject) = act { app.api.updateLibrary(lib.id, body) }
    fun updateDevice(d: AdminDevice, body: JsonObject) = act { app.api.updateDevice(d.id, body) }
}

/**
 * 设置：左边分类导航（可以搜索），右边是这一类的设置卡片。参照 Windows 11 的设置。
 * 媒体库点进去是它自己的详细设置（[lib]），按 Esc 或返回回到列表。
 */
@Composable
fun SettingsScreen(app: AppState, initial: SettingsPage, lib: String?) {
    var page by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf("") }
    val admin = remember { AdminModel(app) }
    LaunchedEffect(admin.reload) {
        runCatching { app.api.adminState() }.onSuccess { admin.state = it; admin.error = null }.onFailure { admin.error = it.message ?: "读取设置失败" }
    }
    var adding by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(app.folderToAdd) { app.folderToAdd?.let { adding = it; app.folderToAdd = null } }
    val privacy = rememberPrivacyToggle(app)
    val scope = rememberCoroutineScope()
    fun go(p: SettingsPage) {
        query = ""
        if (lib != null) app.nav.switchSettings(p) else page = p
    }
    fun add() { scope.launch { chooseFolder(null)?.let { adding = it } } }
    val shownPage = if (lib != null) SettingsPage.LIBRARIES else page

    Row(Modifier.fillMaxSize()) {
        // 左边：返回、搜索、分类
        Column(Modifier.width(264.dp).fillMaxHeight().padding(start = Dimens.sm, end = Dimens.md)) {
            Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                TipButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回（Esc）", onClick = app.nav::back)
                Text("设置", Modifier.padding(start = Dimens.sm), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            SearchField(query, { query = it }, "搜索设置", Modifier.fillMaxWidth().padding(start = Dimens.xs, bottom = Dimens.md))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Dimens.xs), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsPage.entries.forEach { p -> NavItem(p.icon, p.title, p == shownPage && query.isBlank()) { go(p) } }
            }
        }
        // 右边：内容
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = Dimens.lg, end = Dimens.xxl, bottom = Dimens.xxl)) {
                Column(Modifier.widthIn(max = 920.dp)) {
                    val s = admin.state
                    when {
                        query.isNotBlank() -> SearchResults(query) { go(it) }
                        shownPage.needsAdmin && s == null -> {
                            PageTitle(shownPage.title)
                            if (admin.error != null) ErrorState(admin.error!!) { admin.reload++ } else Loading()
                        }
                        else -> when (shownPage) {
                            SettingsPage.LIBRARIES -> if (lib != null) LibraryPage(app, admin, s!!, lib, privacy) else LibrariesPage(app, s!!, ::add)
                            SettingsPage.DEVICES -> DevicesPage(app, admin, s!!) { go(SettingsPage.LIBRARIES) }
                            SettingsPage.REMOTE -> RemotePage(app, admin, s!!)
                            SettingsPage.PRIVACY -> PrivacyPage(app, s, privacy) { go(it) }
                            SettingsPage.APPEARANCE -> AppearancePage(app)
                            SettingsPage.PLAYBACK -> PlaybackPage(app)
                            SettingsPage.HOTKEYS -> HotkeysPage(app)
                            SettingsPage.SYSTEM -> SystemPage(app)
                            SettingsPage.ABOUT -> AboutPage(app)
                        }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = Dimens.sm))
        }
    }

    adding?.let { dir ->
        AddLibraryDialog(dir, onDismiss = { adding = null }) { name ->
            adding = null
            admin.act { app.api.addLibrary(name, dir.absolutePath, shareAll = false); app.toast("已添加「$name」，正在扫描") }
        }
    }
}

private val SettingsPage.needsAdmin get() = this == SettingsPage.LIBRARIES || this == SettingsPage.DEVICES || this == SettingsPage.REMOTE

/** 页面大标题；[parent] 不为空时显示成「媒体库 › 名称」，点前半截回去 */
@Composable
internal fun PageTitle(title: String, parent: String? = null, onParent: () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
        if (parent != null) {
            TextButton(onParent) { Text(parent, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text("›", Modifier.padding(horizontal = Dimens.xs), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun Note(text: String) = Text(text, Modifier.padding(bottom = Dimens.md), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ---------- 搜索 ----------

private class Hit(val page: SettingsPage, val title: String, val words: String = "")

private val INDEX = listOf(
    Hit(SettingsPage.LIBRARIES, "添加媒体库", "添加文件夹 新建 加入"),
    Hit(SettingsPage.LIBRARIES, "媒体库改名", "名称 重命名"),
    Hit(SettingsPage.LIBRARIES, "共享给手机", "分享 设备 共享"),
    Hit(SettingsPage.LIBRARIES, "只在这台电脑可见的子文件夹", "隐藏 子文件夹 不给手机"),
    Hit(SettingsPage.LIBRARIES, "移除媒体库", "删除"),
    Hit(SettingsPage.DEVICES, "配对码", "配对 连接 手机"),
    Hit(SettingsPage.DEVICES, "已配对的手机", "设备 移除 手机"),
    Hit(SettingsPage.DEVICES, "允许手机修改歌词", "歌词 编辑"),
    Hit(SettingsPage.REMOTE, "内置组网（Tailscale）", "外网 远程 在外面 出门 tailscale"),
    Hit(SettingsPage.REMOTE, "允许在外网访问的媒体库和手机", "外网 远程"),
    Hit(SettingsPage.PRIVACY, "私密媒体库和密码", "密码 锁 私密 隐藏"),
    Hit(SettingsPage.PRIVACY, "自动锁上", "锁定 时间 最小化 后台"),
    Hit(SettingsPage.PRIVACY, "老板键：暂停、锁上并隐藏窗口", "快捷键 隐藏 锁上 紧急"),
    Hit(SettingsPage.PRIVACY, "私密库里记住进度、最近列表", "进度 历史 最近"),
    Hit(SettingsPage.PRIVACY, "截屏、录屏和屏幕共享", "截图 录屏 共享屏幕 会议"),
    Hit(SettingsPage.PRIVACY, "记录最近看过、听过", "不保存 历史 进度"),
    Hit(SettingsPage.PRIVACY, "清除播放记录", "清除 历史 进度 最近"),
    Hit(SettingsPage.APPEARANCE, "深色、浅色", "深色 浅色 暗色 跟随 windows 主题"),
    Hit(SettingsPage.APPEARANCE, "减少动画", "动画 过渡"),
    Hit(SettingsPage.PLAYBACK, "离开视频画面后继续播放声音", "后台 播放 声音"),
    Hit(SettingsPage.PLAYBACK, "桌面歌词", "歌词 字号 配色 位置 全屏 游戏"),
    Hit(SettingsPage.HOTKEYS, "全局快捷键", "热键 按键 媒体键 快捷键"),
    Hit(SettingsPage.HOTKEYS, "所有快捷键一览", "F1 快捷键"),
    Hit(SettingsPage.SYSTEM, "点窗口的 X 时", "关闭 托盘 后台 退出"),
    Hit(SettingsPage.SYSTEM, "桌面快捷方式", "图标 快捷方式"),
    Hit(SettingsPage.SYSTEM, "右键「打开方式」", "打开方式 关联 右键"),
    Hit(SettingsPage.ABOUT, "版本和数据文件夹", "关于 版本 数据 日志"),
)

@Composable
private fun SearchResults(query: String, onOpen: (SettingsPage) -> Unit) {
    val q = query.trim().lowercase()
    // 先按设置项本身找；都没有时再按分类名找（例如搜「外观」）
    val hits = INDEX.filter { h -> listOf(h.title, h.words).any { it.lowercase().contains(q) } }
        .ifEmpty { INDEX.filter { it.page.title.lowercase().contains(q) } }
    PageTitle("搜索「${query.trim()}」")
    if (hits.isEmpty()) { Note("没有找到相关的设置，换个说法试试"); return }
    SettingsGroup(null) {
        hits.forEach { h -> SettingsCard(h.page.icon, h.title, h.page.title, onClick = { onOpen(h.page) }) }
    }
}

// ---------- 媒体库 ----------
