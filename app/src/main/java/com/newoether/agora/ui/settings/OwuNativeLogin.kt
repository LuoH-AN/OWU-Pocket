package com.newoether.agora.ui.settings

import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuNativeLogin(viewModel: ChatViewModel, address: String, dismiss: () -> Unit, connected: () -> Unit) {
    val bridge = viewModel.openWebUi
    val scope = rememberCoroutineScope()
    var register by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var challenge by remember { mutableStateOf<JsonObject?>(null) }
    var recoveryCodes by remember { mutableStateOf<List<String>>(emptyList()) }
    fun finish(result: JsonObject) {
        recoveryCodes = result.array("recovery_codes").map { it.jsonPrimitive.content }
        challenge = null
        if (recoveryCodes.isEmpty()) connected()
    }
    if (challenge != null) {
        OwuMfaChallenge(bridge.discovery(address, ""), challenge!!, dismiss = { challenge = null }, complete = { result ->
            bridge.finishNativeLogin(address, result); password = ""; confirmation = ""; finish(result)
        })
    } else if (recoveryCodes.isEmpty()) {
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { scroll.value == 0 },
            header = { OwuSheetHeader(stringResource(if (register) R.string.owu_sign_up else R.string.owu_sign_in), dismiss, !busy) },
            content = { Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp)
                .padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (register) OutlinedTextField(name, { name = it }, enabled = !busy, label = { Text(stringResource(R.string.owu_account_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(email, { email = it }, enabled = !busy, label = { Text(stringResource(R.string.owu_email)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, enabled = !busy, label = { Text(stringResource(R.string.owu_account_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (register) OutlinedTextField(confirmation, { confirmation = it }, enabled = !busy, label = { Text(stringResource(R.string.owu_confirm_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { OwuStatusCard(it, true) }
                Button(enabled = !busy && email.isNotBlank() && password.isNotBlank() && (!register || (name.isNotBlank() && password == confirmation)),
                    onClick = { busy = true; error = null; scope.launch {
                        try {
                            val result = bridge.nativeLogin(address, name.takeIf { register }, email, password)
                            when (result.string("next_step")) {
                                "pending" -> { password = ""; confirmation = ""; error = "账户正在等待管理员批准" }
                                "enroll", "verify", "recover" -> { password = ""; confirmation = ""; challenge = result }
                                "" -> { password = ""; confirmation = ""; finish(result) }
                                else -> error = "OpenWebUI 返回了未知的登录步骤"
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = failure.message }
                        finally { busy = false }
                    } }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (register) R.string.owu_sign_up else R.string.owu_sign_in)) }
                TextButton(enabled = !busy, onClick = { register = !register; error = null; password = ""; confirmation = "" }) {
                    Text(stringResource(if (register) R.string.owu_sign_in else R.string.owu_sign_up))
                }
            } })
    }
    if (recoveryCodes.isNotEmpty()) OwuRecoveryCodes(recoveryCodes) { recoveryCodes = emptyList(); connected() }
}

@Composable
internal fun OwuMfaChallenge(client: OwuApi, initial: JsonObject, dismiss: () -> Unit, complete: suspend (JsonObject) -> Unit) {
    val scope = rememberCoroutineScope()
    var challenge by remember(initial) { mutableStateOf(initial) }
    var setup by remember(initial) { mutableStateOf<JsonObject?>(null) }
    var code by remember(initial) { mutableStateOf("") }
    var recovery by remember(initial) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val step = challenge.string("next_step")
    val scroll = rememberScrollState()
    fun run(action: suspend () -> Unit) { if (!busy) { busy = true; error = null; scope.launch {
        try { action() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message } finally { busy = false }
    } } }
    fun loadSetup() = run { setup = client.json("api/v1/auths/mfa/enroll/start",
        jsonObject("challenge_token" to challenge.string("challenge_token").j())).jsonObject }
    LaunchedEffect(challenge) { if (step == "enroll") loadSetup() }
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { scroll.value == 0 },
        header = { OwuSheetHeader(stringResource(R.string.owu_mfa), dismiss, !busy) }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (step == "enroll") {
                    Text(stringResource(R.string.owu_mfa_setup_help))
                    setup?.let { value ->
                        val qr = value.string("qr_code")
                        val image = remember(qr) { runCatching { Base64.decode(qr.substringAfter(","), Base64.DEFAULT) }.getOrNull() }
                        if (image != null) AsyncImage(model = image, contentDescription = stringResource(R.string.owu_mfa), modifier = Modifier.size(200.dp))
                        val clipboard = LocalClipboardManager.current
                        OwuValueRow(stringResource(R.string.owu_mfa_manual_key), value.string("manual_key")) {
                            clipboard.setText(AnnotatedString(value.string("manual_key")))
                        }
                    }
                    if (setup == null && !busy) TextButton(onClick = ::loadSetup) { Text(stringResource(R.string.retry)) }
                }
                if (step == "verify") OwuToggleRow(stringResource(R.string.owu_mfa_use_recovery), recovery, !busy) { recovery = it; code = "" }
                OutlinedTextField(code, { code = it }, enabled = !busy, label = { Text(stringResource(
                    if (step == "recover") R.string.owu_mfa_reset_token else if (recovery) R.string.owu_mfa_recovery_code else R.string.owu_mfa_code)) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (step == "recover") Text(stringResource(R.string.owu_mfa_reset_help))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { OwuStatusCard(it, true) }
                Button(enabled = !busy && code.isNotBlank() && (step != "enroll" || setup != null), modifier = Modifier.fillMaxWidth(), onClick = { run {
                    val route = when (step) { "enroll" -> "enroll/confirm"; "recover" -> "recover"; else -> "verify" }
                    val form = if (step == "recover") jsonObject("challenge_token" to challenge.string("challenge_token").j(), "reset_token" to code.trim().j())
                        else jsonObject("challenge_token" to challenge.string("challenge_token").j(), "code" to code.trim().j(), "recovery" to JsonPrimitive(recovery))
                    val result = client.json("api/v1/auths/mfa/$route", form).jsonObject
                    code = ""
                    if (result.string("next_step").isNotBlank()) { setup = null; challenge = result } else complete(result)
                } }) { Text(stringResource(R.string.owu_mfa_confirm)) }
            }
        })
}

@Composable
internal fun OwuRecoveryCodes(codes: List<String>, close: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()
    AlertDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.owu_mfa_recovery_codes)) },
        text = { Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.owu_mfa_codes_help)); codes.forEach { Text(it) }
        } }, confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.owu_mfa_codes_saved)) } },
        dismissButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(codes.joinToString("\n"))) }) { Text(stringResource(R.string.copy)) } })
}
