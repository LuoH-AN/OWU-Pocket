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
            address = it.trim(); action()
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
            SettingsGroup(title = stringResource(R.string.owu_profile), items = listOf {
                if (account == null) SettingsItem(
                    headlineContent = { Text(stringResource(R.string.owu_browser_login)) },
                    leadingContent = { OwuAvatar(null, null, 48.dp) },
                    modifier = Modifier.clickable(enabled = !busy, onClick = action))
                else account?.let { profile -> OwuProfileCard(profile, token) }
            })
            account?.let { profile ->
                val status = statusText(profile)
                val items = buildList<@Composable () -> Unit> {
                    if (status.isNotBlank()) add { OwuInfoItem(stringResource(R.string.owu_status), status, Icons.Rounded.Mood) }
                    if (profile.bio.isNotBlank()) add { OwuInfoItem(stringResource(R.string.owu_bio), profile.bio, Icons.Rounded.Notes) }
                }
                if (items.isNotEmpty()) SettingsGroup(title = "", items = items)
            }
            if (account != null) OwuAccountActions(viewModel)
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            message?.takeIf(String::isNotBlank)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun OwuProfileCard(account: OwuAccount, token: String?) {
    Column(Modifier.fillMaxWidth()) {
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
