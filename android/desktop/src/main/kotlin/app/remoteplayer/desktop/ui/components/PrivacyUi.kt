package app.remoteplayer.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.PinHasher
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun PinField(value: String, label: String, modifier: Modifier = Modifier, onEnter: () -> Unit, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.filter(Char::isDigit).take(12)) },
    modifier.onPreviewKeyEvent { if ((it.key == Key.Enter || it.key == Key.NumPadEnter) && it.type == KeyEventType.KeyDown) { onEnter(); true } else false },
    singleLine = true, label = { Text(label) }, visualTransformation = PasswordVisualTransformation(),
)

/** 输入密码解锁 */
@Composable
fun UnlockDialog(app: AppState, title: String = "解锁私密媒体库", onDismiss: () -> Unit, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit() {
        if (busy || !PinHasher.valid(pin)) return
        busy = true
        scope.launch {
            val e = withContext(Dispatchers.Default) { app.privacy.unlock(pin) }
            busy = false; pin = ""; error = e
            if (e == null) { onDismiss(); onOk() }
        }
    }
    AppDialog(
        onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                PinField(pin, "密码", Modifier.focusRequester(autoFocus()), ::submit) { pin = it }
                Text(error ?: "4 到 12 位数字", color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(::submit, enabled = PinHasher.valid(pin) && !busy) { Text("解锁") } },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}

/** 设置新密码 */
@Composable
fun SetPinDialog(app: AppState, onDismiss: () -> Unit, onOk: () -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val second = remember { androidx.compose.ui.focus.FocusRequester() }
    val ok = PinHasher.valid(a) && a == b
    fun submit() { if (ok) { app.privacy.setPin(a); onDismiss(); onOk() } }
    AppDialog(
        onDismiss, title = { Text("设置密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text("用来解锁这台电脑上的私密媒体库，4 到 12 位数字。和手机上的密码互不相干。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                PinField(a, "新密码", Modifier.focusRequester(autoFocus()), { second.requestFocus() }) { a = it }
                PinField(b, "再输一次", Modifier.focusRequester(second), ::submit) { b = it }
                if (b.length >= a.length && b.isNotEmpty() && a != b) Text("两次输入的不一样", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(::submit, enabled = ok) { Text("确定") } },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}

/** 锁着的时候走到了私密库的页面 */
@Composable
fun LockedScreen(app: AppState) {
    Column(Modifier.fillMaxSize()) {
        TopBar("私密媒体库", onBack = app.nav::back)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Dimens.lg))
            Button({ app.requireUnlock {} }) { Text("解锁") }
        }
    }
}
