package app.remoteplayer.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SplineBasedFloatDecayAnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.remoteplayer.App
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.only
import app.remoteplayer.i18n.*
import app.remoteplayer.net.Route
import app.remoteplayer.net.SmallImages
import app.remoteplayer.storage.External
import app.remoteplayer.ui.components.FastScrollbar
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.components.VolumeKeys
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.Motion
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.ui.theme.RemotePlayerTheme
import app.remoteplayer.ui.theme.isAppInDarkTheme
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Errors
import app.remoteplayer.util.Format
import app.remoteplayer.util.ReadMode
import app.remoteplayer.util.Reader
import app.remoteplayer.util.ZoomPan
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SLIDE_MS = 4000L
/** 条漫高宽比的存取：按图片顺序存成一串数字（0 = 还没加载过），不存路径，图片再多也很小 */
private fun ratioSaver(images: List<FileEntry>) = Saver<SnapshotStateMap<String, Float>, FloatArray>(
    save = { m -> FloatArray(images.size) { m[images[it].path] ?: 0f } },
    restore = { a -> mutableStateMapOf<String, Float>().apply { images.zip(a.asList()).forEach { (f, r) -> if (r > 0f) put(f.path, r) } } },
)
/** 看图时最后一次触摸、翻页后屏幕保持亮着多久 */
private const val READ_AWAKE_MS = 5 * 60_000L

/** 从列表点开图片时，把那一层的图片清单直接带过来，不用再取一次 */
object ImageHandoff {
    private var root = ""
    private var folder = ""
    private var images: List<FileEntry> = emptyList()

    fun put(root: Root, folder: String, images: List<FileEntry>) { this.root = root.key; this.folder = folder; this.images = images }

    fun clear() { images = emptyList() }

    fun take(root: Root, folder: String, path: String): List<FileEntry> =
        images.takeIf { this.root == root.key && this.folder == folder && it.any { f -> f.path == path } }.orEmpty()
}

/**
 * 看图：左右滑动切换（放大时拖到边上再翻），双指缩放，双击放大，双击后按住上下拖单指缩放，点两侧翻页、点中间隐藏按钮，旋转，幻灯片。
 * 阅读方式（左右翻 / 日漫从右往左 / 条漫竖向滚动）和看到第几张按文件夹记住。
 */
@Composable
fun ImageScreen(root: Root, path: String, onBack: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val folder = Format.parentOf(path)
    val images by produceState(ImageHandoff.take(root, folder, path), root, path, attempt) {
        if (value.isNotEmpty()) return@produceState
        error = null
        value = try {
            if (External.isExternal(root.key)) listOf(External.describe(ctx, android.net.Uri.parse(path)))
            else app.repo.list(root, folder).items.only(MediaType.IMAGE)
                .also { l -> if (l.none { it.path == path }) error = tr(MR.strings.this_picture_no_longer_exists) }
        } catch (e: Exception) {
            error = Errors.friendly(e, tr(MR.strings.couldnt_load)); emptyList()
        }
    }
    DarkBars()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            error != null -> {
                Failed(error!!, Modifier.align(Alignment.Center)) {
                    // 电脑可能刚开机、换了地址：先重新找
                    if (!root.isLocal) app.api.connection.invalidate()
                    attempt++
                }
                IconButton(onBack, Modifier.statusBarsPadding()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back), tint = Overlay.content) }
            }
            images.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Overlay.content, strokeWidth = 3.dp)
            else -> Viewer(root, folder, images, images.indexOfFirst { it.path == path }.coerceAtLeast(0), onBack)
        }
    }
}

@Composable
private fun Failed(reason: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    Column(modifier.padding(Dimens.xxl), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.BrokenImage, null, Modifier.size(Dimens.iconLg), tint = Overlay.contentDim)
        Text(tr(MR.strings.cant_open_this_picture), Modifier.padding(top = Dimens.md), color = Overlay.content, style = MaterialTheme.typography.titleMedium)
        Text(reason, Modifier.padding(top = Dimens.xs), color = Overlay.contentDim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        FilledTonalButton(onRetry, Modifier.padding(top = Dimens.lg), colors = ButtonDefaults.filledTonalButtonColors(containerColor = Overlay.chip, contentColor = Overlay.content)) { Text(tr(MR.strings.retry)) }
    }
}

/** 黑底上用浅色的状态栏图标；离开时按主题恢复，并把藏起来的系统栏放回来 */
@Composable
private fun DarkBars() {
    val view = LocalView.current
    val dark = isAppInDarkTheme()
    DisposableEffect(Unit) {
        val c = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        c?.isAppearanceLightStatusBars = false
        c?.isAppearanceLightNavigationBars = false
        onDispose {
            c?.isAppearanceLightStatusBars = !dark
            c?.isAppearanceLightNavigationBars = !dark
            c?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun Viewer(root: Root, folder: String, images: List<FileEntry>, start: Int, onBack: () -> Unit) {
    val app = App.get()
    val view = LocalView.current
    val t = LocalTiming.current
    val scope = rememberCoroutineScope()
    val many = images.size > 1
    /** 现在看的是第几张；切换阅读方式时从这里接着看 */
    var at by rememberSaveable { mutableIntStateOf(start) }
    /** 点开这张之前看到第几张，-1 表示没有：给「回到第 N 张」，往后翻过几张就收起来 */
    var before by rememberSaveable { mutableIntStateOf(if (many) Reader.before(app.store.records.readSpot(root, folder), start) else -1) }
    var turned by rememberSaveable { mutableIntStateOf(0) }
    var lastAt by rememberSaveable { mutableIntStateOf(start) }
    var mode by remember { mutableStateOf(if (many) app.store.readMode(root, folder) else ReadMode.LTR) }
    val tapTurn by app.settings.imageTapTurn.state.collectAsState()
    var menu by remember { mutableStateOf(false) }
    val pager = rememberPagerState(start) { images.size }
    var chrome by rememberSaveable { mutableStateOf(true) }
    /** 按钮是自己点出来的，不是刚打开时自动显示的 */
    var called by rememberSaveable { mutableStateOf(false) }
    var slide by rememberSaveable { mutableStateOf(false) }
    val zooms = remember { mutableStateMapOf<Int, ZoomPan>() }
    val turns = remember { mutableStateMapOf<Int, Int>() }
    val vertical = mode == ReadMode.VERTICAL
    val page = pager.settledPage
    val zoomed = !vertical && zooms[pager.currentPage]?.zoomed == true

    // 预先下载后面两三张（只存磁盘、不解码成大图），外网翻得快时少转圈
    val ctx = LocalContext.current
    /** 已经显示出来（或者确定打不开）的页：正在看的这张好了，才去取别的，外网慢时第一张快很多 */
    val shown = remember { mutableStateMapOf<Int, Boolean>() }
    /** 预取好了、在手机上的页 */
    val cached = remember { mutableStateMapOf<Int, Boolean>() }
    val link by app.api.connection.link.collectAsState()
    // 压小的图要多宽：条漫铺满宽度；一张一张看的按窗口短边，横过来不够清楚时再换原图
    val win = LocalWindowInfo.current.containerSize
    val fitPx = rememberUpdatedState(if (vertical) win.width else minOf(win.width, win.height))
    val ahead = remember(root, images) {
        ReadAhead(images.size) { i ->
            val model = smallFirst(app, root, images[i], fitPx.value)
            app.fullImages.execute(ImageRequest.Builder(ctx).data(model).size(64, 64).memoryCachePolicy(CachePolicy.DISABLED).build()).let { it is SuccessResult }.also { ok -> if (ok) cached[i] = true }
        }
    }
    if (many && !root.isLocal) {
        LaunchedEffect(ahead) { ahead.run() }
        LaunchedEffect(at, vertical, vertical || shown[at] == true) {
            if (!vertical && shown[at] != true) return@LaunchedEffect
            delay(300) // 连续翻页时只取停下来的那几张
            ahead.at(at)
        }
    }
    LaunchedEffect(Unit) { app.events.pictureOpened(root, images.getOrNull(at)?.path, folder.takeIf { many }) }
    // 记住看到哪
    LaunchedEffect(at) {
        if (at != lastAt) { lastAt = at; if (++turned > Reader.SETTLED || at == before) before = -1 }
        images.getOrNull(at)?.let { if (many) app.store.records.saveReadSpot(root, folder, it.path, at, images.size, before) }
    }
    // 横向翻页时，页码跟着翻页器走；从竖向切回来时先跳到刚才看的那张
    LaunchedEffect(vertical) {
        if (vertical) return@LaunchedEffect
        if (pager.currentPage != at) pager.scrollToPage(at)
        snapshotFlow { pager.settledPage }.collect { at = it }
    }
    // 翻走的那张恢复原样
    LaunchedEffect(page) { zooms.keys.filter { it != page }.forEach(zooms::remove) }
    LaunchedEffect(chrome) {
        val c = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) } ?: return@LaunchedEffect
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chrome) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
    }
    // 看图时屏幕不熄灭：最后一次触摸或翻页后 5 分钟内保持亮着（放幻灯片时一直亮着），再久就交给系统的自动锁屏
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var awake by remember { mutableStateOf(true) }
    LaunchedEffect(lastTouch, at) { awake = true; delay(READ_AWAKE_MS); awake = false }
    DisposableEffect(slide || awake) { view.keepScreenOn = slide || awake; onDispose { view.keepScreenOn = false } }
    // 音量键翻页（菜单里打开）：音量 - 下一页，音量 + 上一页；条漫翻一屏。按住不放连续翻。
    // 自己点出按钮、或出着菜单时照常调音量，和看小说一样；刚打开时自动显示的按钮不算，一按就翻页并收起
    val volumeKeys by app.settings.imageVolumeKeys.state.collectAsState()
    val stripJump = remember { mutableStateOf<(suspend (Int) -> Unit)?>(null) }
    val stripTurn = remember { mutableStateOf<((Int, Boolean) -> Unit)?>(null) }
    fun jump(to: Int) { slide = false; scope.launch { if (vertical) stripJump.value?.invoke(to) else pager.scrollToPage(to) } }
    /** 左右翻一张；翻到头了说一声，免得以为没点到 */
    fun turnTo(target: Int, now: Boolean) {
        if (target in images.indices) scope.launch { if (now || t.nav == 0) pager.scrollToPage(target) else pager.animateScrollToPage(target) }
        else if (!now) AppMessages.show(if (target < 0) tr(MR.strings.this_is_the_first_picture) else tr(MR.strings.this_is_the_last_picture))
    }
    val keysTurn = volumeKeys && many && !(chrome && called) && !menu
    DisposableEffect(keysTurn, vertical) {
        val mine: ((Boolean, Boolean) -> Unit)? = if (!keysTurn) null else { next, held ->
            chrome = false
            val d = if (next) 1 else -1
            if (vertical) stripTurn.value?.invoke(d, held)
            else {
                // 从正要翻到的那页算起，动画没放完也不会漏翻；按住时直接换页，松手就停在眼前这页
                turnTo(pager.targetPage + d, held)
            }
        }
        VolumeKeys.handler = mine
        // 新的看图页可能比旧的先出现：只清自己设的
        onDispose { if (VolumeKeys.handler === mine) VolumeKeys.handler = null }
    }
    LaunchedEffect(slide, page, zoomed, vertical) {
        if (!slide || zoomed || vertical) return@LaunchedEffect
        delay(SLIDE_MS)
        if (page == images.lastIndex) pager.scrollToPage(0) else pager.animateScrollToPage(page + 1)
    }
    BackHandler(zoomed) { zooms.remove(pager.currentPage) } // 放大着时，返回先还原

    /** 单击：两侧翻页（关掉时、或者只有一张时整屏都是菜单），中间显示/隐藏按钮 */
    fun tapped(fx: Float, fy: Float, turn: (Int) -> Unit) {
        val z = if (tapTurn && many) Reader.zone(fx, fy, mode) else 0
        if (z == 0) { chrome = !chrome; called = chrome; if (chrome) slide = false } else turn(z)
    }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // 只看不拦：有触摸就算在看（10 秒记一次，免得每次移动都重新计时）
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val now = System.currentTimeMillis()
                    if (now - lastTouch > 10_000) lastTouch = now
                }
            }
        },
    ) {
        if (vertical) Strip(root, images, at, onAt = { at = it }, onTap = ::tapped, turner = stripTurn, jumper = stripJump)
        else HorizontalPager(
            pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, pageSpacing = Dimens.lg,
            reverseLayout = mode == ReadMode.RTL, // 日漫：下一页在左边
            key = { images[it].path }, // 放大时由图片自己决定：拖到边上再往外拖才翻页
        ) { i ->
            ImagePage(
                root, images[i], fitPx.value, zooms[i] ?: ZoomPan(), turns[i] ?: 0,
                // 翻页器会提前备好前后各一张。在外面时等预取按顺序取好了再备，不然几张一起抢网速，马上要看的那张反而慢
                load = root.isLocal || i == pager.currentPage || i == pager.targetPage || cached[i] == true || (link?.route == Route.LAN && shown[pager.currentPage] == true),
                onShown = { shown[i] = true },
                onZoom = { zooms[i] = it },
                onTap = { fx, fy ->
                    tapped(fx, fy) { d -> turnTo(pager.currentPage + d, false) }
                },
            )
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter = Motion.overlayIn(t), exit = Motion.overlayOut(t)) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Overlay.scrimStrong, Color.Transparent)))
                    .clickable(interactionSource = null, indication = null) {} // 点在按钮之间不算点图
                    .statusBarsPadding().padding(Dimens.xs).padding(bottom = Dimens.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back), tint = Overlay.content) }
                val f = images[at.coerceIn(images.indices)]
                Column(Modifier.weight(1f).padding(horizontal = Dimens.xs)) {
                    // 一叠图时说是哪一叠，漫画的「002.jpg」没人看；单张时才拿文件名当标题
                    Text(if (many) Format.nameOf(folder).ifEmpty { root.title } else f.name, color = Overlay.content, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(f.name.takeIf { many }, f.size.takeIf { it > 0 }?.let(Format::size), f.mtime.takeIf { it > 0 }?.let(Format::date)).joinToString(" · "),
                        color = Overlay.contentDim, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!many) IconButton({ turns[0] = ((turns[0] ?: 0) + 1) % 4; zooms.remove(0) }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, tr(MR.strings.rotate), tint = Overlay.content) }
            }
        }
        if (many) AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter), enter = Motion.overlayIn(t), exit = Motion.overlayOut(t)) {
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Overlay.scrimStrong)))
                    .clickable(interactionSource = null, indication = null) {} // 点在按钮之间不算点图
                    .navigationBarsPadding().padding(horizontal = Dimens.lg).padding(top = Dimens.xl, bottom = Dimens.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (before in images.indices) FilledTonalButton(
                    { jump(before) }, Modifier.padding(bottom = Dimens.sm).tag("image-back"),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Overlay.chip, contentColor = Overlay.content),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.padding(end = Dimens.sm).size(Dimens.iconMd))
                    Text(tr(MR.strings.back_to_picture, before + 1))
                }
                PageSlider(at, images.size, rtl = mode == ReadMode.RTL) { jump(it) }
                Row(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                    val m = Modifier.weight(1f)
                    ViewerAction(Icons.AutoMirrored.Rounded.MenuBook, tr(MR.strings.reading_mode), m) { menu = true }
                    if (!vertical) {
                        ViewerAction(Icons.AutoMirrored.Rounded.RotateRight, tr(MR.strings.rotate), m) { val p = pager.currentPage; turns[p] = ((turns[p] ?: 0) + 1) % 4; zooms.remove(p) }
                        ViewerAction(if (slide) Icons.Rounded.Pause else Icons.Rounded.Slideshow, if (slide) tr(MR.strings.stop_slideshow) else tr(MR.strings.slideshow), m) { slide = !slide; if (slide) chrome = false }
                    }
                }
            }
        }
    }
    if (menu) RemotePlayerTheme(forceDark = true) {
        ReadModeSheet(
            mode, tapTurn, volumeKeys, onDismiss = { menu = false },
            onMode = { m -> if (m != mode) { slide = false; zooms.clear(); mode = m; app.store.setReadMode(root, folder, m) } },
            onTapTurn = { app.settings.imageTapTurn.set(!tapTurn) }, onVolume = { app.settings.imageVolumeKeys.set(!volumeKeys) },
        )
    }
}

/** 第几张 / 一共几张，中间拖着跳；拖的时候只改数字，松手才翻过去。日漫的进度从右往左走 */
@Composable
private fun PageSlider(at: Int, count: Int, rtl: Boolean, onJump: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.roundToInt() ?: at
    val num = MaterialTheme.typography.labelLarge
    @Composable fun label(n: Int, align: TextAlign, m: Modifier = Modifier) = Text("$n", m.widthIn(min = 32.dp), color = Overlay.content, style = num, textAlign = align)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        label(if (rtl) count else shown + 1, TextAlign.Start, if (rtl) Modifier else Modifier.tag("image-page"))
        ThinSlider(
            dragging ?: at.toFloat(), { dragging = it },
            Modifier.weight(1f).systemGestureExclusion().graphicsLayer { if (rtl) scaleX = -1f }.semantics { contentDescription = tr(MR.strings.picture_position) },
            valueRange = 0f..(count - 1).coerceAtLeast(1).toFloat(), onValueChangeFinished = { dragging?.let { onJump(it.roundToInt()) }; dragging = null },
            color = Overlay.accent, rest = Overlay.contentFaint, thumb = Overlay.content,
        )
        label(if (rtl) shown + 1 else count, TextAlign.End, if (rtl) Modifier.tag("image-page") else Modifier)
    }
}

@Composable
private fun ViewerAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = Dimens.sm), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(22.dp), tint = Overlay.content)
    Text(label, Modifier.padding(top = Dimens.xs), color = Overlay.contentDim, style = MaterialTheme.typography.labelSmall)
}

/** 三种阅读方式各画一个小样子，看图就知道往哪边翻 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadModeSheet(mode: ReadMode, tapTurn: Boolean, volumeKeys: Boolean, onDismiss: () -> Unit, onMode: (ReadMode) -> Unit, onTapTurn: () -> Unit, onVolume: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.lg)) {
            Text(tr(MR.strings.reading_mode), Modifier.padding(horizontal = Dimens.xl), style = MaterialTheme.typography.titleLarge)
            Text(tr(MR.strings.only_applies_to_this_folder), Modifier.padding(horizontal = Dimens.xl), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            Row(Modifier.padding(horizontal = Dimens.xl, vertical = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                ReadMode.entries.forEach { m ->
                    val on = m == mode
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(if (on) cs.primaryContainer else cs.surfaceContainerHighest)
                            .selectable(on, role = Role.RadioButton) { onMode(m) }.padding(vertical = Dimens.lg, horizontal = Dimens.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ModeSketch(m, if (on) cs.primary else cs.onSurfaceVariant)
                        Text(m.title, Modifier.padding(top = Dimens.md), style = MaterialTheme.typography.bodyMedium, color = if (on) cs.onPrimaryContainer else cs.onSurface, textAlign = TextAlign.Center, maxLines = 1)
                        Text(m.hint, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
            Text(tr(MR.strings.applies_to_all_pictures), Modifier.padding(horizontal = Dimens.xl).padding(top = Dimens.sm), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            SwitchRow(null, tr(MR.strings.tap_the_sides_to_turn_pages), null, tapTurn) { onTapTurn() }
            SwitchRow(null, tr(MR.strings.turn_pages_with_the_volume_keys), tr(MR.strings.volume_down_for_the_next_page_volume_up), volumeKeys) { onVolume() }
        }
    }
}

/** 两张并排加一个箭头，或三张连着往下 */
@Composable
private fun ModeSketch(m: ReadMode, ink: Color) = Canvas(Modifier.size(56.dp, 48.dp)) {
    val line = Stroke(2.dp.toPx())
    val corner = CornerRadius(3.dp.toPx())
    if (m == ReadMode.VERTICAL) {
        val w = 24.dp.toPx(); val h = 14.dp.toPx(); val x = (size.width - w) / 2
        repeat(3) { drawRoundRect(ink, Offset(x, it * (h + 3.dp.toPx())), Size(w, h), corner, if (it == 0) Fill else line) }
    } else {
        val w = 24.dp.toPx(); val h = 34.dp.toPx()
        val first = if (m == ReadMode.LTR) 0f else size.width - w
        drawRoundRect(ink, Offset(first, 0f), Size(w, h), corner)
        drawRoundRect(ink, Offset(size.width - w - first, 0f), Size(w, h), corner, line)
        val y = size.height - 4.dp.toPx(); val a = 4.dp.toPx(); val pad = 10.dp.toPx()
        val from = if (m == ReadMode.LTR) pad else size.width - pad; val to = size.width - from; val back = if (m == ReadMode.LTR) -a else a
        drawLine(ink, Offset(from, y), Offset(to, y), 2.dp.toPx(), StrokeCap.Round)
        drawLine(ink, Offset(to, y), Offset(to + back, y - a), 2.dp.toPx(), StrokeCap.Round)
        drawLine(ink, Offset(to, y), Offset(to + back, y + a), 2.dp.toPx(), StrokeCap.Round)
    }
}

/**
 * 条漫：所有图片宽度铺满、上下连在一起滚动。双指缩放（1~4 倍），放大后左右拖动看两边；双击放大/还原。
 * 缩放作用在整列上，手指上下拖动的距离和内容移动的距离一致。
 */
@Composable
private fun Strip(
    root: Root, images: List<FileEntry>, start: Int, onAt: (Int) -> Unit, onTap: (Float, Float, (Int) -> Unit) -> Unit,
    /** 交给外面的「翻一屏」（音量键翻页用） */
    turner: androidx.compose.runtime.MutableState<((Int, Boolean) -> Unit)?>,
    /** 交给外面的「跳到第几张」（底部的进度条用） */
    jumper: androidx.compose.runtime.MutableState<(suspend (Int) -> Unit)?>,
) {
    val t = LocalTiming.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(start)
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    /** 加载过的图片的高宽比，往回滚、或者锁上再解锁回来时占位高度就是对的（不然会滚偏到别的图上） */
    val ratios = rememberSaveable(saver = ratioSaver(images)) { mutableStateMapOf<String, Float>() }
    val current by remember {
        derivedStateOf {
            val li = list.layoutInfo
            val mid = li.viewportSize.height / 2
            li.visibleItemsInfo.lastOrNull { it.offset <= mid }?.index ?: list.firstVisibleItemIndex
        }
    }
    LaunchedEffect(current) { onAt(current) }
    BackHandler(scale > 1f) { scale = 1f; ox = 0f }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        val widthPx = constraints.maxWidth
        fun clampX(x: Float, s: Float) = x.coerceIn(-(bw * s - bw) / 2, (bw * s - bw) / 2)
        val tap by rememberUpdatedState(onTap)
        /** 翻一屏（留一点重叠，免得漏看）：点两侧和音量键共用 */
        fun turnBy(d: Int) {
            val by = d * bh * 0.85f / scale
            scope.launch { if (t.nav == 0) list.scrollBy(by) else list.animateScrollBy(by) }
        }
        DisposableEffect(bh) {
            // 按住时等上一屏滚完再滚下一屏，不然每次都被打断，滚不动
            turner.value = { d, held -> if (!held || !list.isScrollInProgress) turnBy(d) }
            jumper.value = { i -> list.scrollToItem(i) }
            onDispose { turner.value = null; jumper.value = null }
        }
        val zoomMs = if (t.nav == 0) 0 else 220
        val gestures = Modifier.fillMaxSize().pointerInput(bw, bh) {
            val slop = viewConfiguration.touchSlop
            val doubleTapMs = viewConfiguration.doubleTapTimeoutMillis
            val doubleTapDist = 48.dp.toPx()
            val maxV = viewConfiguration.maximumFlingVelocity
            var lastTap: Pair<Long, Offset>? = null
            var pendingTap: Job? = null
            var coast: Job? = null
            coroutineScope {
                awaitEachGesture {
                    // 先于列表看到事件：双指缩放自己处理，单指上下滚动留给列表
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val flinging = list.isScrollInProgress || coast?.isActive == true // 正在滑动时按下只是停住，不算点击
                    coast?.cancel()
                    val vt = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    val prev = lastTap
                    lastTap = null
                    val second = prev != null && down.uptimeMillis - prev.first < doubleTapMs && (down.position - prev.second).getDistance() < doubleTapDist
                    if (second) pendingTap?.cancel()
                    var total = Offset.Zero
                    var multi = false
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val fingers = e.changes.count { it.pressed }
                        val pan = e.calculatePan()
                        total += pan
                        if (fingers >= 2) {
                            multi = true
                            val k = e.calculateZoom()
                            val c = e.calculateCentroid()
                            val s = (scale * k).coerceIn(1f, 4f)
                            val cx = c.x - bw / 2
                            ox = clampX(cx - (cx - ox) * (s / scale) + pan.x, s)
                            scale = s
                            e.changes.forEach { it.consume() }
                        } else if (scale > 1f && !multi) {
                            e.changes.firstOrNull { it.id == down.id }?.let { vt.addPosition(it.uptimeMillis, it.position) }
                            ox = clampX(ox + pan.x, scale)
                        }
                    } while (e.changes.any { it.pressed })
                    // 放大后左右拖：松手后按手指速度继续滑一段（上下的惯性由列表自己处理）
                    if (!multi && scale > 1f && total.getDistance() > slop) {
                        val vx = vt.calculateVelocity().x.coerceIn(-maxV, maxV)
                        coast = launch { glide(this@pointerInput, vx, 0f) { dx, _ -> ox = clampX(ox + dx, scale) } }
                    }
                    if (multi || total.getDistance() > slop || flinging) return@awaitEachGesture
                    if (second) {
                        // 双击：以点的位置为中心放大到 2 倍，或者还原（带过渡动画）
                        val s0 = scale
                        val x0 = ox
                        val s = if (scale > 1f) 1f else 2f
                        val cx = down.position.x - bw / 2
                        val x1 = if (s == 1f) 0f else clampX(cx - (cx - ox) * (s / scale), s)
                        coast = launch { tweenTo(zoomMs) { f -> scale = s0 + (s - s0) * f; ox = x0 + (x1 - x0) * f } }
                        return@awaitEachGesture
                    }
                    lastTap = down.uptimeMillis to down.position
                    pendingTap = launch {
                        delay(doubleTapMs)
                        tap(down.position.x / bw, down.position.y / bh, ::turnBy)
                    }
                }
            }
        }
        Box(gestures) {
            LazyColumn(
                Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = ox },
                state = list,
            ) {
                items(images, key = { it.path }) { f ->
                    StripImage(root, f, widthPx, ratios[f.path]) { ratios[f.path] = it }
                }
            }
        }
        // 长条漫右边的滚动条：拖动时显示第几张
        FastScrollbar(list) { i, _ -> "${(i + 1).coerceAtMost(images.size)} / ${images.size}" }
    }
}

@Composable
private fun StripImage(root: Root, f: FileEntry, widthPx: Int, ratio: Float?, onRatio: (Float) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val model by produceState<Any?>(null, root, f.path) { value = smallFirst(app, root, f, widthPx) }
    /** 0 加载中，1 好了，2 失败 */
    var state by remember(attempt) { mutableIntStateOf(0) }
    // 没加载完时先按常见的竖图比例占位
    Box(Modifier.fillMaxWidth().aspectRatio(1f / (ratio ?: 1.42f)), contentAlignment = Alignment.Center) {
        if (model != null) AsyncImage(
            remember(model, attempt, widthPx) {
                ImageRequest.Builder(ctx).data(model).crossfade(false)
                    .size(coil3.size.Size(coil3.size.Dimension(widthPx), coil3.size.Dimension.Undefined)) // 按屏幕宽度解码，长条图不会太占内存
                    .build()
            },
            f.name, app.fullImages, Modifier.fillMaxSize(), contentScale = ContentScale.FillWidth,
            onState = { s ->
                if (s is AsyncImagePainter.State.Success) {
                    val sz = s.painter.intrinsicSize
                    if (sz.isSpecified && sz.width > 0) onRatio(sz.height / sz.width)
                    state = 1
                } else if (s is AsyncImagePainter.State.Error) state = 2
            },
        )
        if (state == 0) CircularProgressIndicator(color = Overlay.content, strokeWidth = 3.dp)
        if (state == 2) Failed(tr(MR.strings.the_file_is_damaged_its_format_isnt)) { attempt++ }
    }
}

/** 看图时先取的那张：不在家时是电脑压小的，见 [app.remoteplayer.library.MediaRepo.viewModel] */
private suspend fun smallFirst(app: App, root: Root, f: FileEntry, px: Int): Any =
    app.repo.viewModel(root, f, px) { url -> app.fullImages.diskCache?.openSnapshot(url)?.use { true } ?: false }

/** [load] 为 false 时先不取（开始取了就不会停）；[onShown]：显示出来了，或者确定打不开 */
@Composable
private fun ImagePage(root: Root, f: FileEntry, px: Int, zoom: ZoomPan, turns: Int, load: Boolean, onShown: () -> Unit, onZoom: (ZoomPan) -> Unit, onTap: (Float, Float) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var go by remember { mutableStateOf(load) }
    LaunchedEffect(load) { if (load) go = true }
    /** 取这张时要的宽度；之后转屏不重新取 */
    val asked = remember { px }
    val model by produceState<Any?>(null, root, f.path, go) { if (go) value = smallFirst(app, root, f, asked) }
    val full by produceState<Any?>(null, root, f.path) { value = app.repo.imageModel(root, f.path) }
    var size by remember(attempt) { mutableStateOf(Size.Unspecified) }
    /** 0 加载中，1 好了，2 失败 */
    var state by remember(attempt) { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        val odd = turns % 2 == 1
        val (fw, fh) = if (!size.isSpecified) bw to bh else ZoomPan.fit(
            (if (odd) size.height else size.width).toInt(), (if (odd) size.width else size.height).toInt(), bw, bh, enlarge = true,
        )
        // 先看的是压小的：放大（或横屏显示得更宽）就去取原图，取到前照样看着压小的
        val small = state == 1 && full != null && model != full
        val wantFull = small && SmallImages.wantFull(zoom.zoomed, if (odd) fh else fw, size.width, SmallImages.WIDTHS.firstOrNull { it >= asked } ?: asked)
        /** 0 不用取，1 在取，2 换上了，3 没取到（再放大一次重试） */
        var sharp by remember(attempt) { mutableIntStateOf(0) }
        LaunchedEffect(wantFull) {
            if (!wantFull) { if (sharp == 3) sharp = 0; return@LaunchedEffect }
            delay(250) // 手一抖放大一点马上还原的不取
            if (sharp == 0) sharp = 1
        }
        // 手势代码只启动一次，通过这些拿到最新的值
        val z by rememberUpdatedState(zoom)
        val fit by rememberUpdatedState(fw to fh)
        val set by rememberUpdatedState(onZoom)
        val tap by rememberUpdatedState(onTap)
        val perDouble = with(LocalDensity.current) { 60.dp.toPx() } // 拖 60dp 变两倍：一指节约 2 倍，五分之一屏到 8 倍
        val zoomMs = if (LocalTiming.current.nav == 0) 0 else 220
        // 这一页现在在屏幕上的位置：翻页动画没停时页面还在动，点的是左边还是右边要按屏幕算
        val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
        val gestures = Modifier.fillMaxSize().onPlaced { place[0] = it }.pointerInput(bw, bh) {
            val slop = viewConfiguration.touchSlop
            val doubleTapMs = viewConfiguration.doubleTapTimeoutMillis
            val doubleTapDist = 48.dp.toPx()
            val maxV = viewConfiguration.maximumFlingVelocity
            var lastTap: Pair<Long, Offset>? = null
            var pendingTap: Job? = null
            var coast: Job? = null
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pageX = place[0]?.takeIf { it.isAttached }?.positionInRoot()?.x ?: 0f
                    val wasGliding = coast?.isActive == true // 正在惯性滑动时按下只是停住，不算点击
                    coast?.cancel()
                    val prev = lastTap
                    lastTap = null
                    if (prev != null && down.uptimeMillis - prev.first < doubleTapMs && (down.position - prev.second).getDistance() < doubleTapDist) {
                        // 第二次按下：松手 = 固定倍率放大/还原；不松手上下拖 = 单指缩放（往下放大、往上缩小）
                        pendingTap?.cancel()
                        val anchor = down.position
                        val start = z.scale
                        var scaling = false
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val dy = c.position.y - anchor.y
                            if (!scaling && (c.position - anchor).getDistance() > slop) scaling = true
                            if (scaling) {
                                val target = ZoomPan.quickScale(start, dy, perDouble, 8f)
                                set(z.zoom(target / z.scale, anchor.x - bw / 2, anchor.y - bh / 2, fit.first, fit.second, bw, bh, 8f))
                                e.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (!scaling) {
                            val from = z
                            val to = if (z.zoomed) ZoomPan() else z.zoom(2.5f, anchor.x - bw / 2, anchor.y - bh / 2, fit.first, fit.second, bw, bh, 8f)
                            coast = launch { tweenTo(zoomMs) { f -> set(ZoomPan(from.scale + (to.scale - from.scale) * f, from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f)) } }
                        }
                        return@awaitEachGesture
                    }
                    // 双指缩放；放大后单指平移。没放大、或者已经拖到图片边上时，横向滑动留给翻页
                    var total = Offset.Zero
                    var moved = false
                    var multi = false
                    /** 0 还没决定，1 自己平移，2 交给翻页 */
                    var mode = 0
                    val vt = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    do {
                        val e = awaitPointerEvent()
                        e.changes.firstOrNull { it.id == down.id }?.let { vt.addPosition(it.uptimeMillis, it.position) }
                        val fingers = e.changes.count { it.pressed }
                        val pan = e.calculatePan()
                        total += pan
                        if (total.getDistance() > slop) moved = true
                        if (fingers >= 2) multi = true
                        if (mode == 2) continue
                        if (fingers >= 2) {
                            mode = 1
                            val k = e.calculateZoom()
                            val c = e.calculateCentroid()
                            set(z.zoom(k, c.x - bw / 2, c.y - bh / 2, fit.first, fit.second, bw, bh, 8f).pan(pan.x, pan.y, fit.first, fit.second, bw, bh))
                            e.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (z.zoomed) {
                            var step = pan
                            if (mode == 0 && moved) {
                                mode = if (abs(total.x) > abs(total.y) && z.atEdge(total.x, fit.first, bw)) 2 else 1
                                step = total // 判断方向前移动的那一小段也补上，图片不会落后手指
                            }
                            if (mode == 1) {
                                set(z.pan(step.x, step.y, fit.first, fit.second, bw, bh))
                                e.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (e.changes.any { it.pressed })
                    // 放大后拖动：松手后按手指速度继续滑一段，逐渐减速
                    if (mode == 1 && !multi) {
                        val v = vt.calculateVelocity()
                        coast = launch {
                            glide(this@pointerInput, v.x.coerceIn(-maxV, maxV), v.y.coerceIn(-maxV, maxV)) { dx, dy ->
                                set(z.pan(dx, dy, fit.first, fit.second, bw, bh))
                            }
                        }
                    }
                    if (!moved && !multi && !wasGliding) {
                        // 单击要等一下，看是不是双击
                        lastTap = down.uptimeMillis to down.position
                        pendingTap = launch { delay(doubleTapMs); tap((pageX + down.position.x) / bw, down.position.y / bh) }
                    }
                }
            }
        }
        Box(gestures, contentAlignment = Alignment.Center) {
            val m: Modifier = if (odd) with(LocalDensity.current) { Modifier.requiredSize(bh.toDp(), bw.toDp()) } else Modifier.fillMaxSize()
            val placed = m.graphicsLayer {
                scaleX = zoom.scale; scaleY = zoom.scale
                translationX = zoom.x; translationY = zoom.y
                rotationZ = turns * 90f
            }
            if (model != null) AsyncImage(
                remember(model, attempt) {
                    ImageRequest.Builder(ctx).data(model).crossfade(false).size(coil3.size.Size.ORIGINAL) // Coil 会把边长限制在 4096 以内
                        .build() // 私密库的图片进单独的缓存，按隐私设置里的「保留方式」删除
                },
                f.name, app.fullImages,
                // 原图可能有透明的地方：换上后不让压小的从底下透出来
                if (sharp == 2) placed.alpha(0f) else placed,
                contentScale = ContentScale.Fit,
                onState = { s ->
                    if (s is AsyncImagePainter.State.Success) { size = s.painter.intrinsicSize; state = 1 } else if (s is AsyncImagePainter.State.Error) state = 2
                    if (state != 0) onShown()
                },
            )
            if (sharp == 1 || sharp == 2) AsyncImage(
                remember(full) { ImageRequest.Builder(ctx).data(full).crossfade(false).size(coil3.size.Size.ORIGINAL).build() },
                null, app.fullImages, placed, contentScale = ContentScale.Fit,
                onState = { s -> if (s is AsyncImagePainter.State.Success) sharp = 2 else if (s is AsyncImagePainter.State.Error) sharp = 3 },
            )
            if (state == 0) CircularProgressIndicator(color = Overlay.content, strokeWidth = 3.dp)
        }
        if (wantFull && (sharp == 1 || sharp == 3)) Text(
            if (sharp == 1) tr(MR.strings.getting_the_original_picture) else tr(MR.strings.couldnt_get_the_original_zoom_out_and),
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp).clip(MaterialTheme.shapes.small).background(Overlay.scrimMedium).padding(horizontal = Dimens.md, vertical = Dimens.xs),
            color = Overlay.content, style = MaterialTheme.typography.labelMedium,
        )
        if (state == 2) Failed(tr(MR.strings.the_file_is_damaged_its_format_isnt)) { attempt++ }
    }
}

/**
 * 惯性滑动：从速度 ([vx], [vy]) 开始逐渐减速（和系统列表一样的曲线），每帧把位移交给 [apply]。
 * 速度太小时不滑。新的按下会取消它。
 */
private suspend fun glide(density: Density, vx: Float, vy: Float, apply: (Float, Float) -> Unit) {
    val speed = hypot(vx, vy)
    if (speed < 120f) return
    val ux = vx / speed
    val uy = vy / speed
    var last = 0f
    animateDecay(0f, speed, SplineBasedFloatDecayAnimationSpec(density)) { d, _ ->
        val step = d - last
        last = d
        apply(ux * step, uy * step)
    }
}

/** 0→1 的过渡（双击缩放用）；[ms]=0（减少动画）时直接到位 */
private suspend fun tweenTo(ms: Int, apply: (Float) -> Unit) {
    if (ms <= 0) { apply(1f); return }
    animate(0f, 1f, animationSpec = tween(ms, easing = FastOutSlowInEasing)) { f, _ -> apply(f) }
}

/** 一行放几张图片 */
fun imageColumns(width: Dp): Int = (width / 116.dp).toInt().coerceIn(3, 10)

/** 列表里的一行图片方格，[columns] 由 [imageColumns] 算出 */
@Composable
fun ImageRow(root: Root, row: List<FileEntry>, columns: Int, downloaded: (FileEntry) -> Boolean = { false }, onOpen: (FileEntry) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.xs), horizontalArrangement = Arrangement.spacedBy(Dimens.xs)) {
        row.forEach { f -> ImageThumb(root, f, downloaded(f), Modifier.weight(1f).padding(vertical = 2.dp)) { onOpen(f) } }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun ImageThumb(root: Root, f: FileEntry, downloaded: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val app = App.get()
    // 电脑上的用服务端缩略图；本机的和下载到手机的直接读原图，Coil 会按方格大小缩小解码
    val fromPhone = root.isLocal || downloaded
    val model by produceState<Any?>(if (fromPhone) null else app.repo.thumbModel(root, f.path), root, f.path, fromPhone) {
        if (fromPhone) value = app.repo.imageModel(root, f.path)
    }
    Box(modifier.aspectRatio(1f).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick)) {
        val holder = @Composable {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
            }
        }
        SubcomposeAsyncImage(model, f.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, loading = { holder() }, error = { holder() })
        if (downloaded && !root.isLocal) Icon(
            Icons.Rounded.DownloadDone, tr(MR.strings.downloaded_to_this_phone),
            Modifier.align(Alignment.BottomEnd).padding(3.dp).size(16.dp).clip(MaterialTheme.shapes.extraSmall).background(Overlay.scrimMedium).padding(1.dp),
            tint = Overlay.content,
        )
    }
}
