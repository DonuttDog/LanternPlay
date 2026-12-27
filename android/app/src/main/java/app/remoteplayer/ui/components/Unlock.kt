package app.remoteplayer.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.remoteplayer.App
import app.remoteplayer.data.PinHasher
import app.remoteplayer.data.PinResult
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 系统指纹/面容（Android 9+ 自带的 BiometricPrompt，不需要额外依赖）是否可用 */
fun biometricAvailable(ctx: Context): Boolean = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
        ctx.getSystemService(BiometricManager::class.java)?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    Build.VERSION.SDK_INT == Build.VERSION_CODES.Q ->
        @Suppress("DEPRECATION") (ctx.getSystemService(BiometricManager::class.java)?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS)
    Build.VERSION.SDK_INT == Build.VERSION_CODES.P -> ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
    else -> false
}

/** 弹出系统指纹框；返回取消句柄 */
fun promptBiometric(ctx: Context, title: String, onOk: () -> Unit, onFallback: () -> Unit): CancellationSignal? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    val exec = ctx.mainExecutor
    val b = BiometricPrompt.Builder(ctx).setTitle(title).setNegativeButton(tr(MR.strings.use_pin), exec) { _, _ -> onFallback() }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
    val cancel = CancellationSignal()
    runCatching {
        b.build().authenticate(cancel, exec, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onOk()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onFallback()
        })
    }.onFailure { onFallback(); return null }
    return cancel
}

/** 解锁私密媒体库：先试指纹，不行就输密码 */
@Composable
fun UnlockDialog(onUnlocked: () -> Unit, onDismiss: () -> Unit, title: String = tr(MR.strings.unlock_private_libraries)) {
    val ctx = LocalContext.current
    val privacy = App.get().privacy
    val bio by privacy.biometric.collectAsState()
    val canBio = remember { bio && biometricAvailable(ctx) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var bioRound by remember { mutableStateOf(if (canBio) 1 else 0) }
    val focus = remember { FocusRequester() }

    fun done() { privacy.unlock(); onUnlocked() }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }

    DisposableEffect(bioRound) {
        val c = if (bioRound > 0) promptBiometric(ctx, title, onOk = { done() }, onFallback = { runCatching { focus.requestFocus() } }) else null
        onDispose { c?.cancel() }
    }
    LaunchedEffect(Unit) { if (!canBio) runCatching { focus.requestFocus() } }

    // 校验要算十几万次 PBKDF2，放到后台线程，不卡界面
    fun submit() {
        if (checking) return
        checking = true
        val p = pin
        scope.launch {
            val r = withContext(Dispatchers.Default) { privacy.verify(p) }
            checking = false
            when (r) {
                PinResult.Ok -> done()
                is PinResult.Wrong -> { pin = ""; error = if (r.triesLeft > 0) trn(MR.plurals.wrong_pin_tries_left, r.triesLeft, r.triesLeft) else tr(MR.strings.wrong_pin) }
                is PinResult.Wait -> { pin = ""; error = trn(MR.plurals.too_many_wrong_tries_try_again_in, r.seconds, r.seconds) }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, null) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                OutlinedTextField(
                    pin, { v -> pin = v.filter { it.isDigit() }.take(12); error = null },
                    Modifier.focusRequester(focus).tag("pin-enter"),
                    label = { Text(tr(MR.strings.pin)) }, singleLine = true, isError = error != null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (pin.length >= 4) submit() }),
                    supportingText = error?.let { { Text(it) } },
                    trailingIcon = if (canBio) { { androidx.compose.material3.IconButton(onClick = { bioRound++ }) { Icon(Icons.Rounded.Fingerprint, tr(MR.strings.fingerprint)) } } } else null,
                )
            }
        },
        confirmButton = { TextButton(modifier = Modifier.tag("pin-go"), enabled = pin.length >= 4 && !checking, onClick = { submit() }) { Text(tr(MR.strings.unlock)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

/** 设置或修改密码；已有密码时要先输入旧密码，开了指纹的也可以用指纹代替（忘了密码时） */
@Composable
fun SetPinDialog(onDone: () -> Unit, onDismiss: () -> Unit) {
    val privacy = App.get().privacy
    val hasPin = privateNow().hasPin
    var old by remember { mutableStateOf("") }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun field(v: String) = v.filter { it.isDigit() }.take(12)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val bio by privacy.biometric.collectAsState()
    val canBio = remember(bio) { bio && biometricAvailable(ctx) }
    /** 已经用指纹确认是本人，不用输旧密码 */
    var byFinger by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(0) }
    DisposableEffect(asking) {
        val c = if (asking > 0) promptBiometric(ctx, tr(MR.strings.reset_the_private_pin_with_your), onOk = { byFinger = true; error = null }, onFallback = {}) else null
        onDispose { c?.cancel() }
    }
    val needOld = hasPin && !byFinger

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, null) },
        title = { Text(if (hasPin) tr(MR.strings.change_pin) else tr(MR.strings.set_a_private_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                if (!hasPin) Text(tr(MR.strings.youll_need_this_pin_4_12_digits_to_open), style = MaterialTheme.typography.bodySmall)
                val opts = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                if (needOld) OutlinedTextField(old, { old = field(it); error = null }, label = { Text(tr(MR.strings.old_pin)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
                if (needOld && canBio) TextButton({ asking++ }) { Icon(Icons.Rounded.Fingerprint, null); Text("  " + tr(MR.strings.forgot_it_use_your_fingerprint)) }
                if (hasPin && byFinger) Text(tr(MR.strings.confirmed_with_your_fingerprint_set_a), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(a, { a = field(it); error = null }, Modifier.tag("pin-new"), label = { Text(tr(MR.strings.new_pin)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
                OutlinedTextField(b, { b = field(it); error = null }, Modifier.tag("pin-again"), label = { Text(tr(MR.strings.enter_it_again)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts, isError = error != null, supportingText = error?.let { { Text(it) } })
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.tag("pin-save"), enabled = PinHasher.valid(a) && b.isNotEmpty() && (!needOld || old.isNotEmpty()) && !busy, onClick = {
                if (a != b) { error = tr(MR.strings.the_two_entries_dont_match); return@TextButton }
                busy = true
                scope.launch {
                    // 校验旧密码、算新密码的哈希都很慢，放到后台线程
                    val r = if (needOld) withContext(Dispatchers.Default) { privacy.verify(old) } else PinResult.Ok
                    when (r) {
                        PinResult.Ok -> { withContext(Dispatchers.Default) { privacy.setPin(a) }; privacy.unlock(); onDone() }
                        is PinResult.Wrong -> error = tr(MR.strings.the_old_pin_is_wrong)
                        is PinResult.Wait -> error = trn(MR.plurals.too_many_wrong_tries_try_again_in, r.seconds, r.seconds)
                    }
                    busy = false
                }
            }) { Text(tr(MR.strings.ok_2)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

/** 现在的私密情况，变了界面会跟着重画。是不是私密、要不要藏、露不露名字，都问它 */
@Composable
fun privateNow(): PrivateState = App.get().privacy.state.collectAsState().value

/** 现在屏幕上有几处私密内容；大于 0 时窗口防截屏、最近任务里不显示画面（见 MainActivity） */
object PrivateOnScreen {
    var count by mutableIntStateOf(0)
        private set
    internal fun add(n: Int) { count += n }
}

/** 放在显示私密内容的地方：它在界面上期间（含退场动画）整个窗口防截屏。只解锁了、没显示私密内容时不算 */
@Composable
fun ShieldScreen() = DisposableEffect(Unit) {
    PrivateOnScreen.add(1)
    onDispose { PrivateOnScreen.add(-1) }
}

/** 私密页的守卫：一锁上就整个拿掉并退回首页，不像 [PrivateGate] 那样停在原处要密码（那样等于告诉别人这里有东西） */
@Composable
fun PrivateOnly(onLocked: () -> Unit, content: @Composable () -> Unit) {
    val unlocked = privateNow().unlocked
    LaunchedEffect(unlocked) { if (!unlocked) onLocked() }
    if (unlocked) { ShieldScreen(); content() } else Box(Modifier.fillMaxSize())
}

/**
 * 私密库的页面守卫：锁着时先要求解锁，取消就退回去。
 * 锁上时页面整个拿掉（不留在界面里），但先存下它的 rememberSaveable 状态（看到第几张、滚到哪、搜索词），解锁后接着用。
 */
@Composable
fun PrivateGate(root: Root?, onCancel: () -> Unit, content: @Composable () -> Unit) {
    val priv = privateNow()
    val private = root != null && priv.isPrivateLibrary(root.key)
    val saved = rememberSaveableStateHolder()
    if (private && priv.unlocked) ShieldScreen()
    if (!private || priv.unlocked) { saved.SaveableStateProvider("content") { content() }; return }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    UnlockDialog(onUnlocked = {}, onDismiss = onCancel)
}
