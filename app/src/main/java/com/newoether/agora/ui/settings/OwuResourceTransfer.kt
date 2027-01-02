package com.newoether.agora.ui.settings

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuResourceTransfer(kind: OwuResourceKind, viewModel: ChatViewModel, changed: suspend () -> Unit, draft: (JsonObject) -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var urlOpen by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var exportMenu by remember { mutableStateOf(false) }
    var zip by remember { mutableStateOf(false) }
    var uploads by remember { mutableStateOf<List<Triple<String, String, ByteArray>>>(emptyList()) }
    var packages by remember(account, kind) { mutableStateOf<List<JsonObject>>(emptyList()) }
    var decisions by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var importClient by remember { mutableStateOf<OwuApi?>(null) }
    fun run(action: suspend (OwuApi) -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { try { val client = checkNotNull(viewModel.openWebUi.api); check(account == viewModel.openWebUi.account.value) { "OpenWebUI 连接已切换" }; action(client) }
            catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message; viewModel.emitSnackbar(error.orEmpty()) } finally { busy = false } }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> if (uris.isNotEmpty()) run { client ->
        results = emptyList()
        uploads = withContext(Dispatchers.IO) { var total = 0L; uris.map { uri ->
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "resources.json"
            val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input -> val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(65536)
                while (true) { val n = input.read(buffer); if (n < 0) break; total += n; require(total <= 200L * 1024 * 1024) { "导入不能超过 200 MiB" }; output.write(buffer, 0, n) }; output.toByteArray() }
            Triple(name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
        } }
        val preview = if (kind == OwuResourceKind.SKILLS) client.multipart("api/v1/skills/import/preview", uploads).jsonArray.map { it.jsonObject }
        else uploads.flatMap { file -> val value = wireJson.parseToJsonElement(file.third.toString(Charsets.UTF_8)); (if (value is JsonArray) value else JsonArray(listOf(value))).map { it.jsonObject } }
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        importClient = client; packages = preview
        decisions = preview.map { row -> jsonObject("id" to row["id"], "name" to row["name"], "action" to (if (row.flag("id_taken") || row.flag("name_taken")) "skip" else "create").j(), "expected_version_id" to row["expected_version_id"]) }
    } }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) run { client ->
        val route = "api/v1/${kind.route}/export" + if (kind == OwuResourceKind.SKILLS) "?format=${if (zip) "zip" else "json"}" else if (kind == OwuResourceKind.FUNCTIONS) "?include_valves=true" else ""
        withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri)).use { client.download(route, it) } }
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        viewModel.emitSnackbar(context.getString(R.string.owu_export_saved))
    } }
    if (account?.canCreate(kind) == true) IconButton(enabled = !busy, onClick = { importer.launch(if (kind == OwuResourceKind.SKILLS) "*/*" else "application/json") }) { Icon(Icons.Rounded.Upload, stringResource(R.string.owu_package_import)) }
    Box {
        IconButton(enabled = !busy, onClick = { if (kind == OwuResourceKind.SKILLS) exportMenu = true else { zip = false; exporter.launch("OpenWebUI-${kind.route}.json") } }) { Icon(Icons.Rounded.Download, stringResource(R.string.owu_package_export)) }
        AgoraDropdownMenu(exportMenu, { exportMenu = false }) { listOf(false, true).forEach { archive -> AgoraDropdownMenuItem(text = { Text(if (archive) "ZIP" else "JSON") }, onClick = { zip = archive; exportMenu = false; exporter.launch("OpenWebUI-skills.${if (archive) "zip" else "json"}") }) } }
    }
    if (account?.role == "admin") IconButton(enabled = !busy, onClick = { urlOpen = true }) { Icon(Icons.Rounded.Link, stringResource(R.string.owu_install_url)) }
    if (urlOpen) AlertDialog(onDismissRequest = { if (!busy) urlOpen = false }, title = { Text(stringResource(R.string.owu_install_url)) }, text = { Column {
        OutlinedTextField(url, { url = it }, enabled = !busy, label = { Text("URL") }); error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    } }, confirmButton = { TextButton(enabled = !busy && url.isNotBlank(), onClick = { run { client ->
        val loaded = client.loadResourceUrl(kind, url.trim()); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        if (kind == OwuResourceKind.SKILLS) {
            uploads = listOf(Triple("skills.json", "application/json", loaded.toString().toByteArray(Charsets.UTF_8)))
            val preview = client.multipart("api/v1/skills/import/preview", uploads).jsonArray.map { it.jsonObject }
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; importClient = client; packages = preview; results = emptyList()
            decisions = preview.map { row -> jsonObject("id" to row["id"], "name" to row["name"], "action" to (if (row.flag("id_taken") || row.flag("name_taken")) "skip" else "create").j(), "expected_version_id" to row["expected_version_id"]) }
        } else draft(loaded.jsonObject)
        urlOpen = false
    } }) { Text(stringResource(R.string.owu_load_resource)) } }, dismissButton = { TextButton(enabled = !busy, onClick = { urlOpen = false }) { Text(stringResource(R.string.cancel)) } })
    if (packages.isNotEmpty()) {
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { if (!busy) { packages = emptyList(); uploads = emptyList() } }, contentAtTop = { scroll.value == 0 }, header = { Text(stringResource(R.string.owu_package_import), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge) }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                packages.forEachIndexed { index, row ->
                    val choice = decisions[index]
                    fun change(key: String, value: String) { decisions = decisions.mapIndexed { i, old -> if (i == index) JsonObject(old + (key to value.j())) else old } }
                    Text(row.string("name"), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(choice.string("id"), { change("id", it) }, enabled = !busy, label = { Text("ID") })
                    OutlinedTextField(choice.string("name"), { change("name", it) }, enabled = !busy, label = { Text(stringResource(R.string.skills_name)) })
                    Row { listOf("skip" to R.string.owu_skip_resource, "create" to R.string.owu_create, "replace" to R.string.owu_replace_resource).forEach { (action, label) ->
                        FilterChip(choice.string("action") == action, { change("action", action) }, enabled = !busy && (action != "replace" || kind != OwuResourceKind.SKILLS || row.flag("can_replace")), label = { Text(stringResource(label)) })
                    } }
                    if (row.flag("id_taken") || row.flag("name_taken")) Text(stringResource(R.string.owu_import_conflict), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(enabled = !busy, onClick = { run { client ->
                    check(client === importClient) { "OpenWebUI 连接已切换，请重新导入" }; results = emptyList()
                    if (kind == OwuResourceKind.SKILLS) {
                        val saved = client.multipart("api/v1/skills/import", uploads, mapOf("decisions" to JsonArray(decisions).toString())).jsonArray
                        results = saved.map { it.jsonObject.let { row -> "${row.string("id")}: ${row.string("status")} ${owuErrorText(row["error"])}" } }
                        decisions = decisions.mapIndexed { index, row -> if (saved.getOrNull(index)?.jsonObject?.string("status") in listOf("saved", "skipped")) JsonObject(row + ("action" to "skip".j())) else row }
                    } else packages.forEachIndexed { index, row ->
                        val choice = decisions[index]; if (choice.string("action") != "skip") {
                            try {
                                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                                val existing = if (choice.string("action") == "replace") client.resource(OwuResource(kind, choice)) else null
                                val form = JsonObject(row + ("id" to choice["id"]!!) + ("name" to choice["name"]!!))
                                val saved = client.saveAdvancedResource(kind, existing, form)
                                row.obj("valves").takeIf { it.isNotEmpty() }?.let { client.saveResourceValves(saved, false, it) }
                                results = results + "${saved.id}: ${context.getString(R.string.owu_import_saved)}"
                                decisions = decisions.mapIndexed { i, old -> if (i == index) JsonObject(old + ("action" to "skip".j())) else old }
                            } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { results = results + "${choice.string("id")}: ${failure.message}" }
                        }
                    }
                    check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; changed()
                } }) { Text(stringResource(R.string.owu_package_import)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                results.forEach { Text(it) }; error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        })
    }
}
