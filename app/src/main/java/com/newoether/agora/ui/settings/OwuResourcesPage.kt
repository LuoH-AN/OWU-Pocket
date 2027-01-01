package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Uses the existing settings rows, menus, delete dialog and Skills file editor. */
@Composable
internal fun OwuResourcesPage(viewModel: ChatViewModel, kind: OwuResourceKind, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val scope = rememberCoroutineScope()
    var rows by remember(account?.server, account?.id, kind) { mutableStateOf<List<OwuResource>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editor by remember(account?.server, account?.id, kind) { mutableStateOf<OwuResource?>(null) }
    var creating by remember(account?.server, account?.id, kind) { mutableStateOf(false) }
    var deletion by remember(account?.server, account?.id, kind) { mutableStateOf<OwuResource?>(null) }
    val title = stringResource(when (kind) { OwuResourceKind.TOOLS -> R.string.tools; OwuResourceKind.FUNCTIONS -> R.string.owu_functions; else -> R.string.settings_skills })
    suspend fun refresh() {
        val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OWU" }
        val loaded = client.resources(kind, account?.role == "admin")
        check(client === viewModel.openWebUi.api) { "OWU 连接已切换" }
        rows = loaded
        if (kind == OwuResourceKind.TOOLS) viewModel.openWebUi.refreshTools()
    }
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: failure.toString() }
            finally { busy = false }
        }
    }
    LaunchedEffect(account?.server, account?.id, kind) {
        busy = true
        try { refresh() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    CollapsingSettingsLazyScaffold(title = title, onBack = onBack) {
        item {
            SettingsGroup(title = title, items = buildList {
                add { SettingsItem(headlineContent = { Text(stringResource(R.string.owu_refresh)) }, leadingContent = { Icon(Icons.Rounded.Refresh, null) },
                    modifier = Modifier.clickable(enabled = !busy) { run { refresh() } }) }
                if (account?.canCreate(kind) == true) add { SettingsAddItem(label = stringResource(R.string.skills_add), onClick = { if (!busy) { creating = true; error = null } }) }
                add { SettingsItem(headlineContent = { Text(stringResource(R.string.owu_resource_status)) },
                    supportingContent = { Text(stringResource(R.string.owu_resource_status_desc)) }) }
            })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        }
        rows.forEachIndexed { index, record ->
            item(key = record.id) {
                SettingsGroupRow(index, rows.size) {
                    SettingsItem(headlineContent = { Text(record.name) },
                        supportingContent = { Text(record.description.ifBlank { record.id }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Rounded.Extension, null) },
                        trailingContent = {
                            Box {
                                var menu by remember { mutableStateOf(false) }
                                IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Rounded.MoreVert, null) }
                                AgoraDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    AgoraDropdownMenuItem(text = { Text(stringResource(if (record.writable(account)) R.string.provider_edit else R.string.template_preview)) }, onClick = { menu = false; run {
                                        editor = if (kind == OwuResourceKind.FUNCTIONS && account?.role != "admin") record else checkNotNull(viewModel.openWebUi.api).resource(record)
                                    } })
                                    if (record.writable(account)) {
                                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deletion = record })
                                    }
                                }
                            }
                            Switch(checked = record.active, enabled = !busy && record.writable(account), onCheckedChange = { run {
                                val client = checkNotNull(viewModel.openWebUi.api)
                                val saved = client.toggleResource(record)
                                check(client === viewModel.openWebUi.api) { "OWU 连接已切换" }
                                rows = rows.map { if (it.id == saved.id) saved else it }
                                if (kind == OwuResourceKind.TOOLS) viewModel.openWebUi.refreshTools()
                            } })
                        }, modifier = Modifier.clickable(enabled = !busy) { run {
                            editor = if (kind == OwuResourceKind.FUNCTIONS && account?.role != "admin") record else checkNotNull(viewModel.openWebUi.api).resource(record)
                        } })
                }
            }
        }
    }
    if (creating || editor != null) {
        val original = editor
        SkillFileEditor(title = title, initialName = original?.name.orEmpty(), initialDescription = original?.description.orEmpty(),
            initialContent = original?.content.orEmpty(), busy = busy, error = error,
            identifier = if (creating) "" else null, readOnly = !creating && original?.writable(account) != true,
            onDismiss = { creating = false; editor = null; error = null },
            onSave = { name, description, content, id -> run {
                val client = checkNotNull(viewModel.openWebUi.api)
                val saved = client.saveResource(kind, original, id.orEmpty(), name, description, content)
                check(client === viewModel.openWebUi.api) { "OWU 连接已切换" }
                rows = (rows.filterNot { it.id == saved.id } + saved).sortedBy { it.name }
                creating = false; editor = null
                if (kind == OwuResourceKind.TOOLS) viewModel.openWebUi.refreshTools()
            } })
    }
    deletion?.let { item ->
        AlertDialog(containerColor = MaterialTheme.colorScheme.surfaceContainer, onDismissRequest = { if (!busy) deletion = null },
            title = { Text(stringResource(R.string.delete)) }, text = { Text(error ?: item.name) },
            confirmButton = { TextButton(enabled = !busy, onClick = { run {
                val client = checkNotNull(viewModel.openWebUi.api)
                client.deleteResource(item)
                check(client === viewModel.openWebUi.api) { "OWU 连接已切换" }
                rows = rows.filterNot { it.id == item.id }; deletion = null
                if (kind == OwuResourceKind.TOOLS) viewModel.openWebUi.refreshTools()
            } }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deletion = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
    }
}
