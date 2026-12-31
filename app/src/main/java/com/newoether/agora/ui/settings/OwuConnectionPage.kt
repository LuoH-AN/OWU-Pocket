package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.OPEN_WEB_UI_NAME
import com.newoether.agora.owu.OwuEndpoint
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuConnectionPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val providers by viewModel.settings.customProviders.collectAsState()
    val urls by viewModel.settings.providerBaseUrls.collectAsState()
    val name = providers.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
    var address by remember(name) { mutableStateOf(urls[name].orEmpty().ifBlank { OwuEndpoint.LOCAL }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connected by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (advanced) {
        ProviderRemoteEditor(name, viewModel, onBack = { advanced = false }, onSaved = { advanced = false })
        return
    }
    CollapsingSettingsScaffold(title = "OpenWebUI", onBack = onBack) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.owu_browser_login_description))
            OutlinedTextField(address, { address = it; error = null }, enabled = !busy, singleLine = true,
                label = { Text(stringResource(R.string.owu_connection_address)) }, modifier = Modifier.fillMaxWidth())
            Button(enabled = !busy && address.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    try {
                        val url = OwuEndpoint.parse(address).root
                        viewModel.openWebUi.browserLogin(url)
                        viewModel.settings.setProviderBaseUrl(name, url)
                        connected = true
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.owu_browser_login)) }
            if (connected) Text(stringResource(R.string.owu_connected), color = MaterialTheme.colorScheme.primary)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { advanced = true }, enabled = !busy) { Text(stringResource(R.string.advanced_settings)) }
        }
    }
}
