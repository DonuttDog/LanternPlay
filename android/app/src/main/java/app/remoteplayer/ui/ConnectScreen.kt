package app.remoteplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Errors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.net.Discovery
import app.remoteplayer.data.FoundServer
import app.remoteplayer.ui.components.BrandMark
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.components.tag
import kotlinx.coroutines.launch

@Composable
fun ConnectScreen(onPaired: () -> Unit, onLocalOnly: () -> Unit = {}) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<FoundServer>>(emptyList()) }
    var manual by remember { mutableStateOf(app.settings.serverUrl.value) }
    var target by remember { mutableStateOf<FoundServer?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }

    fun scan() {
        scope.launch { scanning = true; found = Discovery.scan(ctx); scanning = false }
    }
    LaunchedEffect(Unit) { scan() }

    Scaffold { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(Dimens.xl),
                verticalArrangement = Arrangement.spacedBy(Dimens.lg),
            ) {
                BrandMark(56.dp)
                Column {
                    Text(tr(MR.strings.connect_to_your_pc), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        tr(MR.strings.connect_your_phone_and_pc_to_the_same),
                        Modifier.padding(top = Dimens.sm), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.fillMaxWidth().padding(top = Dimens.sm).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)) {
                    found.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { target = s; error = null }.padding(Dimens.lg), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Computer, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column(Modifier.padding(start = Dimens.lg).weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium)
                                Text(s.url.substringAfter("://"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = Dimens.lg, end = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
                        if (scanning) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, strokeWidth = 2.dp)
                        Text(
                            when { scanning -> tr(MR.strings.looking_for_your_pc); found.isEmpty() -> tr(MR.strings.no_pc_found_check_that_app_is_running); else -> tr(MR.strings.not_this_one) },
                            Modifier.padding(start = if (scanning) Dimens.md else 0.dp).padding(vertical = Dimens.md).weight(1f),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!scanning) TextButton(onClick = { scan() }) { Text(tr(MR.strings.search_again), color = MaterialTheme.colorScheme.onSurface) }
                    }
                }
                OutlinedTextField(
                    manual, { manual = it }, Modifier.fillMaxWidth().tag("connect-address"), singleLine = true,
                    label = { Text(tr(MR.strings.pc_address)) },
                    placeholder = { Text(tr(MR.strings.for_example_192_168_1_5)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = error != null, supportingText = { Text(error ?: tr(MR.strings.youll_find_it_in_the_menu_of_the_app)) },
                )
                Button(
                    enabled = !connecting && manual.isNotBlank(),
                    onClick = {
                        var u = manual.trim().trimEnd('/')
                        if (!u.startsWith("http")) u = "http://$u"
                        if (!u.substringAfter("://").contains(":")) u += ":8686"
                        scope.launch {
                            error = null; connecting = true
                            try {
                                val info = app.api.info(u)
                                target = FoundServer(info.name, u)
                            } catch (e: Exception) {
                                error = Errors.friendly(e, tr(MR.strings.connection_failed_2))
                            }
                            connecting = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().tag("connect-go"),
                ) { Text(if (connecting) tr(MR.strings.connecting_2) else tr(MR.strings.connect)) }
                TextButton(
                    onClick = { app.settings.localOnly.set(true); onLocalOnly() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr(MR.strings.skip_for_now_and_use_folders_on_this), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }

    target?.let { s ->
        PairDialog(s, onDismiss = { target = null }, onPaired = { token ->
            app.settings.serverUrl.set(s.url)
            app.settings.serverName.set(s.name)
            app.settings.token.set(token)
            app.api.connection.invalidate()
            app.playback.reload()
            target = null
            onPaired()
        })
    }
}

@Composable
private fun PairDialog(server: FoundServer, onDismiss: () -> Unit, onPaired: (String) -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Computer, null) },
        title = { Text(tr(MR.strings.enter_the_pairing_code)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(tr(MR.strings.the_code_is_in_the_menu_of_the_tray, server.name))
                OutlinedTextField(
                    code, { if (it.length <= 6) code = it.filter(Char::isDigit) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).tag("pair-code"),
                    label = { Text(tr(MR.strings.n6_digits)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null, supportingText = error?.let { { Text(it) } },
                )
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.tag("pair-go"), enabled = code.length == 6 && !busy, onClick = {
                scope.launch {
                    busy = true; error = null
                    try { onPaired(app.api.pair(server.url, code)) } catch (e: Exception) { error = Errors.friendly(e, tr(MR.strings.pairing_failed_check_the_code)) }
                    busy = false
                }
            }) { Text(tr(MR.strings.pair)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}
