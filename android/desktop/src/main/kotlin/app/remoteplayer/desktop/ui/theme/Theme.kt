package app.remoteplayer.desktop.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.Counted
import app.remoteplayer.data.MediaType
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.Palette
import app.remoteplayer.ui.Seeds
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.Timing
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.VideoLibrary
import dev.icerock.moko.resources.StringResource

/** 当前深浅、动画时长（颜色和圆角在 core 的 [Style] 里，和手机共用） */
val LocalDark = staticCompositionLocalOf { true }
val LocalTiming = staticCompositionLocalOf { Timing.NORMAL }

/** 主题设置：深色 / 浅色 / 跟随 Windows */
enum class ThemeChoice(private val titleText: StringResource) {
    DARK(MR.strings.dark), LIGHT(MR.strings.light), SYSTEM(MR.strings.same_as_windows);

    val title get() = tr(titleText)
}

fun schemeOf(seeds: Seeds, dark: Boolean): ColorScheme {
    val p = Palette(seeds, dark)
    fun c(v: Long) = Color(v)
    val bg = c(p.background)
    val common = { s: ColorScheme ->
        s.copy(
            primary = c(p.primary), onPrimary = c(p.onPrimary),
            primaryContainer = c(p.primaryContainer), onPrimaryContainer = c(p.onPrimaryContainer),
            secondary = c(p.secondary), secondaryContainer = c(p.secondaryContainer), onSecondaryContainer = c(p.onSecondaryContainer),
            tertiary = c(p.tertiary),
            background = bg, onBackground = c(p.onBackground), surface = bg, onSurface = c(p.onBackground),
            surfaceVariant = c(p.containerHighest), onSurfaceVariant = c(p.onSurfaceVariant), surfaceTint = c(p.primary),
            inverseSurface = c(p.onBackground), inverseOnSurface = bg,
            error = c(p.error), errorContainer = c(p.errorContainer), onErrorContainer = c(p.onErrorContainer),
            outline = c(p.outline), outlineVariant = c(p.outlineVariant),
            surfaceBright = c(p.bright), surfaceDim = bg,
            surfaceContainerLowest = c(p.containerLowest), surfaceContainerLow = c(p.containerLow),
            surfaceContainer = c(p.container), surfaceContainerHigh = c(p.containerHigh), surfaceContainerHighest = c(p.containerHighest),
        )
    }
    return common(if (dark) darkColorScheme() else lightColorScheme())
}

/** 字重只有三档：页标题 700、小标题 600、正文 400 */
private val DeskTypography = Typography().let { b ->
    b.copy(
        headlineMedium = b.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = b.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = b.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = b.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = b.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val DeskShapes = Shapes(
    RoundedCornerShape((Style.SMALL / 2).dp), RoundedCornerShape(Style.SMALL.dp), RoundedCornerShape(Style.COVER.dp), RoundedCornerShape(Style.CARD.dp), RoundedCornerShape(Style.SHEET.dp),
)

@Composable
fun RpTheme(dark: Boolean = true, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val scheme = remember(dark) { schemeOf(Style.seeds(dark), dark) }
    MaterialTheme(colorScheme = scheme, shapes = DeskShapes, typography = DeskTypography) {
        // 右键菜单默认是白底，换成和界面一致的颜色
        CompositionLocalProvider(
            androidx.compose.foundation.LocalContextMenuRepresentation provides androidx.compose.foundation.DefaultContextMenuRepresentation(
                backgroundColor = scheme.surfaceContainerHigh, textColor = scheme.onSurface, itemHoverColor = scheme.onSurface.copy(alpha = 0.1f),
            ),
            LocalDark provides dark, LocalTiming provides if (reduceMotion) Timing.NONE else Timing.NORMAL,
            content = content,
        )
    }
}

/** 动画：和手机同一套分档（常用操作求快，换场时刻求好看） */
object Motion {
    val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val accelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun forward(t: Timing): Pair<EnterTransition, ExitTransition> = if (t.nav == 0) EnterTransition.None to ExitTransition.None else
        (slideInHorizontally(tween(t.nav, easing = decelerate)) { it / 14 } + fadeIn(tween(t.nav, easing = decelerate))) to
            (slideOutHorizontally(tween(t.nav, easing = decelerate)) { -it / 24 } + fadeOut(tween(t.nav)))
    fun back(t: Timing): Pair<EnterTransition, ExitTransition> = if (t.nav == 0) EnterTransition.None to ExitTransition.None else
        (slideInHorizontally(tween(t.nav, easing = decelerate)) { -it / 24 } + fadeIn(tween(t.nav))) to
            (slideOutHorizontally(tween(t.nav, easing = decelerate)) { it / 14 } + fadeOut(tween(t.nav, easing = decelerate)))
}

/** 鼠标移上去稍微放大、按下稍微缩小（卡片） */
@Composable
fun Modifier.hoverScale(source: InteractionSource): Modifier {
    val hover by source.collectIsHoveredAsState()
    val down by source.collectIsPressedAsState()
    val t = LocalTiming.current
    val target = when { t.quick == 0 -> 1f; down -> 0.98f; hover -> 1.015f; else -> 1f }
    val s by animateFloatAsState(target, spring(stiffness = Spring.StiffnessMedium), label = "hover")
    return graphicsLayer { scaleX = s; scaleY = s }
}


fun iconOf(c: Counted) = with(androidx.compose.material.icons.Icons.Rounded) {
    when (c.kind) { MediaType.AUDIO -> LibraryMusic; MediaType.IMAGE -> PhotoLibrary; MediaType.VIDEO -> VideoLibrary; MediaType.BOOK -> androidx.compose.material.icons.Icons.AutoMirrored.Rounded.MenuBook; null -> PermMedia }
}

object Dimens {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}
