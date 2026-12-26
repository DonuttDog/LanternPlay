package app.remoteplayer.ui.theme

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.remoteplayer.ui.Timing
import kotlinx.coroutines.delay

/**
 * 动画分两档：
 * - 求快（进出文件夹、按钮、浮层、筛选）：≤ 200 ms，旧页面不先消失，不拦手；
 * - 求好看（打开播放页、换歌、首页出现）：300–450 ms，用强调曲线和共享元素。
 * 时长都来自 [LocalTiming]，「减少动画」时为 0，下面的函数会直接返回「无动画」。
 */
object Motion {
    /** 进场：先快后慢 */
    val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    /** 离场：先慢后快 */
    val accelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun <T> quick(t: Timing): FiniteAnimationSpec<T> = tween(t.quick, easing = FastOutSlowInEasing)
    fun <T> hero(t: Timing): FiniteAnimationSpec<T> = tween(t.hero, easing = decelerate)

    // 页面之间：新页从右侧一小段滑入，旧页向左退一点并半透明（不会先变空露出底色）
    fun navEnter(t: Timing): EnterTransition = if (t.nav == 0) EnterTransition.None else
        slideInHorizontally(tween(t.nav, easing = decelerate)) { it / 10 } + fadeIn(tween(t.nav, easing = decelerate))
    fun navExit(t: Timing): ExitTransition = if (t.nav == 0) ExitTransition.None else
        slideOutHorizontally(tween(t.nav, easing = decelerate)) { -it / 16 } + fadeOut(tween(t.nav), targetAlpha = 0.4f)
    fun navPopEnter(t: Timing): EnterTransition = if (t.nav == 0) EnterTransition.None else
        slideInHorizontally(tween(t.nav, easing = decelerate)) { -it / 16 } + fadeIn(tween(t.nav), initialAlpha = 0.4f)
    fun navPopExit(t: Timing): ExitTransition = if (t.nav == 0) ExitTransition.None else
        slideOutHorizontally(tween(t.nav, easing = decelerate)) { it / 10 } + fadeOut(tween(t.nav, easing = decelerate))

    // 边缘滑动返回（预测性返回）：页面跟着手指整页往外滑，下面的页面从暗处稍微移回来，
    // 和 iOS、微信等的侧滑返回一样。用线性曲线，手指拖多少页面就走多少；松手后剩下的一段很快走完。
    // 不设置的话导航库默认把旧页面缩小到 70% 并用较慢的弹簧动画，而且不受「减少动画」控制。
    // 减少动画时什么都不动，松手立刻返回。
    fun backExit(t: Timing, edge: Int): ExitTransition = if (t.nav == 0) ExitTransition.None else
        slideOutHorizontally(tween(t.nav, easing = LinearEasing)) { if (edge == EDGE_RIGHT) -it else it }
    fun backEnter(t: Timing, edge: Int): EnterTransition = if (t.nav == 0) EnterTransition.None else
        slideInHorizontally(tween(t.nav, easing = LinearEasing)) { if (edge == EDGE_RIGHT) it / 4 else -it / 4 } +
            fadeIn(tween(t.nav, easing = LinearEasing), initialAlpha = 0.5f)
    /** 播放页侧滑返回、往下拖收起：往下落（它本来就是从下面升起来的）。和封面的共享元素动画一样长，页面才正好跟着手指走，不会比手指快 */
    fun sheetBackExit(t: Timing): ExitTransition = if (t.nav == 0) ExitTransition.None else
        slideOutVertically(tween(maxOf(t.nav, t.hero), easing = LinearEasing)) { it }
    /** 从右边缘滑的（BackEventCompat.EDGE_RIGHT） */
    private const val EDGE_RIGHT = 1

    // 播放页：从下面升起，收起时落下；下面的页面一直留着
    fun sheetEnter(t: Timing): EnterTransition = if (t.hero == 0) EnterTransition.None else
        slideInVertically(tween(t.hero, easing = decelerate)) { it / 2 } + fadeIn(tween(t.hero / 2))
    fun sheetExit(t: Timing): ExitTransition = if (t.hero == 0) ExitTransition.None else
        slideOutVertically(tween(t.hero * 2 / 3, easing = accelerate)) { it / 2 } + fadeOut(tween(t.hero * 2 / 3, easing = accelerate))

    // 浮层（视频控制栏、看图的顶栏）：显示快、隐藏稍慢
    fun overlayIn(t: Timing): EnterTransition = if (t.quick == 0) EnterTransition.None else fadeIn(tween(t.quick))
    fun overlayOut(t: Timing): ExitTransition = if (t.quick == 0) ExitTransition.None else fadeOut(tween(t.quick + 80))
}

/** 共享元素（播放条的封面飞到播放页）需要的两个作用域，由 NavHost 提供 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalShared = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalNavScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** 封面在页面之间平滑移动（同一个 [key] 的两处之间）；没有动画环境时什么也不做 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCover(key: Any?): Modifier {
    val shared = LocalShared.current ?: return this
    val scope = LocalNavScope.current ?: return this
    val t = LocalTiming.current
    if (key == null || t.hero == 0) return this
    with(shared) {
        return this@sharedCover.sharedElement(
            rememberSharedContentState("cover:$key"), scope,
            boundsTransform = { _, _ -> tween(t.hero, easing = Motion.decelerate) },
        )
    }
}

/** 按下时轻轻缩小（卡片、封面） */
@Composable
fun Modifier.pressScale(source: InteractionSource, pressed: Float = 0.97f): Modifier {
    val down by source.collectIsPressedAsState()
    val t = LocalTiming.current
    val s by animateFloatAsState(if (down && t.quick > 0) pressed else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "press")
    return graphicsLayer { scaleX = s; scaleY = s }
}

/**
 * 首页区块依次淡入上移。[enabled] 为 false（不是第一次显示）时直接显示。
 * 序号超过 8 的不再继续加延迟。
 */
@Composable
fun Modifier.staggerIn(index: Int, enabled: Boolean): Modifier {
    val t = LocalTiming.current
    val on = enabled && t.hero > 0
    val a = remember { Animatable(if (on) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (a.value < 1f) {
            delay((index.coerceAtMost(8) * t.stagger).toLong())
            a.animateTo(1f, tween(t.hero, easing = Motion.decelerate))
        }
    }
    val dy = with(LocalDensity.current) { 18.dp.toPx() }
    return graphicsLayer { alpha = a.value; translationY = (1f - a.value) * dy }
}
