package app.remoteplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProduceStateScope
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState

/**
 * 按 [keys] 取一样东西。和 produceState 不同：[keys] 一变马上回到 [initial]，不留着上一样的结果。
 * 图片都要用它：卡片换成另一个库、另一个视频时，produceState 会让旧画面挂在新名字下面，私密库的画面也会这样漏出来。
 */
@Suppress("ProduceStateDoesNotAssignValue") // 赋值在 [load] 里
@Composable
fun <T> freshState(initial: T, vararg keys: Any?, load: suspend ProduceStateScope<T>.() -> Unit): State<T> =
    keys.asList().let { k -> key(k) { produceState(initial, k, load) } }
