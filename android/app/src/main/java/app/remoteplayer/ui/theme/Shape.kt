package app.remoteplayer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import app.remoteplayer.ui.Style

/** 圆角四档：小件 / 封面 / 卡片 / 底部面板和对话框，另加胶囊 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape((Style.SMALL / 2).dp),
    small = RoundedCornerShape(Style.SMALL.dp),
    medium = RoundedCornerShape(Style.COVER.dp),
    large = RoundedCornerShape(Style.CARD.dp),
    extraLarge = RoundedCornerShape(Style.SHEET.dp),
)

val Pill = RoundedCornerShape(percent = 50)
