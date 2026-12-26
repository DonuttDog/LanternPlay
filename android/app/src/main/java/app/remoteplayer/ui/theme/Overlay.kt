package app.remoteplayer.ui.theme

import androidx.compose.ui.graphics.Color
import app.remoteplayer.ui.Style

/** 视频浮层专用颜色：叠在画面上，始终是白字 + 黑色半透明底，与浅/深色主题无关。 */
object Overlay {
    val content = Color.White
    val contentDim = Color.White.copy(alpha = 0.72f)
    val contentFaint = Color.White.copy(alpha = 0.3f)
    /** 胶囊、按钮底：轻 / 中 / 重 */
    val scrimLight = Color.Black.copy(alpha = 0.35f)
    val scrimMedium = Color.Black.copy(alpha = 0.6f)
    val scrimStrong = Color.Black.copy(alpha = 0.8f)
    /** 控制栏出来时整个画面压暗的程度 */
    val scrimPicture = Color.Black.copy(alpha = 0.3f)
    /** 贴边面板的底：几乎不透，画面再亮字也看得清 */
    val panel = Color(Style.dark.card).copy(alpha = 0.96f)
    /** 浮层上的强调色（按钮文字、进度条）：深色主题的强调色，在黑底上对比度足够 */
    val accent = Color(Style.dark.accent)
    val onAccent = Color(Style.dark.onAccent)
    val chip = Color.White.copy(alpha = 0.15f)
}
