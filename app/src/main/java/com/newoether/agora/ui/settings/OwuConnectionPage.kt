package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.*
import com.newoether.agora.ui.motion.MotionAwareCircularProgressIndicator as CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.OPEN_WEB_UI_NAME
import com.newoether.agora.owu.OwuEndpoint
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuConnectionPage(viewModel: ChatViewModel, onBack: () -> Unit, onConnected: (() -> Unit)? = null) {
    val context = LocalContext.current
    val providers by viewModel.settings.customProviders.collectAsState()
    val urls by viewModel.settings.providerBaseUrls.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    val connectionError by viewModel.openWebUi.connectionError.collectAsState()
    val name = providers.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
    var address by remember(name) { mutableStateOf(urls[name].orEmpty().ifBlank { OwuEndpoint.LOCAL }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    CollapsingSettingsScaffold(title = "OpenWebUI", onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = stringResource(R.string.owu_connection_address), items = listOf {
                SettingsIconContent(Icons.Rounded.Link) {
                    OutlinedTextField(address, { address = it; error = null }, enabled = !busy, singleLine = true,
                        label = { Text(stringResource(R.string.owu_connection_address)) }, modifier = Modifier.fillMaxWidth())
                }
            })
            SettingsGroup(title = stringResource(R.string.provider_account), items = listOf {
                SettingsItem(
                    headlineContent = { Text(account?.name?.takeIf(String::isNotBlank) ?: stringResource(R.string.provider_account_signed_out)) },
                    supportingContent = {
                        Text(error ?: connectionError ?: account?.email?.takeIf(String::isNotBlank)
                            ?: stringResource(R.string.owu_browser_login_description))
                    },
                    leadingContent = {
                        val profile = account
                        if (profile != null && profile.avatar.isNotBlank()) {
                            val image = remember(profile) {
                                val raw = if (profile.avatar.startsWith("/") || !profile.avatar.contains(":"))
                                    profile.server.trimEnd('/') + "/" + profile.avatar.trimStart('/') else profile.avatar
                                ImageRequest.Builder(context).data(raw).apply {
                                    if (raw.startsWith(profile.server + "/")) viewModel.openWebUi.api?.token?.let { addHeader("Authorization", "Bearer $it") }
                                }.build()
                            }
                            AsyncImage(image, contentDescription = profile.name, modifier = Modifier.size(40.dp).clip(CircleShape))
                        } else Icon(Icons.Rounded.AccountCircle, null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        TextButton(enabled = !busy && address.isNotBlank(), onClick = {
                            busy = true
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
                        }) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text(stringResource(if (account == null) R.string.owu_browser_login else R.string.owu_refresh))
                        }
                    },
                )
            })
        }
    }
}
