package app.remoteplayer.desktop.ui.novel

import app.remoteplayer.desktop.novel.ink
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowRight
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.novel.DeskNovelHost
import app.remoteplayer.desktop.novel.Highlight
import app.remoteplayer.desktop.novel.SkiaType
import app.remoteplayer.desktop.novel.Spread
import app.remoteplayer.desktop.novel.decodeImage
import app.remoteplayer.desktop.novel.drawNovelPage
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.ErrorState
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.components.TopBar
import app.remoteplayer.desktop.ui.image.hiddenCursor
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.LocalDark
import app.remoteplayer.desktop.ui.theme.LocalTiming
import app.remoteplayer.desktop.ui.theme.Motion
import app.remoteplayer.i18n.*
import app.remoteplayer.novel.NovelLook
import app.remoteplayer.novel.NovelPictures
import app.remoteplayer.novel.NovelReader
import app.remoteplayer.novel.NovelTap
import app.remoteplayer.novel.NovelTurn
import app.remoteplayer.novel.PageInfo
import app.remoteplayer.novel.Paper
import app.remoteplayer.novel.Papers
import app.remoteplayer.novel.SearchHit
import app.remoteplayer.novel.TextSpot
import app.remoteplayer.novel.argb
import app.remoteplayer.novel.percent
import app.remoteplayer.novel.spotAt
import app.remoteplayer.ui.ThinSlider
import dev.icerock.moko.resources.StringResource
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job

/** 右边的面板，同一时间只有一个。[typing] 里有输入框，按键要留给它 */
private enum class Side(private val titleText: StringResource, val typing: Boolean = false) {
    TOC(MR.strings.contents), STYLE(MR.strings.layout_and_themes), FONT(MR.strings.choose_font, true), MORE(MR.strings.more), ENCODING(MR.strings.change_encoding),
    SEARCH(MR.strings.search_in_this_book, true), REPLACE(MR.strings.text_replacement, true), RULES(MR.strings.chapter_rules, true), PASSAGE(MR.strings.this_paragraph, true);

    val title get() = tr(titleText)
}

/** 跳转后「回到刚才」先写着字，过这么久缩成一个图标，不挡正文 */
private const val BACK_PILL_MS = 8_000L
/** 跳过去以后再翻过几页，就不再给「回到刚才」了 */
private const val BACK_PAGES = 4
/** 一行最多放多少个字：再宽，换行时眼睛就找不到下一行了 */
private const val MAX_CHARS = 42
/** 每页放得下这么多个字才并排显示两页 */
private const val MIN_CHARS = 18

/**
 * 看小说：滚轮、按键或点左右两侧翻页，窗口宽时并排显示两页，右键一段可以替换文字、设章节。
 * 排版、存位置都在 core 的 [NovelReader]，和手机是同一套；这里只管显示和操作。
 */
@Composable
fun NovelScreen(app: AppState, root: Root, path: String) {
    val density = LocalDensity.current.density
    // 一本书的活都挂在这个范围里，离开页面就停下并关掉文件。窗口挪到缩放不同的屏幕上时重新打开
    val scope = remember(root, path, density) { CoroutineScope(app.scope.coroutineContext + SupervisorJob(app.scope.coroutineContext.job)) }
    DisposableEffect(scope) { onDispose { scope.cancel() } }
    val reader = remember(scope) { NovelReader(root, path, scope, DeskNovelHost(app.api, app.store, density, scope)) }
    LaunchedEffect(root, path) { app.events.bookOpened(root, path) }
    val data by app.store.data.collectAsState()
    val look = data.novelLook
    val night = if (look.followApp) LocalDark.current else look.night
    val paper = remember(look, night) {
        Papers.find(if (night) look.nightTheme else look.dayTheme, look.customBack.argb(), look.customText.argb(), night)
    }
    NovelTheme(paper) {
        Box(Modifier.fillMaxSize().background(paper.background)) {
            when (val p = reader.phase) {
                is NovelReader.Phase.Failed -> Column {
                    TopBar(reader.title, onBack = app.nav::back)
                    ErrorState(p.reason, tr(MR.strings.cant_open_this_book), onRetry = reader::retry)
                }
                // 第一次排版要知道版心多大，所以还在加载时阅读页就得在
                else -> Reading(app, reader, scope, look, data.novelPages, night, paper)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Reading(app: AppState, reader: NovelReader, scope: CoroutineScope, look: NovelLook, wantPages: Int, night: Boolean, paper: Paper) {
    val data by app.store.data.collectAsState()
    val nowPlaying by app.playback.ui.collectAsState()
    val style = data.novelStyle
    val setLook: (NovelLook) -> Unit = { l -> app.store.update { it.copy(novelLook = l) } }
    val t = LocalTiming.current
    val density = LocalDensity.current.density
    val pictures = remember(reader) { NovelPictures(reader, scope, ::decodeImage) }
    val ready = reader.phase == NovelReader.Phase.Ready
    val full = app.nav.fullscreen

    var side by remember { mutableStateOf<Side?>(null) }
    var hit by remember { mutableStateOf<SearchHit?>(null) }
    var pressed by remember { mutableStateOf<TextSpot?>(null) }
    var replaceSeed by remember { mutableStateOf("") }
    var ruleSeed by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var backTo by remember { mutableStateOf<TextSpot?>(null) }
    var turned by remember { mutableIntStateOf(0) }
    var jumps by remember { mutableIntStateOf(0) }
    var backWide by remember { mutableStateOf(true) }
    var two by remember { mutableStateOf(false) }
    /** 往哪边翻的，动画用；跳转和重新排版时为 0，直接换 */
    var moved by remember { mutableIntStateOf(0) }

    LaunchedEffect(reader.ruleNotice) { reader.ruleNotice?.let { app.toast(it); reader.ruleNoticeShown() } }
    LaunchedEffect(reader.target) { if (reader.target != null) { moved = 0; reader.arrived() } }

    val spread = reader.page?.takeIf { ready }?.let { Spread.of(reader.pages, it, two) }
    // 右边那页也看到了，进度算到它；不然最后一章永远差一点看完
    LaunchedEffect(spread?.last?.key) { spread?.right?.let(reader::seen) }

    fun close() { side = null; pressed = null }
    fun turn(step: Int) {
        val now = spread ?: return
        if (reader.target != null) return
        val to = Spread.next(reader.pages, now, step, two)
        if (to != null) { hit = null; moved = step; reader.settled(to.left); return }
        // 前后的章节还没排好时先不动，只有真的到头才说
        if (step > 0 && now.last.progress >= 1f) app.toast(tr(MR.strings.this_is_the_last_page))
        else if (step < 0 && now.left.start.paragraph == 0) app.toast(tr(MR.strings.this_is_the_first_page))
    }
    /** 要跳走了，记下从哪走的。连着跳几次（一直点下一章）时，回到的是最开始的地方 */
    fun leaving() { if (backTo == null || turned > 1) backTo = reader.position; turned = 0; jumps++ }
    fun jump(go: () -> Unit) { leaving(); close(); go() }
    fun toPage(index: Int) {
        val now = reader.page ?: return
        reader.pages.firstOrNull { it.section == now.section && it.index == index }?.let { leaving(); moved = 0; reader.settled(Spread.of(reader.pages, it, two).left) }
    }
    fun chapter(step: Int) {
        hit = null
        val from = backTo to turned
        leaving()
        if (reader.stepChapter(step)) return
        backTo = from.first; turned = from.second
        app.toast(if (step > 0) tr(MR.strings.this_is_the_last_chapter) else tr(MR.strings.this_is_the_first_chapter))
    }
    fun toggle(s: Side) { if (side == s) close() else { pressed = null; side = s } }
    fun fontBy(d: Int) = reader.setStyle(style.copy(fontSp = (style.fontSp + d).coerceIn(FONT_RANGE)))
    fun toggleNight() = setLook(look.copy(night = !night, followApp = false))
    fun mark() {
        // 两页时，书签在哪一页都算
        val marks = spread?.right?.let(reader::marksOn).orEmpty()
        if (marks.isNotEmpty() && reader.marksOn(spread!!.left).isEmpty()) marks.forEach(reader::removeBookmark) else reader.toggleBookmark()
    }
    // 落到新地方算一次，之后每翻一页算一次
    LaunchedEffect(reader.page?.key) { if (backTo != null && ++turned > BACK_PAGES) backTo = null }
    LaunchedEffect(jumps, side == null) { backWide = true; delay(BACK_PILL_MS); backWide = false }

    // ---- 全屏时，鼠标不动就收起上下两条 ----
    var lastMove by remember { mutableLongStateOf(0L) }
    var onBar by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(lastMove, full, onBar, side) {
        controls = true
        if (full && !onBar && side == null) { delay(2000); controls = false }
    }

    // ---- 按键 ----
    val keys by rememberUpdatedState { e: KeyEvent ->
        when {
            e.type != KeyEventType.KeyDown || e.isAltPressed -> false
            e.key == Key.Escape -> {
                if (side == Side.FONT) side = Side.STYLE else if (side != null) close() else if (app.nav.fullscreen) app.nav.fullscreen = false else app.nav.back()
                true
            }
            e.isCtrlPressed && e.key == Key.F -> { side = Side.SEARCH; true }
            e.key == Key.F11 -> { app.nav.fullscreen = !app.nav.fullscreen; true }
            side?.typing == true -> false
            // Ctrl+方向键留给切歌和音量
            e.isCtrlPressed -> when (e.key) {
                Key.PageDown -> { chapter(1); true }
                Key.PageUp -> { chapter(-1); true }
                Key.Equals, Key.Plus, Key.NumPadAdd -> { fontBy(1); true }
                Key.Minus, Key.NumPadSubtract -> { fontBy(-1); true }
                else -> false
            }
            else -> when (e.key) {
                Key.DirectionRight, Key.DirectionDown, Key.PageDown -> { turn(1); true }
                Key.DirectionLeft, Key.DirectionUp, Key.PageUp -> { turn(-1); true }
                Key.Spacebar -> { turn(if (e.isShiftPressed) -1 else 1); true }
                Key.MoveHome -> { toPage(0); true }
                Key.MoveEnd -> { reader.page?.let { toPage(it.count - 1) }; true }
                Key.LeftBracket -> { chapter(-1); true }
                Key.RightBracket -> { chapter(1); true }
                Key.Equals, Key.Plus, Key.NumPadAdd -> { fontBy(1); true }
                Key.Minus, Key.NumPadSubtract -> { fontBy(-1); true }
                Key.F, Key.Enter, Key.NumPadEnter -> { app.nav.fullscreen = !app.nav.fullscreen; true }
                Key.T -> { toggle(Side.TOC); true }
                Key.S -> { toggle(Side.STYLE); true }
                Key.B -> { if (ready) mark(); true }
                Key.N -> { toggleNight(); true }
                Key.Backspace -> { app.nav.back(); true }
                else -> false
            }
        }
    }
    DisposableEffect(Unit) {
        val h: (KeyEvent) -> Boolean = { keys(it) }
        app.keyHandler = h
        onDispose { if (app.keyHandler === h) app.keyHandler = null }
    }

    val marked = spread != null && reader.bookmarks.isNotEmpty() && spread.pages.any { reader.marksOn(it).isNotEmpty() }
    val top: @Composable () -> Unit = {
        TopBar(reader.title, onBack = { if (full) app.nav.fullscreen = false else app.nav.back() }, subtitle = reader.page?.chapterTitle?.ifEmpty { null } ?: " ") {
            if (!ready) return@TopBar
            TipButton(Icons.AutoMirrored.Rounded.FormatListBulleted, tr(MR.strings.contents_and_bookmarks_t)) { toggle(Side.TOC) }
            TipButton(Icons.Rounded.Search, tr(MR.strings.search_in_this_book_ctrl_f)) { toggle(Side.SEARCH) }
            TipButton(if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (marked) tr(MR.strings.remove_the_bookmark_on_this_page_b) else tr(MR.strings.bookmark_this_page_b), tint = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) { mark() }
            TipButton(Icons.Rounded.TextFields, tr(MR.strings.layout_and_themes_s)) { toggle(Side.STYLE) }
            TipButton(if (night) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, if (night) tr(MR.strings.day_n) else tr(MR.strings.night_n)) { toggleNight() }
            TipButton(Icons.Rounded.MoreHoriz, tr(MR.strings.encoding_text_replacement_chapter_rules)) { toggle(Side.MORE) }
            TipButton(if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (full) tr(MR.strings.exit_full_screen_f) else tr(MR.strings.full_screen_f)) { app.nav.fullscreen = !app.nav.fullscreen }
        }
    }
    val bottom: @Composable () -> Unit = { spread?.let { s -> BottomBar(reader, s, nowPlaying.current != null, ::chapter, ::toPage) } }

    Column(Modifier.fillMaxSize()) {
        if (!full) top()
        val lastPos = remember { arrayOf(Offset.Unspecified) }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerHoverIcon(if (full && !controls) hiddenCursor else PointerIcon.Default)
                // 界面变化时系统也会补发「移动」事件，位置真的变了才算动了鼠标
                .onPointerEvent(PointerEventType.Move) { e -> e.changes.first().position.let { if (it != lastPos[0]) { lastPos[0] = it; lastMove = System.currentTimeMillis() } } },
        ) {
            // ---- 版心 ----
            val (hl, hr) = PageInfo.parse(look.header, PageInfo.HEADER)
            val (fl, fr) = PageInfo.parse(look.footer, PageInfo.FOOTER)
            val header = full && (hl != PageInfo.NONE || hr != PageInfo.NONE)
            val footer = full && (fl != PageInfo.NONE || fr != PageInfo.NONE)
            val em = style.fontSp.dp
            val margin = style.marginHorizontalDp.dp
            val pair = when (wantPages) { 1 -> false; 2 -> true; else -> maxWidth / 2 - margin * 2 >= em * MIN_CHARS }
            two = pair
            val slot = if (pair) maxWidth / 2 else maxWidth
            val textWidth = (slot - margin * 2).coerceIn(em * 4, em * MAX_CHARS)
            val textTop = style.marginVerticalDp.dp + if (header) INFO_HEIGHT else 0.dp
            val textHeight = maxHeight - textTop - style.marginVerticalDp.dp - if (footer) INFO_HEIGHT else 0.dp
            val block = textWidth + margin * 2
            val startX = (maxWidth - block * (if (pair) 2 else 1)) / 2 + margin
            val w = (textWidth.value * density).toInt()
            val h = (textHeight.value * density).toInt()
            LaunchedEffect(w, h) { reader.resize(w, h) }
            /** 第 [i] 页版心的左上角（像素） */
            fun origin(i: Int) = Offset((startX + block * i).value * density, textTop.value * density)

            val widthPx = constraints.maxWidth
            val click by rememberUpdatedState { at: Offset ->
                val x = at.x / widthPx
                when {
                    side != null -> close()
                    x in 0.4f..0.6f -> if (full) lastMove = System.currentTimeMillis()
                    x < 0.4f && look.tap == NovelTap.SIDES -> turn(-1)
                    else -> turn(1)
                }
            }
            val passage by rememberUpdatedState { at: Offset ->
                val s = spread
                if (s != null) {
                    val i = if (s.right != null && at.x >= origin(1).x - margin.value * density) 1 else 0
                    val p = at - origin(i)
                    val spot = s.pages[i].spotAt(p.x, p.y)
                    if (spot != null && reader.textOf(spot.paragraph).isNotEmpty()) { pressed = spot; side = Side.PASSAGE }
                }
            }
            val wheel = remember { floatArrayOf(0f) }
            var wheelAt by remember { mutableLongStateOf(0L) }
            val accent = MaterialTheme.colorScheme.primary
            val marks = buildList {
                hit?.let { add(Highlight(it.paragraph, it.from, it.until, accent.copy(alpha = 0.3f))) }
                if (side == Side.PASSAGE) pressed?.let { add(Highlight(it.paragraph, 0, Int.MAX_VALUE, accent.copy(alpha = 0.14f))) }
            }
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { click(it) } }
                    .onPointerEvent(PointerEventType.Press) { e -> if (e.buttons.isSecondaryPressed) passage(e.changes.first().position) }
                    .onPointerEvent(PointerEventType.Scroll) { e ->
                        // 触摸板一次只滚一点点，攒够一格才翻；惯性滚动也不会一口气翻好几页
                        val dy = e.changes.first().scrollDelta.y
                        if (dy * wheel[0] < 0) wheel[0] = 0f
                        wheel[0] += dy
                        val now = System.currentTimeMillis()
                        if (abs(wheel[0]) >= 1f) { if (now - wheelAt > 120) { wheelAt = now; turn(if (wheel[0] > 0) 1 else -1) }; wheel[0] = 0f }
                    },
            ) {
                if (spread != null) AnimatedContent(
                    spread, contentKey = { it.left.key }, label = "page",
                    transitionSpec = {
                        // 换字号、改窗口后页的编号都变了，不是翻页
                        val same = initialState.left.key.substringBefore(':') == targetState.left.key.substringBefore(':')
                        val spec = tween<androidx.compose.ui.unit.IntOffset>(240, easing = Motion.decelerate)
                        val d = moved
                        when {
                            d == 0 || !same || t.nav == 0 || look.turn == NovelTurn.NONE -> EnterTransition.None togetherWith ExitTransition.None
                            look.turn != NovelTurn.COVER -> slideInHorizontally(spec) { it * d } togetherWith slideOutHorizontally(spec) { -it * d }
                            // 覆盖：前面的一面压在上面被拿走，或者盖回来
                            d > 0 -> EnterTransition.None togetherWith slideOutHorizontally(spec) { -it }
                            else -> slideInHorizontally(spec) { -it } togetherWith ExitTransition.KeepUntilTransitionsFinished
                        }.apply { targetContentZIndex = -(targetState.left.section * 10_000f + targetState.left.index) }.using(null)
                    },
                ) { s ->
                    DisposableEffect(s) {
                        s.pages.forEach(pictures::hold)
                        onDispose { s.pages.forEach(pictures::release) }
                    }
                    Box(Modifier.fillMaxSize().background(paper.background)) {
                        val inner = Modifier.width(block * (if (pair) 2 else 1)).padding(horizontal = margin)
                        if (header) InfoLine(s.left, s.last, reader.title, hl, hr, clock(), paper.faint, Modifier.align(Alignment.TopCenter).then(inner))
                        Canvas(Modifier.fillMaxSize().semantics { contentDescription = s.pages.joinToString("\n") { it.text } }) {
                            val type = reader.type as SkiaType
                            s.pages.forEachIndexed { i, p -> drawNovelPage(p, type, paper.ink, origin(i), marks, pictures::get) }
                        }
                        if (footer) InfoLine(s.left, s.last, reader.title, fl, fr, clock(), paper.faint, Modifier.align(Alignment.BottomCenter).then(inner))
                    }
                }
                if (!ready) CircularProgressIndicator(Modifier.align(Alignment.Center))
            }

            // ---- 全屏时盖在上面的两条 ----
            val bar = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).clickable(null, null) {}
                .onPointerEvent(PointerEventType.Enter) { onBar = true }.onPointerEvent(PointerEventType.Exit) { onBar = false }
            androidx.compose.animation.AnimatedVisibility(full && controls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) { Box(bar) { top() } }
            androidx.compose.animation.AnimatedVisibility(full && controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) { Box(bar) { bottom() } }
            LaunchedEffect(controls, full) { if (!controls || !full) onBar = false }

            // ---- 面板 ----
            // 收起时内容还要留着放完动画
            var last by remember { mutableStateOf(Side.TOC) }
            side?.let { last = it }
            androidx.compose.animation.AnimatedVisibility(
                ready && side != null, Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally(tween(t.nav, easing = Motion.decelerate)) { it }, exit = slideOutHorizontally(tween(t.nav, easing = Motion.accelerate)) { it },
            ) {
                Column(Modifier.shadow(12.dp).width(400.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer).clickable(null, null) {}) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                        if (last == Side.FONT) TipButton(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back_to_layout)) { side = Side.STYLE }
                        Text(last.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TipButton(Icons.Rounded.Close, tr(MR.strings.collapse_esc)) { close() }
                    }
                    when (last) {
                        Side.TOC -> TocPanel(app, reader, onRules = { ruleSeed = null; side = Side.RULES }) { spot -> jump { reader.go(spot) } }
                        Side.STYLE -> StylePanel(style, look, wantPages, night, reader::setStyle, setLook, { n -> app.store.update { it.copy(novelPages = n) } }) { side = Side.FONT }
                        Side.FONT -> FontPanel(style, reader::setStyle)
                        Side.MORE -> MorePanel(reader, { side = Side.ENCODING }, { replaceSeed = ""; side = Side.REPLACE }, { ruleSeed = null; side = Side.RULES }) { f -> jump { reader.goFraction(f) } }
                        Side.ENCODING -> EncodingPanel(reader)
                        Side.SEARCH -> SearchPanel(reader, query, { query = it }) { found -> jump { hit = found; reader.go(found.spot) } }
                        Side.REPLACE -> ReplacePanel(app, reader, replaceSeed)
                        Side.RULES -> RulesPanel(reader, ruleSeed) { side = Side.TOC }
                        Side.PASSAGE -> pressed?.let { p ->
                            PassagePanel(app, reader, p, { replaceSeed = it; side = Side.REPLACE }, { query = it; side = Side.SEARCH }, { ruleSeed = it; side = Side.RULES }, ::close)
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(backTo != null && side == null, Modifier.align(if (backWide) Alignment.BottomCenter else Alignment.BottomEnd).padding(bottom = 56.dp, end = if (backWide) 0.dp else Dimens.lg), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.shadow(6.dp, CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable { backTo?.let(reader::go); backTo = null; hit = null }.heightIn(min = 40.dp).padding(horizontal = if (backWide) 20.dp else Dimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, if (backWide) null else tr(MR.strings.back_to_where_you_were_reading), Modifier.padding(end = if (backWide) Dimens.sm else 0.dp))
                    if (backWide) Text(tr(MR.strings.back_to_where_you_were_reading), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (!full) bottom()
    }
}

/** 上一章、本章进度、下一章。[music]：下面还有一条播放条，这里的进度用灰的，免得两条橙色分不清哪条是歌 */
@Composable
private fun BottomBar(reader: NovelReader, s: Spread, music: Boolean, onChapter: (Int) -> Unit, onPage: (Int) -> Unit) {
    // 拖动时只改数字，松手才翻过去
    var dragging by remember(s.left.key) { mutableStateOf<Float?>(null) }
    val pages = s.left.count
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            dragging?.let { "${it.roundToInt() + 1} / $pages" } ?: pageText(s.left, s.last), Modifier.widthIn(min = 88.dp),
            style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        TipButton(Icons.Rounded.KeyboardDoubleArrowLeft, tr(MR.strings.previous_chapter_2), enabled = reader.chapters.withIndex().any { (i, c) -> i < reader.chapter && !c.hidden }) { onChapter(-1) }
        ThinSlider(
            dragging ?: s.left.index.toFloat(), { dragging = it }, Modifier.weight(1f).semantics { contentDescription = tr(MR.strings.position_in_this_chapter) },
            enabled = pages > 1, valueRange = 0f..(pages - 1).coerceAtLeast(1).toFloat(), onValueChangeFinished = { dragging?.let { onPage(it.roundToInt()) }; dragging = null },
            color = if (music) color else MaterialTheme.colorScheme.primary,
        )
        TipButton(Icons.Rounded.KeyboardDoubleArrowRight, tr(MR.strings.next_chapter_2), enabled = reader.chapters.withIndex().any { (i, c) -> i > reader.chapter && !c.hidden }) { onChapter(1) }
        Text(tr(MR.strings.of_the_book, percent(s.last.progress)), Modifier.padding(start = Dimens.sm), style = MaterialTheme.typography.labelLarge, color = color)
    }
}
