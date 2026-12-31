package com.newoether.agora.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.viewmodel.ChatViewModel

@Composable
fun SettingsAboutPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    var license by remember { mutableStateOf(false) }
    if (license) LicenseDialog { license = false }
    fun open(url: String) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    CollapsingSettingsScaffold(title = "OpenWebUI", onBack = onBack) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("OpenWebUI Android", style = MaterialTheme.typography.headlineSmall)
            Text(version)
            Text(stringResource(R.string.owu_author))
            TextButton(onClick = { open("https://github.com/LuoH-AN/OWU-Pocket") }) { Text("GitHub · OWU-Pocket") }
            TextButton(onClick = { open("https://github.com/LuoH-AN/OWU-Pocket/issues") }) { Text(stringResource(R.string.about_issue_tracker)) }
            TextButton(onClick = { license = true }) { Text("GPL-3.0") }
            HorizontalDivider()
            Text(stringResource(R.string.owu_acknowledgment), style = MaterialTheme.typography.bodySmall)
        }
    }
}
