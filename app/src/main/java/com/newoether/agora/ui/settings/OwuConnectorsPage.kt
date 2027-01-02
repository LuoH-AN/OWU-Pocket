package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuConnectorsPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    var connections by remember(account) { mutableStateOf(JsonArray(emptyList())) }
    var tools by remember(account) { mutableStateOf<List<OwuChoice>>(emptyList()) }
    var editor by remember(account) { mutableStateOf<JsonObject?>(null) }
    var creating by remember(account) { mutableStateOf(false) }
    var deletion by remember(account) { mutableStateOf<JsonObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(account) { mutableStateOf<String?>(null) }
    var result by remember(account) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun run(action: suspend (OwuApi) -> Unit) { if (!busy) { busy = true; error = null
        scope.launch { try { val client = checkNotNull(viewModel.openWebUi.api); action(client); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" } }
            catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { busy = false } }
    } }
    suspend fun refresh(client: OwuApi) {
        val rows = if (account?.role == "admin") client.connectorConfig() else JsonArray(emptyList())
        val catalog = client.tools().filter { it.id.startsWith("server:") }
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; connections = rows; tools = catalog
    }
    LaunchedEffect(account) { run(::refresh) }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.owu_connectors), onBack = onBack, actions = {
        IconButton(enabled = !busy, onClick = { run(::refresh) }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.retry)) }
        if (account?.role == "admin") IconButton(enabled = !busy, onClick = { creating = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.skills_add)) }
    }) {
        item { if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()); error?.let { Text(it, color = MaterialTheme.colorScheme.error) }; result?.let { Text(it) } }
        connections.map { it.jsonObject }.forEachIndexed { index, row -> item(key = "connection:$index") {
            SettingsGroupRow(index, connections.size) { SettingsItem(headlineContent = { Text(row.obj("info").string("name").ifBlank { row.obj("info").string("id") }) }, supportingContent = { Text(row.string("url"), maxLines = 1) },
                modifier = Modifier.clickable { editor = row }, trailingContent = { IconButton(onClick = { deletion = row }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete)) } }) }
        } }
        tools.forEachIndexed { index, tool -> item(key = tool.id) {
            SettingsGroupRow(index, tools.size) { SettingsItem(headlineContent = { Text(tool.name) }, supportingContent = { Text(tool.id) },
                trailingContent = { TextButton(enabled = !busy, onClick = { run { client ->
                    result = if (tool.id.startsWith("server:mcp:")) {
                        val rpc = client.json("api/v1/mcp/${owuPathSegment(tool.id.removePrefix("server:mcp:"))}", jsonObject("jsonrpc" to "2.0".j(), "id" to "catalog".j(), "method" to "tools/list".j(), "params" to JsonObject(emptyMap()))).jsonObject
                        check(rpc["error"] == null) { owuErrorText(rpc["error"]) }; rpc.obj("result").array("tools").joinToString("\n") { it.jsonObject.string("name") }
                    } else client.json("api/v1/tools/id/${owuPathSegment(tool.id)}/specs").toString()
                } }) { Text(stringResource(R.string.owu_connection_tools)) } }) }
        } }
    }
    if (creating || editor != null) {
        val original = editor
        var record by remember { mutableStateOf(original) }
        var id by remember { mutableStateOf(original?.obj("info")?.string("id").orEmpty()) }
        var name by remember { mutableStateOf(original?.obj("info")?.string("name").orEmpty()) }
        var url by remember { mutableStateOf(original?.string("url").orEmpty()) }
        var path by remember { mutableStateOf(original?.string("path").orEmpty()) }
        var key by remember { mutableStateOf(original?.string("key").orEmpty()) }
        var auth by remember { mutableStateOf(original?.string("auth_type") ?: "bearer") }
        var mcp by remember { mutableStateOf(original?.string("type") != "openapi") }
        var extra by remember { mutableStateOf(JsonObject(original.orEmpty() - setOf("url", "path", "key", "auth_type", "type", "info")).toString()) }
        var failure by remember { mutableStateOf<String?>(null) }
        val parsed = runCatching { wireJson.parseToJsonElement(extra).jsonObject }.getOrNull()
        val value = JsonObject(parsed.orEmpty() + mapOf("url" to url.j(), "path" to path.j(), "key" to key.j(), "config" to (parsed?.get("config") ?: JsonObject(emptyMap())), "auth_type" to auth.j(), "type" to (if (mcp) "mcp" else "openapi").j(), "info" to JsonObject(original?.obj("info").orEmpty() + mapOf("id" to id.j(), "name" to name.j()))))
        val valid = id.isNotBlank() && url.isNotBlank() && parsed != null
        suspend fun save(next: JsonObject) {
            val client = checkNotNull(viewModel.openWebUi.api)
            val latest = client.connectorConfig()
            val previousId = record?.obj("info")?.string("id")
            check(latest.none { it.jsonObject.obj("info").string("id") == next.obj("info").string("id") && it.jsonObject.obj("info").string("id") != previousId }) { "连接 ID 已存在" }
            val saved = client.saveConnectors(JsonArray(latest.filterNot { it.jsonObject.obj("info").string("id") == previousId } + next))
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; connections = saved; record = next; viewModel.openWebUi.refreshTools()
        }
        val commit = rememberOwuDirectSave(viewModel, "connector:${original?.obj("info")?.string("id")}", value, record != null && valid, ::save)
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { commit(); editor = null; creating = false }, contentAtTop = { scroll.value == 0 }, header = { Row(Modifier.padding(horizontal = 24.dp)) {
            Text(stringResource(R.string.owu_connectors), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (record == null) TextButton(enabled = !busy && valid, onClick = { run { save(value) } }) { Text(stringResource(R.string.owu_create)) }
        } }, content = { Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(id, { id = it }, readOnly = record != null, label = { Text("ID") }); OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.skills_name)) })
            OutlinedTextField(url, { url = it }, label = { Text("URL") }); OutlinedTextField(path, { path = it }, label = { Text(stringResource(R.string.owu_connection_path)) })
            Row { FilterChip(mcp, { mcp = true }, label = { Text("MCP") }); FilterChip(!mcp, { mcp = false }, label = { Text("OpenAPI") }) }
            OutlinedTextField(auth, { auth = it }, label = { Text(stringResource(R.string.owu_auth_type)) }); OutlinedTextField(key, { key = it }, visualTransformation = PasswordVisualTransformation(), label = { Text("API Key") })
            OutlinedTextField(extra, { extra = it }, minLines = 3, maxLines = 10, isError = parsed == null, label = { Text(stringResource(R.string.owu_connection_options)) })
            TextButton(enabled = !busy && valid, onClick = { run { client ->
                val verified = client.json("api/v1/configs/connectors/verify", value); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; failure = verified.toString()
            } }) { Text(stringResource(R.string.owu_check_connection)) }
            (error ?: failure)?.let { Text(it) }
        } })
    }
    deletion?.let { row -> AlertDialog(onDismissRequest = { deletion = null }, title = { Text(stringResource(R.string.delete)) }, text = { Text(row.obj("info").string("name")) }, confirmButton = {
        TextButton(enabled = !busy, onClick = { run { client ->
            val latest = client.connectorConfig(); val saved = client.saveConnectors(JsonArray(latest.filterNot { it.jsonObject.obj("info").string("id") == row.obj("info").string("id") }))
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; connections = saved; deletion = null; viewModel.openWebUi.refreshTools()
        } }) { Text(stringResource(R.string.delete)) }
    }, dismissButton = { TextButton(onClick = { deletion = null }) { Text(stringResource(R.string.cancel)) } }) }
}
