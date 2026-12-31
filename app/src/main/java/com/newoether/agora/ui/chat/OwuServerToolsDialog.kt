package com.newoether.agora.ui.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.owu.OwuEndpoint
import com.newoether.agora.viewmodel.ChatViewModel

@Composable
internal fun OwuServerToolsDialog(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val providers by viewModel.settings.customProviders.collectAsState()
    val urls by viewModel.settings.providerBaseUrls.collectAsState()
    val name = providers.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name
    val url = name?.let { urls[it] }.orEmpty().ifBlank { OwuEndpoint.LOCAL }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tools)) },
        text = { Text(stringResource(R.string.owu_server_tools)) },
        confirmButton = {
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OwuEndpoint.parse(url).root)))
                    onDismiss()
                } catch (error: Exception) { viewModel.emitSnackbar(error.message.orEmpty()) }
            }) { Text(stringResource(R.string.owu_open_server)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
