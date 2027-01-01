package com.newoether.agora.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Link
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
    val actionLabel = stringResource(if (account == null) R.string.owu_browser_login else R.string.owu_refresh)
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
    CollapsingSettingsScaffold(title = "OpenWebUI", onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = stringResource(R.string.owu_connection_address), items = listOf {
                SettingsIconContent(Icons.Rounded.Link) {
                    OutlinedTextField(
                        address,
                        { address = it; error = null },
                        enabled = !busy,
                        singleLine = true,
                        label = { Text(stringResource(R.string.owu_connection_address)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    message?.takeIf(String::isNotBlank)?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = !busy && address.isNotBlank(), onClick = action) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text(actionLabel)
                        }
                    }
                }
            })
            SettingsGroup(title = stringResource(R.string.owu_profile), items = listOf {
                if (account == null) {
                    SettingsItem(
                        headlineContent = { Text(stringResource(R.string.provider_account_signed_out)) },
                        leadingContent = { OwuAvatar(null, null, 64.dp) },
                    )
                } else {
                    account?.let { profile -> OwuProfileCard(profile, token) }
                }
            })
            account?.let { profile ->
                SettingsGroup(title = stringResource(R.string.provider_account_info), items = listOf(
                    {
                        OwuInfoItem(stringResource(R.string.owu_server), profile.server, Icons.Rounded.Link)
                    },
                    {
                        OwuInfoItem(stringResource(R.string.owu_connection_status), stringResource(R.string.owu_connected), Icons.Rounded.AccountCircle)
                    },
                    {
                        OwuInfoItem(stringResource(R.string.owu_role), roleLabel(profile.role), Icons.Rounded.AccountCircle)
                    },
                    {
                        OwuInfoItem(stringResource(R.string.owu_status), statusText(profile), Icons.Rounded.AccountCircle)
                    },
                    {
                        OwuInfoItem(stringResource(R.string.owu_bio), profile.bio, Icons.Rounded.AccountCircle)
                    },
                ))
            }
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
                    val status = statusText(account)
                    if (status != "—") {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (account.bio.isNotBlank()) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                account.bio,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
    val initial = account?.name?.trim()?.firstOrNull()?.uppercaseChar()?.toString()
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (account == null || account.avatar.isBlank()) {
            OwuAvatarFallback(initial)
            return@Box
        }
        val source = remember(account.server, account.avatar) { resolveAvatarUrl(account) }
        val request = remember(account, token, source) {
            ImageRequest.Builder(context).data(source).apply {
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
            error = { OwuAvatarFallback(initial) },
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
    if (avatar.isEmpty()) return ""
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
    listOf(account.statusEmoji, account.statusMessage).filter { it.isNotBlank() }.joinToString("").ifBlank { "—" }
