package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuResourceHistory(initial: OwuResource, viewModel: ChatViewModel, changed: suspend (OwuResource) -> Unit, dismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    var item by remember { mutableStateOf(initial) }
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    var diff by remember { mutableStateOf<JsonObject?>(null) }
    var fileDiff by remember { mutableStateOf<String?>(null) }
    var entry by remember { mutableStateOf<JsonObject?>(null) }
    var promotion by remember { mutableStateOf(false) }
    var deletion by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val binaryLabel = stringResource(R.string.owu_binary_file)
    fun run(action: suspend (OwuApi) -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { try { val client = checkNotNull(viewModel.openWebUi.api); action(client); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" } }
            catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { busy = false } }
    }
    suspend fun load(client: OwuApi) { val next = client.resourceHistory(item, page + 1).map { it.jsonObject }; check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; rows = (rows + next).distinctBy { it.string("id") }; page++; more = next.isNotEmpty() }
    LaunchedEffect(Unit) { run { client -> item = client.resource(item); load(client) } }
    LaunchedEffect(selected, target, item.raw.string("version_id")) {
        diff = null; fileDiff = null; entry = null
        selected?.let { version -> try {
            val client = checkNotNull(viewModel.openWebUi.api)
            val details = client.json(item.route("history/${owuResourceId(version)}")).jsonObject
            val comparison = client.resourceDiff(item, version, target ?: item.raw.string("version_id"))
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; entry = details; diff = comparison
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { Text(stringResource(R.string.owu_versions), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.name)
            rows.forEach { row -> Row {
                TextButton(enabled = !busy, onClick = { selected = row.string("id") }) { Text(row.string("id").take(7) + if (row.string("id") == item.raw.string("version_id")) " · " + stringResource(R.string.owu_current_version) else "") }
                Text(row.string("commit_message").ifBlank { row.obj("user").string("name") }, Modifier.weight(1f))
                FilterChip(target == row.string("id"), { target = row.string("id").takeUnless { target == it } }, label = { Text(stringResource(R.string.owu_compare_to)) })
            } }
            if (more) TextButton(enabled = !busy, onClick = { run(::load) }) { Text(stringResource(R.string.owu_load_more_files)) }
            entry?.let { Text(it.obj("snapshot").string("content"), maxLines = 12) }
            diff?.let { comparison ->
                Text(comparison.obj("metadata").takeIf { it.isNotEmpty() }?.toString().orEmpty(), style = MaterialTheme.typography.bodySmall)
                if (item.kind == OwuResourceKind.SKILLS) comparison.array("files").forEach { file ->
                    val row = file.jsonObject
                    TextButton(enabled = !busy, onClick = { run { client -> val result = client.resourceDiff(item, checkNotNull(selected), target ?: item.raw.string("version_id"), row.string("path")); fileDiff = if (result.flag("binary")) binaryLabel else result.string("diff").ifBlank { result.toString() } } }) { Text("${row.string("status")} · ${row.string("path")}") }
                } else Text(comparison.string("content_diff").ifBlank { comparison.toString() })
            }
            fileDiff?.let { Text(it) }
            if (selected != null && item.writable(account)) Row {
                TextButton(enabled = !busy && selected != item.raw.string("version_id"), onClick = { promotion = true }) { Text(stringResource(R.string.owu_use_version)) }
                TextButton(enabled = !busy && selected != item.raw.string("version_id"), onClick = { deletion = true }) { Text(stringResource(R.string.delete)) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    })
    if (promotion || deletion) AlertDialog(onDismissRequest = { promotion = false; deletion = false }, title = { Text(stringResource(if (promotion) R.string.owu_use_version else R.string.delete)) }, text = { Text(selected.orEmpty()) },
        confirmButton = { TextButton(enabled = !busy, onClick = { run { client ->
            if (promotion) { item = client.promoteResource(item, checkNotNull(selected)); changed(item) }
            else { check(client.json(item.route("history/${owuResourceId(checkNotNull(selected))}"), method = "DELETE") == JsonPrimitive(true)) { "OpenWebUI 未确认版本删除" }; rows = rows.filterNot { it.string("id") == selected }; selected = null }
            promotion = false; deletion = false
        } }) { Text(stringResource(if (promotion) R.string.owu_use_version else R.string.delete)) } }, dismissButton = { TextButton(onClick = { promotion = false; deletion = false }) { Text(stringResource(R.string.cancel)) } })
}

