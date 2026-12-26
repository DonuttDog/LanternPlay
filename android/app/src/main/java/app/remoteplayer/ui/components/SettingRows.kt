package app.remoteplayer.ui.components

import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import app.remoteplayer.ui.ThinSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.remoteplayer.ui.theme.Dimens

/** 设置行：统一图标、标题、说明、右侧控件 */
@Composable
fun SettingRow(
    icon: ImageVector?,
    title: String,
    summary: String? = null,
    titleColor: Color = Color.Unspecified,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title, color = titleColor) },
        supportingContent = summary?.let { { Text(it) } },
        leadingContent = icon?.let {
            { Icon(it, null, tint = if (titleColor != Color.Unspecified) titleColor else MaterialTheme.colorScheme.onSurfaceVariant) }
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
    )
}

/** 开关行：整行可点 */
@Composable
fun SwitchRow(icon: ImageVector?, title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(icon, title, summary, trailing = { Switch(checked, onChange) }) { onChange(!checked) }

/** 进入子菜单的行（右侧箭头） */
@Composable
fun NavRow(icon: ImageVector, title: String, summary: String?, onClick: () -> Unit) =
    SettingRow(icon, title, summary, trailing = {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }, onClick = onClick)

/** 滑块行：与带图标的行左对齐 */
@Composable
fun SliderRow(title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, indent: Boolean = true, onChange: (Float) -> Unit) {
    Column(Modifier.padding(start = if (indent) 56.dp else Dimens.lg, end = Dimens.lg, top = Dimens.sm)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ThinSlider(v, onChange, valueRange = range, steps = steps)
    }
}
