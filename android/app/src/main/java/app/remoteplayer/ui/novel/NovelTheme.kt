package app.remoteplayer.ui.novel

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.remoteplayer.novel.Paper
import app.remoteplayer.ui.theme.LocalDark
import app.remoteplayer.ui.theme.schemeOf

val Paper.background get() = Color(seeds.bg)
val Paper.ink get() = Color(seeds.fg)
val Paper.faint get() = Color(faintInk)

/** 阅读页里的一切都用纸的颜色；圆角、字重、动画和 App 一样 */
@Composable
fun NovelTheme(paper: Paper, content: @Composable () -> Unit) {
    val scheme = remember(paper) { schemeOf(paper.seeds, paper.dark) }
    MaterialTheme(colorScheme = scheme, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
        CompositionLocalProvider(LocalDark provides paper.dark, content = content)
    }
}
