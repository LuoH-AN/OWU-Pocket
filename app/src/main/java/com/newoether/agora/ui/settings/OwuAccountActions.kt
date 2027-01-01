package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuAccountActions(viewModel: ChatViewModel, profileContent: @Composable () -> Unit) {
    val profile by viewModel.openWebUi.account.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember(profile?.id, profile?.server) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try { action(); editing = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    val fields = listOf("name" to R.string.owu_account_name, "bio" to R.string.owu_bio,
        "profile_image_url" to R.string.owu_account_avatar, "password" to R.string.owu_account_password)
    SettingsGroup(title = stringResource(R.string.owu_profile), items = listOf(profileContent) + fields.map { (key, label) -> {
        val value = when (key) { "name" -> profile?.name; "bio" -> profile?.bio; else -> null }
        SettingsItem(headlineContent = { Text(stringResource(label)) },
            supportingContent = value?.takeIf(String::isNotBlank)?.let { { Text(it, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } },
            leadingContent = { Icon(when (key) {
                "name" -> Icons.Rounded.Badge
                "bio" -> Icons.Rounded.Notes
                "profile_image_url" -> Icons.Rounded.AccountCircle
                else -> Icons.Rounded.Password
            }, null) },
            modifier = Modifier.clickable(enabled = !busy) { error = null; editing = key })
    } })
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    editing?.let { key ->
        val label = fields.first { it.first == key }.second
        if (key == "password") {
            var current by remember { mutableStateOf("") }
            var next by remember { mutableStateOf("") }
            var confirmation by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { if (!busy) editing = null }, title = { Text(stringResource(label)) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(Triple(current, R.string.owu_current_password, { value: String -> current = value }),
                        Triple(next, R.string.owu_new_password, { value: String -> next = value }),
                        Triple(confirmation, R.string.owu_confirm_password, { value: String -> confirmation = value })).forEach { (value, title, update) ->
                        OutlinedTextField(value, update, label = { Text(stringResource(title)) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                } }, confirmButton = { TextButton(enabled = !busy && current.isNotBlank() && next.isNotBlank() && next == confirmation,
                    onClick = { run { viewModel.openWebUi.updateAccountPassword(current, next) } }) { Text(stringResource(R.string.provider_save)) } },
                dismissButton = { TextButton(enabled = !busy, onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } })
        } else {
            PromptEditDialog(title = stringResource(label), initialPrompt = when (key) {
                "name" -> profile?.name.orEmpty(); "bio" -> profile?.bio.orEmpty(); else -> profile?.avatar.orEmpty()
            }, singleLine = key != "bio", validate = { key == "bio" || it.isNotBlank() },
                onDismiss = { editing = null }, onSave = { value -> run { viewModel.openWebUi.updateAccountProfile(key, value) } })
        }
    }
}
