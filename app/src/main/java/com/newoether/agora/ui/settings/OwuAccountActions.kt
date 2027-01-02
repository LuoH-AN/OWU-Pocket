package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val context = LocalContext.current
    var imageBanner by remember { mutableStateOf(false) }
    var editing by remember(profile?.id, profile?.server) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        val target = profile
        scope.launch {
            try { check(target?.let { it.id == viewModel.openWebUi.account.value?.id && it.server == viewModel.openWebUi.account.value?.server } == true) { "OpenWebUI 连接已切换" }; action(); editing = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) run {
            val image = withContext(Dispatchers.IO) {
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(65536)
                    while (true) { val count = input.read(buffer); if (count < 0) break
                        require(output.size() + count <= 10 * 1024 * 1024) { "图片不能超过 10 MiB" }; output.write(buffer, 0, count) }
                    output.toByteArray()
                }
                if (imageBanner) bytes to (context.contentResolver.getType(uri) ?: "image/png") else {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法读取图片" }
                    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 1024) inSampleSize *= 2 }
                    val bitmap = checkNotNull(android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
                    try { val output = java.io.ByteArrayOutputStream(); bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                        output.toByteArray() to "image/png" } finally { bitmap.recycle() }
                }
            }
            viewModel.openWebUi.uploadAccountImage(image.first, image.second, imageBanner)
        }
    }
    val fields = listOf("name" to R.string.owu_account_name, "bio" to R.string.owu_bio,
        "profile_image_url" to R.string.owu_account_avatar, "banner" to R.string.owu_account_banner,
        "status" to R.string.owu_account_status, "password" to R.string.owu_account_password)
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
        if (key == "profile_image_url" || key == "banner") {
            AlertDialog(onDismissRequest = { if (!busy) editing = null }, title = { Text(stringResource(label)) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy, onClick = { imageBanner = key == "banner"; imagePicker.launch("image/*") }) { Text(stringResource(R.string.owu_upload_image)) }
                    if (key == "banner" && profile?.profile?.get("profile_banner_image_url")?.let { it != kotlinx.serialization.json.JsonNull } == true)
                        TextButton(enabled = !busy, onClick = { run { viewModel.openWebUi.removeAccountBanner() } }) { Text(stringResource(R.string.owu_remove_banner)) }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                } }, confirmButton = {}, dismissButton = { TextButton(enabled = !busy, onClick = { editing = null }) { Text(stringResource(R.string.owu_close)) } })
        } else if (key == "status") {
            var emoji by remember { mutableStateOf(profile?.statusEmoji.orEmpty()) }
            var message by remember { mutableStateOf(profile?.statusMessage.orEmpty()) }
            var duration by remember { mutableLongStateOf(0L) }
            var durationOpen by remember { mutableStateOf(false) }
            val durations = listOf(0L to R.string.owu_status_keep, 3600L to R.string.owu_status_hour, 14400L to R.string.owu_status_four_hours, 86400L to R.string.owu_status_day)
            AlertDialog(onDismissRequest = { if (!busy) editing = null }, title = { Text(stringResource(label)) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(emoji, { emoji = it }, enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.owu_status_emoji)) })
                    OutlinedTextField(message, { message = it }, enabled = !busy, label = { Text(stringResource(R.string.owu_status_message)) })
                    OwuValueRow(stringResource(R.string.owu_status_expiry), stringResource(durations.first { it.first == duration }.second), !busy) { durationOpen = true }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = { TextButton(enabled = !busy, onClick = { run { viewModel.openWebUi.updateAccountStatus(emoji.trim(), message.trim(),
                if (duration == 0L) null else System.currentTimeMillis() / 1000 + duration) } }) { Text(stringResource(R.string.provider_save)) } },
                dismissButton = { TextButton(enabled = !busy, onClick = { run { viewModel.openWebUi.updateAccountStatus("", "", null) } }) { Text(stringResource(R.string.owu_status_clear)) } })
            if (durationOpen) OwuChoiceSheet(stringResource(R.string.owu_status_expiry), durations.map { it.first.toString() to stringResource(it.second) },
                setOf(duration.toString()), onSelect = { duration = it.toLong() }, dismiss = { durationOpen = false })
        } else if (key == "password") {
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
