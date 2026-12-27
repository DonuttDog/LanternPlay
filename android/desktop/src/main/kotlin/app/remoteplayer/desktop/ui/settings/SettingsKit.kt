package app.remoteplayer.desktop.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.ui.components.PickItem
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.Style

/*
 * 设置页的积木，参照 Windows 11 设置和 WinUI 的 SettingsCard / SettingsExpander：
 * 相关的设置放在一个小标题下面；每项一张卡片，左边图标、标题和一句说明，右边是开关或按钮；
 * 点进去还有内容的卡片右边有箭头；不常用的收在可以展开的卡片里。
 */

private val CardShape = RoundedCornerShape(Style.CARD.dp)

/** 一组设置：小标题 + 一列卡片（卡片之间留一道细缝） */
@Composable
fun SettingsGroup(title: String?, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) Text(
        title, Modifier.padding(top = Dimens.xl, bottom = if (note == null) Dimens.sm else 2.dp),
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
    )
    if (note != null) Text(
        note, Modifier.padding(bottom = Dimens.sm),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
}

/**
 * 一项设置。[onClick] 不为空时整张卡片可以点（右边显示箭头，除非 [trailing] 自己放了东西）。
 * [danger] 用红色标题，用于删除、移除之类。
 */
@Composable
fun SettingsCard(
    icon: ImageVector?,
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val base = MaterialTheme.colorScheme.surfaceContainer
    val bg = if (onClick != null && enabled && hovered) MaterialTheme.colorScheme.surfaceContainerHigh else base
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).clip(CardShape).background(bg)
            .hoverable(src)
            .then(if (onClick != null && enabled) Modifier.clickable(src, androidx.compose.material3.ripple(), onClick = onClick) else Modifier)
            .padding(horizontal = Dimens.lg, vertical = Dimens.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val alpha = if (enabled) 1f else 0.45f
        if (icon != null) {
            Icon(icon, null, Modifier.size(22.dp), tint = (if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = alpha))
            Spacer(Modifier.width(Dimens.lg))
        }
        Column(Modifier.weight(1f).padding(end = Dimens.lg)) {
            Text(title, color = (if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface).copy(alpha = alpha), style = MaterialTheme.typography.bodyLarge)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
        if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) { trailing() }
        else if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** 开关卡片：点卡片任何地方都能切换 */
@Composable
fun SwitchCard(icon: ImageVector?, title: String, description: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    SettingsCard(icon, title, description, enabled = enabled, onClick = { onChange(!checked) }) {
        Switch(checked, onChange, enabled = enabled)
    }

/** 下拉选择：按钮上显示当前选项 */
@Composable
fun <T> ChoiceButton(options: List<T>, selected: T, label: (T) -> String, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        QuietButton({ open = true }, enabled = enabled) {
            Text(label(selected)); Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { o ->
                PickItem(label(o), o == selected) { open = false; onSelect(o) }
            }
        }
    }
}

/** 可以展开的卡片：标题行 + 展开后的几行（每行用 [ExpanderRow]） */
@Composable
fun SettingsExpander(
    icon: ImageVector?,
    title: String,
    description: String?,
    initiallyOpen: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    Column(Modifier.fillMaxWidth().clip(CardShape).animateContentSize()) {
        SettingsCard(icon, title, description, onClick = { open = !open }) {
            trailing?.invoke(this)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) tr(MR.strings.collapse) else tr(MR.strings.show), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) Column(Modifier.fillMaxWidth().padding(top = 1.dp), verticalArrangement = Arrangement.spacedBy(1.dp), content = content)
    }
}

/** 展开卡片里的一行：比卡片缩进，没有图标 */
@Composable
fun ExpanderRow(title: String, description: String? = null, trailing: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .padding(start = 54.dp, end = Dimens.lg, top = Dimens.sm, bottom = Dimens.sm),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = Dimens.lg)) {
        Text(title)
        if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) { trailing() }
}

/** 左边导航的一项：选中时有浅底色和一小条强调色 */
@Composable
fun NavItem(icon: ImageVector, title: String, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val on = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(MaterialTheme.shapes.small)
            .background(when { selected -> on.copy(alpha = 0.09f); hovered -> on.copy(alpha = 0.05f); else -> Color.Transparent })
            .hoverable(src).clickable(src, androidx.compose.material3.ripple(), onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).size(3.dp, 18.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent))
        Spacer(Modifier.width(Dimens.md))
        Icon(icon, null, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(Dimens.md))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (badge != null) Text(badge, Modifier.padding(end = Dimens.md), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
