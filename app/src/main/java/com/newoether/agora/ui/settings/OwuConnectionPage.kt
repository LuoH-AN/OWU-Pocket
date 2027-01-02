package com.newoether.agora.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Add
import com.newoether.agora.owu.OwuSavedAccount
import androidx.compose.foundation.clickable
import android.util.Base64
import androidx.compose.material3.*
import com.newoether.agora.ui.motion.MotionAwareCircularProgressIndicator as CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.OPEN_WEB_UI_NAME
import com.newoether.agora.owu.OwuAccount
import com.newoether.agora.owu.OwuEndpoint
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl

@Composable
internal fun OwuConnectionPage(viewModel: ChatViewModel, onBack: () -> Unit, onConnected: (() -> Unit)? = null) {
    val providers by viewModel.settings.customProviders.collectAsState()
    val urls by viewModel.settings.providerBaseUrls.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    val connectionError by viewModel.openWebUi.connectionError.collectAsState()
    val name = providers.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
    var address by remember(name) { mutableStateOf(urls[name].orEmpty().ifBlank { OwuEndpoint.LOCAL }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val token = viewModel.openWebUi.api?.token
    val message = error ?: connectionError
    var editingAddress by remember { mutableStateOf(false) }
    var nativeLogin by remember { mutableStateOf(false) }
    var securityOpen by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<OwuSavedAccount?>(null) }
    val savedAccounts by viewModel.openWebUi.savedAccounts.collectAsState()
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { try { action() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message } finally { busy = false } }
    }
    val action: () -> Unit = {
        busy = true
        error = null
        scope.launch {
            try {
                val url = OwuEndpoint.parse(address).root
                viewModel.openWebUi.browserLogin(url)
                viewModel.settings.setProviderBaseUrl(name, url)
                onConnected?.invoke()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    if (editingAddress) PromptEditDialog(title = stringResource(R.string.owu_connection_address),
        initialPrompt = address, singleLine = true, onDismiss = { editingAddress = false }, onSave = {
            address = it.trim()
        })
    CollapsingSettingsScaffold(title = "OpenWebUI", onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = "", items = listOf {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_connection_address)) },
                    supportingContent = { Text(address, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { IconButton(enabled = !busy, onClick = { editingAddress = true }) {
                        Icon(Icons.Rounded.Edit, stringResource(R.string.provider_edit))
                    } }, modifier = Modifier.clickable(enabled = !busy) { editingAddress = true })
            })
            val profile = account
            SettingsGroup(title = stringResource(R.string.owu_sign_in), items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(if (profile == null) R.string.owu_sign_in else R.string.owu_add_account)) },
                    leadingContent = { Icon(Icons.Rounded.Login, null) }, modifier = Modifier.clickable(enabled = !busy) { nativeLogin = true })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_browser_login)) },
                    leadingContent = { Icon(Icons.Rounded.Link, null) }, modifier = Modifier.clickable(enabled = !busy, onClick = action))
            }))
            if (profile != null) OwuAccountActions(viewModel, profileContent = { OwuProfileCard(profile, token) })
            if (profile != null) SettingsGroup(title = stringResource(R.string.owu_account_security), items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_account_security)) },
                    leadingContent = { Icon(Icons.Rounded.Security, null) }, modifier = Modifier.clickable(enabled = !busy) { securityOpen = true })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_sign_out)) },
                    leadingContent = { Icon(Icons.Rounded.Logout, null) }, modifier = Modifier.clickable(enabled = !busy) { logout = true })
            }))
            if (savedAccounts.isNotEmpty()) SettingsGroup(title = stringResource(R.string.owu_saved_accounts), items = savedAccounts.map { saved -> {
                val current = saved.id == profile?.id && saved.server == profile?.server
                SettingsItem(headlineContent = { Text(saved.name.ifBlank { saved.email }) },
                    supportingContent = { Text(listOf(saved.email, saved.server).filter { it.isNotBlank() }.joinToString("\n"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { RadioButton(current, null) }, trailingContent = {
                        IconButton(enabled = !busy, onClick = { remove = saved }) { Icon(Icons.Rounded.Delete, stringResource(R.string.owu_forget_account)) }
                    }, modifier = Modifier.clickable(enabled = !busy && !current) { run { viewModel.openWebUi.selectAccount(saved); address = saved.server; onConnected?.invoke() } })
            } })
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            message?.takeIf(String::isNotBlank)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    if (nativeLogin) OwuNativeLogin(viewModel, address, dismiss = { nativeLogin = false }, connected = {
        nativeLogin = false; onConnected?.invoke()
    })
    if (securityOpen) OwuAccountSecurity(viewModel) { securityOpen = false }
    if (logout || remove != null) AlertDialog(onDismissRequest = { if (!busy) { logout = false; remove = null } },
        title = { Text(stringResource(if (logout) R.string.owu_sign_out else R.string.owu_forget_account)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.owu_logout_help))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(enabled = !busy, onClick = { run {
            val saved = remove
            try { if (saved != null) viewModel.openWebUi.forgetAccount(saved) else viewModel.openWebUi.logoutAccount() }
            finally { logout = false; remove = null }
        } }) { Text(stringResource(if (logout) R.string.owu_sign_out else R.string.owu_forget_account)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { logout = false; remove = null }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun OwuProfileCard(account: OwuAccount, token: String?) {
    Column(Modifier.fillMaxWidth()) {
        val banner = account.profile["profile_banner_image_url"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty().takeIf { it != "null" }
        if (!banner.isNullOrBlank()) {
            val context = LocalContext.current
            val source = if (banner.startsWith("http")) banner else account.server.trimEnd('/') + "/" + banner.trimStart('/')
            val request = remember(source, token) { ImageRequest.Builder(context).data(source).apply {
                if (!token.isNullOrBlank() && isServerImage(account, source)) addHeader("Authorization", "Bearer $token")
            }.build() }
            SubcomposeAsyncImage(request, contentDescription = stringResource(R.string.owu_account_banner),
                modifier = Modifier.fillMaxWidth().height(140.dp), contentScale = ContentScale.Crop)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OwuAvatar(account, token, 72.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    account.name.ifBlank { "—" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account.email.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        account.email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                statusText(account).takeIf(String::isNotBlank)?.let { status ->
                    Text(status, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            roleLabel(account.role),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }

                }
            }
        }

    }
}

@Composable
private fun OwuInfoItem(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    SettingsItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(value.ifBlank { "—" }) },
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
    )
}

@Composable
private fun OwuAvatar(account: OwuAccount?, token: String?, size: Dp) {
    val context = LocalContext.current
    var useProfileImage by remember(account?.id, account?.avatar) { mutableStateOf(false) }
    val initial = account?.name?.trim()?.firstOrNull()?.uppercaseChar()?.toString()
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (account == null) {
            OwuAvatarFallback(initial)
            return@Box
        }
        val profileImage = OwuEndpoint.parse(account.server).url("api/v1/users/${account.id}/profile/image")
        val source = remember(account.server, account.avatar, useProfileImage) { if (useProfileImage) profileImage else resolveAvatarUrl(account) }
        val request = remember(account, token, source) {
            ImageRequest.Builder(context).data(if (source.startsWith("data:"))
                runCatching { Base64.decode(source.substringAfter(","), Base64.DEFAULT) }.getOrNull() ?: source else source).apply {
                if (!token.isNullOrBlank() && isServerImage(account, source)) {
                    addHeader("Authorization", "Bearer $token")
                }
            }.crossfade(true).build()
        }
        SubcomposeAsyncImage(
            model = request,
            contentDescription = account.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            loading = { OwuAvatarFallback(initial) },
            error = {
                LaunchedEffect(source) { if (!useProfileImage && source != profileImage) useProfileImage = true }
                OwuAvatarFallback(initial)
            },
        )
    }
}

@Composable
private fun OwuAvatarFallback(initial: String?) {
    if (!initial.isNullOrBlank()) {
        Text(
            initial,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    } else {
        Icon(
            Icons.Rounded.AccountCircle,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().padding(10.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun resolveAvatarUrl(account: OwuAccount): String {
    val avatar = account.avatar.trim()
    if (avatar.isEmpty() || avatar == "/user.png" || avatar == "user.png")
        return OwuEndpoint.parse(account.server).url("api/v1/users/${account.id}/profile/image")
    if (avatar.startsWith("http://", true) || avatar.startsWith("https://", true) || avatar.startsWith("data:", true)) {
        return avatar
    }
    val root = account.server.trimEnd('/')
    return if (avatar.startsWith("/")) root + avatar else "$root/$avatar"
}

private fun isServerImage(account: OwuAccount, source: String): Boolean {
    val server = runCatching { account.server.toHttpUrl() }.getOrNull() ?: return false
    val image = runCatching { source.toHttpUrl() }.getOrNull() ?: return false
    return server.scheme == image.scheme && server.host == image.host && server.port == image.port
}

@Composable
private fun roleLabel(role: String): String = when (role.trim().lowercase()) {
    "admin" -> stringResource(R.string.owu_role_admin)
    "user" -> stringResource(R.string.owu_role_user)
    "pending" -> stringResource(R.string.owu_role_pending)
    "" -> "—"
    else -> role.trim()
}

@Composable
private fun statusText(account: OwuAccount): String =
    listOf(account.statusEmoji, account.statusMessage).filter { it.isNotBlank() }.joinToString(" ")
