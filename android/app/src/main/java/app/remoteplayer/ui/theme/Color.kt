package app.remoteplayer.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import app.remoteplayer.ui.Palette
import app.remoteplayer.ui.Seeds

/** 由种子色生成整套 Material 配色 */
fun schemeOf(seeds: Seeds, dark: Boolean): ColorScheme {
    val p = Palette(seeds, dark)
    fun c(v: Long) = Color(v)
    val bg = c(p.background)
    return if (dark) darkColorScheme(
        primary = c(p.primary), onPrimary = c(p.onPrimary),
        primaryContainer = c(p.primaryContainer), onPrimaryContainer = c(p.onPrimaryContainer),
        inversePrimary = c(Palette.mix(p.primary, 0xFF000000, 0.4)),
        secondary = c(p.secondary), onSecondary = bg,
        secondaryContainer = c(p.secondaryContainer), onSecondaryContainer = c(p.onSecondaryContainer),
        tertiary = c(p.tertiary), onTertiary = c(0xFF4A2800),
        tertiaryContainer = c(0xFF6A3C00), onTertiaryContainer = c(0xFFFFDCBE),
        background = bg, onBackground = c(p.onBackground),
        surface = bg, onSurface = c(p.onBackground),
        surfaceVariant = c(p.containerHighest), onSurfaceVariant = c(p.onSurfaceVariant),
        surfaceTint = c(p.primary),
        inverseSurface = c(p.onBackground), inverseOnSurface = bg,
        error = c(p.error), onError = c(0xFF690005),
        errorContainer = c(p.errorContainer), onErrorContainer = c(p.onErrorContainer),
        outline = c(p.outline), outlineVariant = c(p.outlineVariant),
        scrim = Color.Black,
        surfaceBright = c(p.bright), surfaceDim = bg,
        surfaceContainerLowest = c(p.containerLowest), surfaceContainerLow = c(p.containerLow),
        surfaceContainer = c(p.container), surfaceContainerHigh = c(p.containerHigh),
        surfaceContainerHighest = c(p.containerHighest),
    ) else lightColorScheme(
        primary = c(p.primary), onPrimary = c(p.onPrimary),
        primaryContainer = c(p.primaryContainer), onPrimaryContainer = c(p.onPrimaryContainer),
        inversePrimary = c(Palette.mix(p.primary, 0xFFFFFFFF, 0.5)),
        secondary = c(p.secondary), onSecondary = Color.White,
        secondaryContainer = c(p.secondaryContainer), onSecondaryContainer = c(p.onSecondaryContainer),
        tertiary = c(p.tertiary), onTertiary = Color.White,
        tertiaryContainer = c(0xFFFFDCBE), onTertiaryContainer = c(0xFF2C1600),
        background = bg, onBackground = c(p.onBackground),
        surface = bg, onSurface = c(p.onBackground),
        surfaceVariant = c(p.containerHighest), onSurfaceVariant = c(p.onSurfaceVariant),
        surfaceTint = c(p.primary),
        inverseSurface = c(p.onBackground), inverseOnSurface = bg,
        error = c(p.error), onError = Color.White,
        errorContainer = c(p.errorContainer), onErrorContainer = c(p.onErrorContainer),
        outline = c(p.outline), outlineVariant = c(p.outlineVariant),
        scrim = Color.Black,
        surfaceBright = c(p.containerLowest), surfaceDim = c(p.containerHighest),
        surfaceContainerLowest = c(p.containerLowest), surfaceContainerLow = c(p.containerLow),
        surfaceContainer = c(p.container), surfaceContainerHigh = c(p.containerHigh),
        surfaceContainerHighest = c(p.containerHighest),
    )
}
