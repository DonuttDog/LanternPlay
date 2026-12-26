package app.remoteplayer.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.remoteplayer.App
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.delay
import app.remoteplayer.util.AppMessages

/** 接播放器的提示、到时间收起来（带按钮的由 [AppMessages.show] 收）：整个 App 只要一处 */
@Composable
fun AppMessageTimer() {
    LaunchedEffect(Unit) { App.get().playback.messages.collect { AppMessages.show(it) } }
    val now = AppMessages.current
    LaunchedEffect(now) {
        if (now == null || now.action != null) return@LaunchedEffect
        delay(if (AppMessages.immersive) 1800 else 4000)
        AppMessages.dismiss(now)
    }
}

@Composable
fun AppSnackbarHost(modifier: Modifier = Modifier) {
    if (AppMessages.immersive) return
    NoticeBar(modifier)
}

/** 现在这条提示 */
@Composable
fun NoticeBar(modifier: Modifier = Modifier) {
    AnimatedContent(AppMessages.current, modifier, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "notice") { n ->
        if (n == null) Spacer(Modifier) else Snackbar(
            // 不能加 fillMaxWidth：按钮会被撑到一样宽，叠在文字上。Snackbar 自己会占满（最宽 600dp）
            Modifier.padding(Dimens.md).semantics { liveRegion = LiveRegionMode.Polite },
            action = n.action?.let { a ->
                { TextButton({ AppMessages.act(n) }, Modifier.tag("notice-action"), colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionContentColor)) { Text(a) } }
            },
        ) { Text(n.text) }
    }
}
