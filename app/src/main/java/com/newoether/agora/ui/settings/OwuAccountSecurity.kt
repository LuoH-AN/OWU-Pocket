package com.newoether.agora.ui.settings

import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuAccountSecurity(viewModel: ChatViewModel, dismiss: () -> Unit) {
    val bridge = viewModel.openWebUi
    val initialClient = remember { bridge.api }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()
    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sessions by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var mfa by remember { mutableStateOf<JsonObject?>(null) }
    var keyHint by remember { mutableStateOf("") }
    var newKey by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var revokeSession by remember { mutableStateOf<JsonObject?>(null) }
    var code by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf(false) }
    var challenge by remember { mutableStateOf<JsonObject?>(null) }
    var codes by remember { mutableStateOf<List<String>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    val currentId = remember(initialClient) { runCatching {
        wireJson.parseToJsonElement(Base64.decode(initialClient!!.token.split('.')[1], Base64.URL_SAFE or Base64.NO_WRAP).toString(Charsets.UTF_8)).jsonObject.string("sid")
    }.getOrDefault("") }
    fun run(action: suspend () -> Unit) { if (!busy) { busy = true; error = null; scope.launch {
        try { check(initialClient === bridge.api) { "OpenWebUI 连接已切换，请重新打开安全设置" }; action() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message } finally { busy = false }
    } } }
    fun refresh() = run {
        ready = false
        when (tab) {
            0 -> sessions = bridge.accountRequest("sessions").jsonArray.map { it.jsonObject }
            1 -> { keyHint = bridge.accountRequest("api_key").jsonObject.string("api_key"); newKey = "" }
            2 -> mfa = bridge.accountRequest("mfa/status").jsonObject
        }
        ready = true
    }
    LaunchedEffect(tab) { refresh() }
    SmoothBottomSheet(onDismissRequest = { if (!busy && codes.isEmpty()) dismiss() }, contentAtTop = { scroll.value == 0 },
        header = {
            OwuSheetHeader(stringResource(R.string.owu_account_security), dismiss, !busy && codes.isEmpty()) {
                IconButton(enabled = !busy && bridge.api != null, onClick = ::refresh) { Icon(Icons.Rounded.Refresh, stringResource(R.string.retry)) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.owu_sessions, R.string.owu_api_key, R.string.owu_mfa).forEachIndexed { index, title ->
                    FilterChip(selected = tab == index, onClick = { tab = index }, enabled = !busy, label = { Text(stringResource(title)) })
                }
            }
        }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { OwuStatusCard(it, true, if (!busy) ::refresh else null) }
                if (ready) when (tab) {
                    0 -> {
                        if (sessions.isEmpty()) OwuStatusCard(stringResource(R.string.owu_no_sessions))
                        sessions.forEach { session ->
                            val current = session.string("id") == currentId
                            OwuFormSection(session.string("name")) {
                                if (current) Text(stringResource(R.string.owu_current_session), color = MaterialTheme.colorScheme.primary)
                                listOf("created_at" to R.string.owu_session_created, "updated_at" to R.string.owu_session_used, "expires_at" to R.string.owu_session_expiry).forEach { (key, title) ->
                                    val timestamp = (session[key] as? JsonPrimitive)?.longOrNull ?: 0
                                    Text(stringResource(title) + ": " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(timestamp * 1000)))
                                }
                                TextButton(enabled = !busy, onClick = { revokeSession = session }) { Text(stringResource(R.string.owu_revoke)) }
                            }
                        }
                    }
                    1 -> {
                        OwuFormSection(stringResource(R.string.owu_api_key)) {
                            Text(newKey.ifBlank { keyHint.ifBlank { stringResource(R.string.owu_no_api_key) } })
                            if (newKey.isNotBlank()) TextButton(onClick = { clipboard.setText(AnnotatedString(newKey)) }) { Text(stringResource(R.string.copy)) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(enabled = !busy, onClick = { confirm = "generate" }) { Text(stringResource(R.string.owu_generate_api_key)) }
                                TextButton(enabled = !busy && (keyHint.isNotBlank() || newKey.isNotBlank()), onClick = { confirm = "delete" }) { Text(stringResource(R.string.owu_revoke)) }
                            }
                        }
                    }
                    2 -> mfa?.let { status ->
                        OwuFormSection(stringResource(R.string.owu_mfa)) {
                            Text(stringResource(if (status.flag("enabled")) R.string.owu_mfa_enabled else R.string.owu_mfa_disabled))
                            if (status.flag("required")) Text(stringResource(R.string.owu_mfa_required))
                            Text(stringResource(R.string.owu_mfa_remaining, (status["recovery_codes_remaining"] as? JsonPrimitive)?.intOrNull ?: 0))
                            if (status.flag("enabled")) {
                                OwuValueRow(stringResource(R.string.owu_mfa_replace), "") { code = ""; recovery = false; confirm = "replace" }
                                OwuValueRow(stringResource(R.string.owu_mfa_regenerate), "") { code = ""; recovery = false; confirm = "codes" }
                            } else Text(stringResource(R.string.owu_mfa_login_setup))
                        }
                    }
                }
            }
        })
    revokeSession?.let { session -> AlertDialog(onDismissRequest = { if (!busy) revokeSession = null },
        title = { Text(stringResource(R.string.owu_revoke_session)) }, text = { Text(session.string("name")) },
        confirmButton = { TextButton(enabled = !busy, onClick = { run {
            bridge.requireAccountIdle()
            val id = session.string("id"); require(runCatching { java.util.UUID.fromString(id) }.isSuccess)
            bridge.accountRequest("sessions/$id", method = "DELETE")
            sessions = sessions.filter { it.string("id") != id }; revokeSession = null
            if (id == currentId) { bridge.logoutAccount(revoke = false); dismiss() }
        } }) { Text(stringResource(R.string.owu_revoke)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { revokeSession = null }) { Text(stringResource(R.string.cancel)) } }) }
    confirm?.let { operation ->
        val factor = operation == "replace" || operation == "codes"
        AlertDialog(onDismissRequest = { if (!busy) confirm = null }, title = { Text(stringResource(when (operation) {
            "generate" -> R.string.owu_generate_api_key; "delete" -> R.string.owu_revoke; "replace" -> R.string.owu_mfa_replace; else -> R.string.owu_mfa_regenerate
        })) }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (factor) R.string.owu_mfa_change_help else R.string.owu_api_key_change_help))
            if (factor) {
                OwuToggleRow(stringResource(R.string.owu_mfa_use_recovery), recovery, !busy) { recovery = it; code = "" }
                OutlinedTextField(code, { code = it }, enabled = !busy, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    label = { Text(stringResource(if (recovery) R.string.owu_mfa_recovery_code else R.string.owu_mfa_code)) })
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(enabled = !busy && (!factor || code.isNotBlank()), onClick = { run {
            bridge.requireAccountIdle()
            when (operation) {
                "generate" -> { newKey = bridge.accountRequest("api_key", JsonObject(emptyMap())).jsonObject.string("api_key"); keyHint = newKey.takeLast(4) }
                "delete" -> { check(bridge.accountRequest("api_key", method = "DELETE") == JsonPrimitive(true)); keyHint = ""; newKey = "" }
                else -> {
                    val result = bridge.accountRequest(if (operation == "replace") "mfa/replace" else "mfa/recovery/codes",
                        jsonObject("code" to code.trim().j(), "recovery" to JsonPrimitive(recovery))).jsonObject
                    code = ""
                    if (operation == "replace") challenge = result
                    else { codes = result.array("recovery_codes").map { it.jsonPrimitive.content }; bridge.logoutAccount(revoke = false) }
                }
            }
            confirm = null
        } }) { Text(stringResource(R.string.owu_mfa_confirm)) } }, dismissButton = { TextButton(enabled = !busy, onClick = { confirm = null; code = "" }) { Text(stringResource(R.string.cancel)) } })
    }
    challenge?.let { pending -> initialClient?.let { client ->
        OwuMfaChallenge(client, pending, dismiss = { challenge = null }, complete = { result ->
            codes = result.array("recovery_codes").map { it.jsonPrimitive.content }; challenge = null
            bridge.logoutAccount(revoke = false)
        })
    } }
    if (codes.isNotEmpty()) OwuRecoveryCodes(codes) { codes = emptyList(); dismiss() }
}
