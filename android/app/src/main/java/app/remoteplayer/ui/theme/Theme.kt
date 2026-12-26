package app.remoteplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import app.remoteplayer.App
import app.remoteplayer.storage.ThemeMode
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.Timing

@Composable
fun isAppInDarkTheme(): Boolean {
    val mode by App.get().settings.themeMode.state.collectAsState()
    return when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
}

/** 当前是不是深色 */
val LocalDark = staticCompositionLocalOf { true }
/** 动画时长；「减少动画」或系统关了动画时全是 0 */
val LocalTiming = staticCompositionLocalOf { Timing.NORMAL }

/** 全局主题：颜色、圆角和字重都来自 [Style]，和电脑播放器一样。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RemotePlayerTheme(forceDark: Boolean = false, content: @Composable () -> Unit) {
    val settings = App.get().settings
    val dark = forceDark || isAppInDarkTheme()
    val reduce by settings.reduceMotion.state.collectAsState()
    val ctx = LocalContext.current
    // 系统「开发者选项 / 无障碍」里关掉了动画
    val systemOff = remember {
        runCatching { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val timing = if (reduce || systemOff) Timing.NONE else Timing.NORMAL
    MaterialExpressiveTheme(
        colorScheme = remember(dark) { schemeOf(Style.seeds(dark), dark) },
        motionScheme = MotionScheme.standard(), shapes = AppShapes, typography = AppTypography,
    ) {
        CompositionLocalProvider(LocalDark provides dark, LocalTiming provides timing, content = content)
    }
}
