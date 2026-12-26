package app.remoteplayer.desktop.ui

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.ui.components.LockedScreen
import app.remoteplayer.desktop.ui.image.ImageScreen
import app.remoteplayer.desktop.ui.novel.NovelScreen
import app.remoteplayer.desktop.ui.player.MiniPlayer
import app.remoteplayer.desktop.ui.player.PlayerScreen
import app.remoteplayer.desktop.ui.settings.SettingsScreen
import app.remoteplayer.desktop.ui.theme.LocalTiming
import app.remoteplayer.desktop.ui.theme.Motion
import app.remoteplayer.util.Notice
import java.io.File
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// 主窗口里的内容：页面切换、底部播放条、拖进文件

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Content(app: AppState) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { app.toasts.collect { snack.currentSnackbarData?.dismiss(); launch {
        if (it.action == null) snack.showSnackbar(it.text)
        else if (withTimeoutOrNull(Notice.ACTION_MS) { snack.showSnackbar(it.text, it.action, duration = SnackbarDuration.Indefinite) } == SnackbarResult.ActionPerformed) it.onAction()
    } } }
    // 每个页面各自保存滚动位置、搜索词；返回后还在原处，离开后丢掉
    val holder = rememberSaveableStateHolder()
    val ids = app.nav.entries.map { it.id }
    var known by remember { mutableStateOf(ids) }
    LaunchedEffect(ids) { (known - ids.toSet()).forEach(holder::removeState); known = ids }
    val drop = remember {
        object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                val files = runCatching { event.awtTransferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<*> }.getOrNull() ?: return false
                app.openFiles(files.filterIsInstance<File>())
                return true
            }
        }
    }
    val now by app.playback.ui.collectAsState()
    // 底部播放条：有东西在放才有；播放页自己有控制按钮，全屏看图看书时也不要
    val bar = now.current != null && app.nav.screen != Screen.Player && !((app.nav.screen is Screen.Image || app.nav.screen is Screen.Novel) && app.nav.fullscreen)
    Box(
        Modifier.fillMaxSize()
            .dragAndDropTarget({ it.awtTransferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor) }, drop)
            // 鼠标侧面的后退键
            .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press) { if (it.button == androidx.compose.ui.input.pointer.PointerButton.Back) app.nav.back() },
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val entry = app.nav.entries.last()
                val t = LocalTiming.current
                // 前进还是后退：看页面栈是变深还是变浅
                val depth = app.nav.entries.size
                var lastDepth by remember { mutableStateOf(depth) }
                val forward = depth >= lastDepth
                SideEffect { lastDepth = depth }
                androidx.compose.animation.AnimatedContent(
                    entry,
                    transitionSpec = {
                        // 视频画面是系统窗口，做不了淡入淡出：进出看画面的页面直接切换
                        val video = (initialState.screen == Screen.Player || targetState.screen == Screen.Player) && app.playback.current?.isVideo == true
                        // 设置里换页：导航栏不动，内容直接切换
                        val settings = initialState.screen is Screen.Settings && targetState.screen is Screen.Settings
                        val (enter, exit) = when {
                            video || settings -> androidx.compose.animation.EnterTransition.None to androidx.compose.animation.ExitTransition.None
                            forward -> Motion.forward(t)
                            else -> Motion.back(t)
                        }
                        (enter togetherWith exit).apply { targetContentZIndex = if (forward) 1f else 0f }
                    },
                    contentKey = { it.id }, label = "screen",
                ) { e ->
                    holder.SaveableStateProvider(e.id) {
                        val priv by app.privacy.state.collectAsState()
                        if (!priv.unlocked && app.isPrivate(e.screen)) LockedScreen(app)
                        else when (val s = e.screen) {
                            Screen.Home -> HomeScreen(app)
                            is Screen.Browse -> BrowserScreen(app, s.root, s.path)
                            is Screen.Search -> SearchScreen(app, s.root)
                            is Screen.Settings -> SettingsScreen(app, s.page, s.lib)
                            is Screen.Image -> ImageScreen(app, s.root, s.files, s.index)
                            is Screen.Novel -> NovelScreen(app, s.root, s.path)
                            Screen.Private -> PrivateScreen(app)
                            Screen.Player -> PlayerScreen(app)
                        }
                    }
                }
            }
            // 播放条从底部升起 / 落下
            val bt = LocalTiming.current
            androidx.compose.animation.AnimatedVisibility(
                bar,
                enter = if (bt.hero == 0) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(bt.nav, easing = Motion.decelerate), expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(bt.nav)),
                exit = if (bt.hero == 0) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(bt.nav)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(bt.quick)),
            ) { MiniPlayer(app) }
        }
        // 提示放在播放条上方，不挡按钮
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = if (bar) 92.dp else 8.dp))
    }
}
