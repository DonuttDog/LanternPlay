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
import app.remoteplayer.i18n.*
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
fun UnlockDialog(app: AppState, title: String = tr(MR.strings.unlock_private_libraries), onDismiss: () -> Unit, onOk: () -> Unit) {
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
                PinField(pin, tr(MR.strings.pin), Modifier.focusRequester(autoFocus()), ::submit) { pin = it }
                Text(error ?: tr(MR.strings.n4_to_12_digits), color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(::submit, enabled = PinHasher.valid(pin) && !busy) { Text(tr(MR.strings.unlock)) } },
        dismissButton = { TextButton(onDismiss) { Text(tr(MR.strings.cancel)) } },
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
        onDismiss, title = { Text(tr(MR.strings.set_a_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(tr(MR.strings.unlocks_private_libraries_on_this_pc_4), color = MaterialTheme.colorScheme.onSurfaceVariant)
                PinField(a, tr(MR.strings.new_pin), Modifier.focusRequester(autoFocus()), { second.requestFocus() }) { a = it }
                PinField(b, tr(MR.strings.enter_it_again), Modifier.focusRequester(second), ::submit) { b = it }
                if (b.length >= a.length && b.isNotEmpty() && a != b) Text(tr(MR.strings.the_two_entries_dont_match), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(::submit, enabled = ok) { Text(tr(MR.strings.ok_2)) } },
        dismissButton = { TextButton(onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

/** 锁着的时候走到了私密库的页面 */
@Composable
fun LockedScreen(app: AppState) {
    Column(Modifier.fillMaxSize()) {
        TopBar(tr(MR.strings.private_libraries_2), onBack = app.nav::back)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Dimens.lg))
            Button({ app.requireUnlock {} }) { Text(tr(MR.strings.unlock)) }
        }
    }
}
