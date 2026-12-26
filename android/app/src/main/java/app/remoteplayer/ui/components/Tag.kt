package app.remoteplayer.ui.components

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId

/**
 * 给发版测试（android/smoke）用的固定名字：测试按它找控件，文案和位置怎么改都不受影响。
 * 改界面时把它留在作用相同的控件上；对话框、菜单里也能用。
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tag(name: String): Modifier = semantics { testTagsAsResourceId = true; testTag = name }
