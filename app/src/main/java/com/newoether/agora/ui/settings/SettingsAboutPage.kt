package com.newoether.agora.ui.settings

import androidx.activity.compose.BackHandler
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.viewmodel.ChatViewModel

@Composable
fun SettingsAboutPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    var diagnostics by remember { mutableStateOf(false) }
    BackHandler(enabled = diagnostics) { diagnostics = false }
    if (diagnostics) { OwuDiagnosticsPage(viewModel) { diagnostics = false }; return }
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    var license by remember { mutableStateOf(false) }
    if (license) LicenseDialog { license = false }
    fun open(url: String) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    CollapsingSettingsScaffold(title = stringResource(R.string.settings_about), onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = "OpenWebUI", items = listOf({
                SettingsItem(headlineContent = { Text("OpenWebUI") }, supportingContent = { Text(version) })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_author)) })
            }))
            SettingsGroup(title = stringResource(R.string.about_links), items = listOf({
                SettingsItem(headlineContent = { Text("GitHub") }, modifier = Modifier.clickable { open("https://github.com/LuoH-AN/OWU-Pocket") })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.about_issue_tracker)) }, modifier = Modifier.clickable { open("https://github.com/LuoH-AN/OWU-Pocket/issues") })
            }, {
                SettingsItem(headlineContent = { Text("GPL-3.0") }, modifier = Modifier.clickable { license = true })
            }))
            SettingsGroup(title = "", items = listOf {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_diagnostics)) },
                    leadingContent = { Icon(Icons.Rounded.BugReport, null) }, modifier = Modifier.clickable { diagnostics = true })
            })
        }
    }
}
