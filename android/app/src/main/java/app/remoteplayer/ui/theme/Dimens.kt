package app.remoteplayer.ui.theme

import androidx.compose.ui.unit.dp

/** 间距、图标与媒体尺寸。界面代码只用这里的值。 */
object Dimens {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    val iconSm = 16.dp
    val iconMd = 20.dp
    val icon = 24.dp
    val iconLg = 40.dp

    /** 列表行左侧区域（图标/封面）宽度 */
    val leading = 56.dp
    val thumbWidth = 128.dp
    val coverSm = 56.dp
    val coverLg = 240.dp

    /** 大屏上内容区最大宽度 */
    val maxContentWidth = 840.dp
    /** 迷你播放条高度（含进度条），Snackbar 要避开它 */
    val miniPlayer = 66.dp
}
