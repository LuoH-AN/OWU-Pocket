package com.newoether.agora.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuDiagnostics

@Composable
internal fun OwuDiagnosticsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val entries by OwuDiagnostics.entries.collectAsState()
    var errorsOnly by remember { mutableStateOf(false) }
    val visible = if (errorsOnly) entries.filter { it.contains("ERROR") } else entries
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.owu_diagnostics), onBack = onBack) {
        item {
            Text(stringResource(R.string.owu_diagnostics_description), Modifier.padding(16.dp))
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("OpenWebUI diagnostics", OwuDiagnostics.report().takeLast(128 * 1024)))
                }) { Text(stringResource(R.string.owu_copy_report)) }
                TextButton(onClick = {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, OwuDiagnostics.report().takeLast(128 * 1024))
                        putExtra(Intent.EXTRA_SUBJECT, "OpenWebUI Android diagnostics")
                    }, null))
                }) { Text(stringResource(R.string.owu_share_report)) }
                TextButton(onClick = OwuDiagnostics::clear) { Text(stringResource(R.string.owu_clear_logs)) }
            }
            Row(Modifier.padding(horizontal = 16.dp)) {
                Checkbox(errorsOnly, { errorsOnly = it })
                Text(stringResource(R.string.owu_errors_only), Modifier.padding(top = 12.dp))
            }
        }
        items(visible.asReversed()) { entry ->
            SelectionContainer {
                Text(entry, Modifier.fillMaxWidth().padding(12.dp), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
    }
}
