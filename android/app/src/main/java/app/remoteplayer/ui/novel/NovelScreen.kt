package app.remoteplayer.ui.novel

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.remoteplayer.App
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.novel.NovelHighlight
import app.remoteplayer.novel.NovelLook
import app.remoteplayer.novel.NovelPictures
import app.remoteplayer.novel.NovelReader
import app.remoteplayer.novel.NovelTap
import app.remoteplayer.novel.NovelTurn
import app.remoteplayer.novel.PageInfo
import app.remoteplayer.novel.PaintType
import app.remoteplayer.novel.Paper
import app.remoteplayer.novel.Papers
import app.remoteplayer.novel.PhoneNovelHost
import app.remoteplayer.novel.SearchHit
import app.remoteplayer.novel.Sentence
import app.remoteplayer.novel.TextSpot
import app.remoteplayer.novel.argb
import app.remoteplayer.novel.decode
import app.remoteplayer.novel.drawNovelPage
import app.remoteplayer.novel.spotAt
import app.remoteplayer.ui.components.ErrorState
import app.remoteplayer.ui.components.LoadingState
import app.remoteplayer.ui.components.VolumeKeys
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.LocalDark
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.Motion
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.ui.theme.isAppInDarkTheme
import app.remoteplayer.util.AppMessages
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** 盖在正文上的东西，同一时间只有一个 */
private enum class Sheet { NONE, MENU, STYLE, TURNING, ENCODING, REPLACE, MORE, PASSAGE, SPEECH, TOC, RULES, SEARCH }

private val SHEETS = setOf(Sheet.STYLE, Sheet.TURNING, Sheet.ENCODING, Sheet.REPLACE, Sheet.MORE, Sheet.PASSAGE, Sheet.SPEECH)
private val SCREENS = setOf(Sheet.TOC, Sheet.RULES, Sheet.SEARCH)

/** 最后一次翻页后屏幕保持亮着多久，再久就交给系统锁屏 */
private const val AWAKE_MS = 5 * 60_000L
/** 跳转后「回到刚才」先写着字，过这么久缩成一个图标，不挡正文 */
private const val BACK_PILL_MS = 8_000L
/** 跳过去以后再翻过几页，就不再给「回到刚才」了 */
private const val BACK_PAGES = 4

/**
 * 看小说：左右翻页，点中间出菜单，长按一段可以替换文字、设章节。
 * 排版、存位置都在 [NovelReader]，这里只管显示和操作。
 */
@Composable
fun NovelScreen(root: Root, path: String, onBack: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    val reader = remember(root, path) { NovelReader(root, path, scope, PhoneNovelHost(app, app.novels, app.settings, app.repo)) }
    LaunchedEffect(root, path) { app.events.bookOpened(root, path) }
    val look by app.settings.novelLook.state.collectAsState()
    val night = if (look.followApp) LocalDark.current else look.night
    val paper = remember(look, night) {
        Papers.find(if (night) look.nightTheme else look.dayTheme, look.customBack.argb(), look.customText.argb(), night)
    }
    NovelTheme(paper) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Box(Modifier.fillMaxSize().background(paper.background)) {
                when (val p = reader.phase) {
                    is NovelReader.Phase.Failed -> {
                        ErrorState(p.reason, title = tr(MR.strings.cant_open_this_book), onRetry = {
                            // 电脑可能刚开机、换了地址：先重新找
                            if (!root.isLocal) app.api.connection.invalidate()
                            reader.retry()
                        })
                        IconButton(onBack, Modifier.statusBarsPadding()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back)) }
                    }
                    // 第一次排版要知道版心多大，所以还在加载时阅读页就得在
                    else -> Reading(reader, look, night, paper, onBack)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun Reading(reader: NovelReader, look: NovelLook, night: Boolean, paper: Paper, onBack: () -> Unit) {
    val app = App.get()
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val t = LocalTiming.current
    val scope = rememberCoroutineScope()
    val style by app.settings.novelStyle.state.collectAsState()
    val setLook = app.settings.novelLook::set
    val pictures = remember(reader) { NovelPictures(reader, scope, ::decode) }
    var sheet by rememberSaveable { mutableStateOf(Sheet.NONE) }
    val pager = rememberPagerState { reader.pages.size }
    val grip = remember(pager) { CurlGrip(pager) }
    val curling = look.turn == NovelTurn.CURL
    val ready = reader.phase == NovelReader.Phase.Ready

    var hit by remember { mutableStateOf<SearchHit?>(null) }
    var pressed by remember { mutableStateOf<TextSpot?>(null) }
    var replaceSeed by rememberSaveable { mutableStateOf("") }
    var ruleSeed by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var backTo by remember { mutableStateOf<TextSpot?>(null) }
    var turned by remember { mutableIntStateOf(0) }
    var jumps by remember { mutableIntStateOf(0) }
    var backWide by remember { mutableStateOf(true) }
    /** 版心左上角在屏幕上的位置，把长按的坐标换算到页里 */
    var origin by remember { mutableStateOf(Offset.Zero) }
    var dimming by remember { mutableStateOf<Float?>(null) }
    /** 亮度条：滑动时出现，松手后再留一会儿，好点「自动」 */
    var dimBar by remember { mutableStateOf(false) }
    LaunchedEffect(dimBar, dimming, look.brightness) { if (dimBar && dimming == null) { delay(DIM_BAR_MS); dimBar = false } }

    LaunchedEffect(reader.ruleNotice) { reader.ruleNotice?.let { AppMessages.show(it); reader.ruleNoticeShown() } }

    // ---- 翻页 ----
    LaunchedEffect(reader.target, reader.pages) {
        val i = reader.pages.indexOfFirst { it.key == reader.target }
        if (i >= 0) { pager.scrollToPage(i); reader.arrived() }
    }
    LaunchedEffect(reader) {
        // 换窗口时 pages 先变、翻页器后量，这时用序号去取会取到别的章；翻页器自己量出来的 key 才对得上
        snapshotFlow {
            if (pager.isScrollInProgress) null
            else pager.layoutInfo.visiblePagesInfo.firstOrNull { it.index == pager.currentPage }?.key
        }.filterNotNull().collect { key -> reader.pages.firstOrNull { it.key == key }?.let(reader::settled) }
    }
    // still：音量键按住不放时不放动画，松手就停在眼前这页
    // caught：手指点下去时把还在放的动画按停了，值是那时正要翻到的页
    fun turn(d: Int, still: Boolean = false, caught: Int? = null) {
        if (!ready) return
        // 从正要翻到的那页算起，点得快也不会漏翻
        val to = (caught ?: pager.targetPage) + d
        if (to !in reader.pages.indices) {
            // 窗口还没跟上时先不动，只有真的到头才说
            val edge = reader.pages.getOrNull(pager.currentPage) ?: return
            if (d > 0 && edge.progress >= 1f) AppMessages.show(tr(MR.strings.this_is_the_last_page))
            else if (d < 0 && edge.start.paragraph == 0) AppMessages.show(tr(MR.strings.this_is_the_first_page))
            return
        }
        grip.auto()
        // 仿真翻页放慢些才看得清；连着点时不拖慢
        val spec: AnimationSpec<Float> = if (curling && caught == null && !pager.isScrollInProgress) tween(CURL_MS, easing = FastOutSlowInEasing) else tween(260, easing = Motion.decelerate)
        scope.launch {
            // 手指一松翻页器会自己归位，等它开始了再接过来，不然会被它打断
            if (caught != null) withFrameNanos {}
            if (still || t.nav == 0 || look.turn == NovelTurn.NONE) pager.scrollToPage(to) else pager.animateScrollToPage(to, animationSpec = spec)
        }
    }
    /** 要跳走了，记下从哪走的。连着跳几次（一直点下一章）时，回到的是最开始的地方 */
    fun leaving() { if (backTo == null || turned > 1) backTo = reader.position; turned = 0; jumps++ }
    fun jump(go: () -> Unit) { leaving(); sheet = Sheet.NONE; go() }
    // 落到新地方算一次，之后每翻一页算一次
    LaunchedEffect(reader.page?.key) { if (backTo != null && ++turned > BACK_PAGES) backTo = null }
    LaunchedEffect(jumps, sheet == Sheet.NONE) { backWide = true; delay(BACK_PILL_MS); backWide = false }

    // 不能写 ::turn：局部函数的引用两次比较相等，会一直留着第一次（还没加载完）的那份
    val turner by rememberUpdatedState { d: Int, still: Boolean, caught: Int? -> turn(d, still, caught) }
    // ---- 听书 ----
    val speech = app.speech
    val listening = speech.now.collectAsState().value?.takeIf { it.root == reader.root && it.path == reader.path }
    fun listen(from: TextSpot) { reader.speech()?.let { speech.start(it, from) } }
    LaunchedEffect(reader.edition, reader.busy) { if (reader.edition > 0 && !reader.busy) reader.speech()?.let { speech.update(it, reader.position) } }
    val reading = listening?.sentence
    /** 上一次跟着念到的那句。它不在眼前的页上，说明用户自己翻开了，就不再把页面拉回去 */
    var followed by remember { mutableStateOf<Sentence?>(null) }
    LaunchedEffect(reading, ready, reader.target, listening == null) {
        if (listening == null) { followed = null; return@LaunchedEffect }
        if (reading == null || !ready || reader.target != null) return@LaunchedEffect
        val page = reader.page ?: return@LaunchedEffect
        val last = followed
        if (last != null && last != reading && !page.shows(last) && !page.shows(reading)) return@LaunchedEffect
        if (!page.shows(reading)) {
            val next = reader.pages.getOrNull(pager.currentPage + 1)
            if (next != null && next.shows(reading) && pager.settledPage == pager.currentPage) turn(1) else reader.go(reading.start)
        }
        followed = reading
    }
    // 一句话跨两页：念过了这一页上的部分再翻
    LaunchedEffect(reading, followed, reader.page?.key, listening?.playing) {
        val page = reader.page ?: return@LaunchedEffect
        if (reading == null || listening?.playing != true || followed != reading || !page.shows(reading)) return@LaunchedEffect
        val share = page.shareOf(reading)
        if (share >= 1f) return@LaunchedEffect
        while (speech.heard < share) delay(200)
        if (speech.now.value?.sentence == reading) turner(1, false, null)
    }

    val covered = sheet != Sheet.NONE && sheet != Sheet.MENU
    // 听书时、出着菜单或面板时，音量键照常调音量
    val keys = look.volumeKeys && sheet == Sheet.NONE && listening?.playing != true
    DisposableEffect(keys) {
        val mine: ((Boolean, Boolean) -> Unit)? = if (!keys) null else { next, held -> turner(if (next) 1 else -1, held, null) }
        VolumeKeys.handler = mine
        onDispose { if (VolumeKeys.handler === mine) VolumeKeys.handler = null }
    }

    // ---- 屏幕：系统栏、亮度、常亮 ----
    val window = (view.context as? Activity)?.window
    val appDark = isAppInDarkTheme()
    val showBars = sheet == Sheet.MENU || sheet in SCREENS
    LaunchedEffect(showBars, paper.dark) {
        val c = window?.let { WindowCompat.getInsetsController(it, view) } ?: return@LaunchedEffect
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.isAppearanceLightStatusBars = !paper.dark
        c.isAppearanceLightNavigationBars = !paper.dark
        if (showBars) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
    }
    val brightness = dimming ?: look.brightness
    LaunchedEffect(brightness) { window?.apply { attributes = attributes.apply { screenBrightness = brightness } } }
    DisposableEffect(Unit) {
        onDispose {
            window?.let { w ->
                WindowCompat.getInsetsController(w, view).apply {
                    isAppearanceLightStatusBars = !appDark
                    isAppearanceLightNavigationBars = !appDark
                    show(WindowInsetsCompat.Type.systemBars())
                }
                w.attributes = w.attributes.apply { screenBrightness = -1f }
            }
        }
    }
    var lastTouch by remember { mutableLongStateOf(0L) }
    var awake by remember { mutableStateOf(true) }
    // 听书时页面自己会翻，不算在看：不然整晚都不锁屏
    LaunchedEffect(lastTouch, if (listening?.playing == true) null else reader.page) { awake = true; delay(AWAKE_MS); awake = false }
    DisposableEffect(awake, look.keepAwake) { view.keepScreenOn = awake && look.keepAwake; onDispose { view.keepScreenOn = false } }

    BackHandler(sheet != Sheet.NONE) { sheet = if (sheet == Sheet.RULES) Sheet.TOC else Sheet.NONE; pressed = null }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxPanel = maxHeight * 0.62f
        val (hl, hr) = PageInfo.parse(look.header, PageInfo.HEADER)
        val (fl, fr) = PageInfo.parse(look.footer, PageInfo.FOOTER)
        val header = hl != PageInfo.NONE || hr != PageInfo.NONE
        val footer = fl != PageInfo.NONE || fr != PageInfo.NONE
        // 系统栏藏起来也按它在时留位置，出菜单时正文才不会跳
        val insets = WindowInsets.statusBarsIgnoringVisibility.only(WindowInsetsSides.Top)
        val sides = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
        val clock = clock()

        val widthPx = constraints.maxWidth
        val latest by rememberUpdatedState(look)
        fun tapped(at: Offset, caught: Int?) {
            lastTouch = System.currentTimeMillis()
            hit = null
            val x = at.x / widthPx
            when {
                sheet != Sheet.NONE -> { sheet = Sheet.NONE; pressed = null }
                x in 0.33f..0.67f -> sheet = Sheet.MENU
                x < 0.33f && latest.tap == NovelTap.SIDES -> turner(-1, false, caught)
                else -> turner(1, false, caught)
            }
        }
        val gestures = Modifier.pointerInput(widthPx) {
            detectTapGestures(
                onLongPress = { at ->
                    val spot = (at - origin).let { p -> reader.pages.getOrNull(pager.currentPage)?.spotAt(p.x, p.y) }
                    if (spot != null && reader.textOf(spot.paragraph).isNotEmpty()) { pressed = spot; sheet = Sheet.PASSAGE; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                },
                onTap = { tapped(it, null) },
            )
        }.then(
            if (look.edgeBrightness) Modifier.pointerInput(widthPx) {
                var on = false
                detectVerticalDragGestures(
                    onDragStart = { on = it.x < widthPx * 0.15f; if (on) { dimming = latest.brightness.takeIf { b -> b >= 0 } ?: systemBrightness(view.context); dimBar = true } },
                    onDragEnd = { dimming?.let { setLook(latest.copy(brightness = it)) }; dimming = null },
                    onDragCancel = { dimming = null },
                ) { change, dy ->
                    val now = dimming
                    if (on && now != null) { change.consume(); dimming = (now - dy / size.height).coerceIn(0.01f, 1f) }
                }
            } else Modifier,
        ).then(
            // 没有动画时不让页面跟着手指走，滑一下直接换
            if (look.turn == NovelTurn.NONE) Modifier.pointerInput(Unit) {
                var sum = 0f
                detectHorizontalDragGestures(onDragStart = { sum = 0f }, onDragEnd = { if (sum.absoluteValue > 40.dp.toPx()) turner(if (sum < 0) 1 else -1, true, null) }) { c, dx -> c.consume(); sum += dx }
            } else Modifier,
        )

        val highlights = buildList {
            reading?.let { add(NovelHighlight(it.paragraph, it.from, it.until, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))) }
            hit?.let { add(NovelHighlight(it.paragraph, it.from, it.until, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))) }
            if (sheet == Sheet.PASSAGE) pressed?.let { add(NovelHighlight(it.paragraph, 0, Int.MAX_VALUE, MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))) }
        }
        val snap = PagerDefaults.flingBehavior(
            pager, snapAnimationSpec = if (curling) tween(CURL_MS, easing = LinearOutSlowInEasing) else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f),
            snapPositionalThreshold = if (curling) 0.2f else 0.5f,
        )
        val enough = with(LocalDensity.current) { 500.dp.toPx() }
        HorizontalPager(
            pager, Modifier.fillMaxSize().then(gestures).tapWhileTurning(pager, widthPx, ::tapped).then(if (curling) Modifier.curlGrip(grip) else Modifier), beyondViewportPageCount = 1,
            flingBehavior = if (curling) remember(snap, grip, enough) { grip.fling(snap, enough) } else snap,
            userScrollEnabled = look.turn != NovelTurn.NONE && !covered,
            key = { reader.pages.getOrNull(it)?.key ?: it },
        ) { i ->
            val page = reader.pages.getOrNull(i)
            DisposableEffect(page?.key) {
                page?.let(pictures::hold)
                onDispose { page?.let(pictures::release) }
            }
            Column(
                Modifier.fillMaxSize().then(
                    when (look.turn) {
                        NovelTurn.CURL -> Modifier.curl(pager, grip, i, paper)
                        NovelTurn.COVER -> Modifier.cover(pager, i)
                        else -> Modifier.graphicsLayer {}
                    },
                )
                    .background(paper.background).windowInsetsPadding(insets).windowInsetsPadding(sides)
                    .padding(horizontal = style.marginHorizontalDp.dp),
            ) {
                if (header) InfoLine(page, reader.title, hl, hr, clock, paper.faint)
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = style.marginVerticalDp.dp)) {
                    if (page != null) Canvas(
                        Modifier.fillMaxSize().tag("novel-page").semantics { contentDescription = page.text },
                    ) { drawNovelPage(page, reader.type as PaintType, paper.ink, highlights = highlights, picture = pictures::get) }
                }
                if (footer) InfoLine(page, reader.title, fl, fr, clock, paper.faint)
                Box(Modifier.height(Dimens.sm))
            }
        }
        // 版心的大小单独量一份：翻页器里还没有页时也要量得出来
        Column(Modifier.fillMaxSize().windowInsetsPadding(insets).windowInsetsPadding(sides).padding(horizontal = style.marginHorizontalDp.dp)) {
            if (header) Box(Modifier.height(INFO_HEIGHT))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = style.marginVerticalDp.dp).onGloballyPositioned { origin = it.positionInRoot() }) {
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                LaunchedEffect(w, h) { reader.resize(w, h) }
            }
            if (footer) Box(Modifier.height(INFO_HEIGHT))
            Box(Modifier.height(Dimens.sm))
        }

        if (!ready) {
            LoadingState()
            IconButton(onBack, Modifier.statusBarsPadding()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back)) }
        }

        // ---- 菜单和面板 ----
        val up = slideInVertically(tween(t.nav, easing = Motion.decelerate)) { it }
        val down = slideOutVertically(tween(t.nav, easing = Motion.accelerate)) { it }
        AnimatedVisibility(ready && sheet == Sheet.MENU, enter = slideInVertically(tween(t.nav, easing = Motion.decelerate)) { -it }, exit = slideOutVertically(tween(t.nav, easing = Motion.accelerate)) { -it }) {
            val page = reader.page
            MenuTop(
                reader.title, page?.chapterTitle.orEmpty(),
                marked = page != null && reader.bookmarks.isNotEmpty() && reader.marksOn(page).isNotEmpty(),
                onBack = onBack, onSearch = { sheet = Sheet.SEARCH }, onMark = reader::toggleBookmark,
            )
        }
        AnimatedVisibility(ready && sheet == Sheet.MENU, Modifier.align(Alignment.BottomCenter), enter = up, exit = down) {
            val page = reader.page
            if (page != null) MenuBottom(
                page.index, page.count, page.progress, dark = night,
                hasPrev = reader.chapters.withIndex().any { (i, c) -> i < reader.chapter && !c.hidden },
                hasNext = reader.chapters.withIndex().any { (i, c) -> i > reader.chapter && !c.hidden },
                onPage = { n ->
                    val i = reader.pages.indexOfFirst { it.section == page.section && it.index == n }
                    if (i >= 0) { leaving(); scope.launch { pager.scrollToPage(i) } }
                },
                onChapter = { step -> leaving(); reader.stepChapter(step) },
                onToc = { sheet = Sheet.TOC }, onStyle = { sheet = Sheet.STYLE },
                onNight = { setLook(look.copy(night = !night, followApp = false)) },
                onEncoding = if (reader.plain) ({ sheet = Sheet.ENCODING }) else null, onMore = { sheet = Sheet.MORE },
                listening = listening != null, onListen = { if (listening == null) listen(reader.position); sheet = Sheet.SPEECH },
            )
        }
        // 收起时内容还要留着放完动画
        var last by remember { mutableStateOf(Sheet.STYLE) }
        if (sheet in SHEETS) last = sheet
        AnimatedVisibility(ready && sheet in SHEETS, Modifier.align(Alignment.BottomCenter), enter = up, exit = down) {
            Panel(maxHeight = maxPanel) {
                when (last) {
                    Sheet.ENCODING -> EncodingContent(reader.encoding, reader.encodingAuto, reader::previewEncoding, reader::chooseEncoding)
                    Sheet.REPLACE -> ReplaceContent(reader.bookRules, reader.allRules, replaceSeed, reader::previewReplace, reader::saveRules, reader::removeRule)
                    Sheet.MORE -> MoreContent(reader, onReplace = { replaceSeed = ""; sheet = Sheet.REPLACE }, onRules = { ruleSeed = null; sheet = Sheet.RULES }, onTurning = { sheet = Sheet.TURNING }) { f -> jump { reader.goFraction(f) } }
                    Sheet.SPEECH -> SpeechContent(speech, listening) { sheet = Sheet.NONE }
                    Sheet.PASSAGE -> pressed?.let { p ->
                        PassageContent(
                            reader, p, onReplace = { replaceSeed = it; sheet = Sheet.REPLACE }, onSearch = { query = it; sheet = Sheet.SEARCH },
                            onRule = { ruleSeed = it; sheet = Sheet.RULES }, onListen = { followed = null; listen(p); pressed = null; sheet = Sheet.SPEECH }, onDone = { sheet = Sheet.NONE; pressed = null },
                        )
                    }
                    else -> androidx.compose.runtime.key(last) { StyleContent(style, look, night, if (last == Sheet.TURNING) 2 else 0, reader::setStyle, setLook) }
                }
            }
        }
        var lastScreen by remember { mutableStateOf(Sheet.TOC) }
        if (sheet in SCREENS) lastScreen = sheet
        AnimatedVisibility(ready && sheet in SCREENS, enter = Motion.navEnter(t), exit = Motion.navPopExit(t)) {
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                    .clickable(interactionSource = null, indication = null) {}.windowInsetsPadding(sides).statusBarsPadding().navigationBarsPadding(),
            ) {
                when (lastScreen) {
                    Sheet.RULES -> RulesPage(reader, ruleSeed, onBack = { sheet = Sheet.TOC }) { sheet = Sheet.TOC }
                    Sheet.SEARCH -> {
                        PageTitle(tr(MR.strings.search_in_this_book), { sheet = Sheet.NONE })
                        SearchContent(query, reader::search, { query = it }) { h -> jump { hit = h; reader.go(h.spot) } }
                    }
                    else -> TocPage(reader, onBack = { sheet = Sheet.NONE }, onRules = { ruleSeed = null; sheet = Sheet.RULES }) { spot -> jump { reader.go(spot) } }
                }
            }
        }

        AnimatedVisibility(
            backTo != null && (sheet == Sheet.NONE || sheet == Sheet.MENU), Modifier.align(if (backWide) Alignment.BottomCenter else Alignment.BottomEnd).padding(end = if (backWide) 0.dp else Dimens.lg).navigationBarsPadding()
                .padding(bottom = if (sheet == Sheet.MENU) 172.dp else 44.dp) /* 菜单开着时在它上面 */,
            enter = Motion.overlayIn(t), exit = Motion.overlayOut(t),
        ) { FloatingPill(Icons.AutoMirrored.Rounded.Undo, tr(MR.strings.back_to_where_you_were_reading), Modifier.tag("novel-back"), wide = backWide) { backTo?.let(reader::go); backTo = null; hit = null } }
        val away = reading != null && followed != null && followed != reading && reader.page?.shows(reading) == false
        AnimatedVisibility(
            away && backTo == null && sheet == Sheet.NONE, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 44.dp),
            enter = Motion.overlayIn(t), exit = Motion.overlayOut(t),
        ) { FloatingPill(Icons.Rounded.Headphones, tr(MR.strings.back_to_where_its_reading_aloud)) { followed = null; reading?.let { reader.go(it.start) } } }
        AnimatedVisibility(dimBar, Modifier.align(Alignment.Center), enter = Motion.overlayIn(t), exit = Motion.overlayOut(t)) {
            Row(
                Modifier.clip(Pill).background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(interactionSource = null, indication = null) {}.padding(start = 20.dp, end = Dimens.sm, top = Dimens.sm, bottom = Dimens.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (brightness < 0) tr(MR.strings.brightness_follows_the_system) else tr(MR.strings.brightness, (brightness * 100).roundToInt()), Modifier.padding(end = Dimens.md),
                    style = MaterialTheme.typography.titleMedium,
                )
                // 再点一次回到手动，从系统现在的亮度接着调
                Choice(tr(MR.strings.auto), brightness < 0) { setLook(look.copy(brightness = if (look.brightness < 0) systemBrightness(view.context) else -1f)) }
            }
        }
    }
}

@Composable
private fun FloatingPill(icon: ImageVector, text: String, modifier: Modifier = Modifier, wide: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.shadow(6.dp, Pill).clip(Pill).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = if (wide) 20.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, if (wide) null else text, Modifier.padding(end = if (wide) Dimens.sm else 0.dp))
        if (wide) Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

private const val DIM_BAR_MS = 3000L
private const val CURL_MS = 420
internal val INFO_HEIGHT = 28.dp

/** 覆盖翻页：上一页盖在上面被拿走，下一页在底下不动 */
private fun Modifier.cover(pager: PagerState, i: Int) = zIndex(-i.toFloat()).graphicsLayer {
    val away = (pager.currentPage - i) + pager.currentPageOffsetFraction
    if (away < 0) translationX = away.coerceAtLeast(-1f) * size.width
    else if (away > 0) shadowElevation = 12.dp.toPx()
}
