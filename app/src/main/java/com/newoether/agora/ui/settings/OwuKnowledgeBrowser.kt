package com.newoether.agora.ui.settings

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File

@Composable
internal fun OwuKnowledgeBrowser(item: OwuChoice, writable: Boolean, viewModel: ChatViewModel) {
    val account by viewModel.openWebUi.account.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var directory by remember(item.id, account) { mutableStateOf<String?>(null) }
    var query by remember(item.id, account) { mutableStateOf("") }
    var listing by remember(item.id, account) { mutableStateOf(JsonObject(emptyMap())) }
    var page by remember(item.id, account) { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember(item.id, account) { mutableStateOf<List<String>>(emptyList()) }
    var replacement by remember { mutableStateOf<JsonObject?>(null) }
    var dirEditor by remember { mutableStateOf<JsonObject?>(null) }
    var deletingDir by remember { mutableStateOf<JsonObject?>(null) }
    var moving by remember { mutableStateOf<JsonObject?>(null) }
    var deletingFile by remember { mutableStateOf<JsonObject?>(null) }
    suspend fun refresh(client: OwuApi, append: Boolean = false) {
        val expected = directory; val expectedQuery = query
        val nextPage = if (append) page + 1 else 1
        val loaded = client.knowledgeFiles(item.id, expected, expectedQuery, nextPage)
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        if (directory != expected || query != expectedQuery) return
        listing = if (append) JsonObject(loaded + ("items" to JsonArray((listing.array("items") + loaded.array("items")).distinctBy { (it as? JsonObject)?.string("id") }))) else loaded
        page = nextPage
    }
    fun run(action: suspend (OwuApi) -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { val client = checkNotNull(viewModel.openWebUi.api); check(account == viewModel.openWebUi.account.value) { "OpenWebUI 连接已切换" }; action(client) }
            catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(item.id, account, directory, query) {
        listing = JsonObject(emptyMap()); delay(300)
        try { refresh(checkNotNull(viewModel.openWebUi.api)) }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    }
    val files = listing.array("items").mapNotNull { it as? JsonObject }
    val dirs = listing.array("directories").mapNotNull { it as? JsonObject }
    val crumbs = listing.array("breadcrumbs").mapNotNull { it as? JsonObject }
    LaunchedEffect(files, busy) {
        if (!busy && files.any { it.obj("data").string("status") in listOf("pending", "processing") }) {
            delay(3000)
            try { refresh(checkNotNull(viewModel.openWebUi.api)) }
            catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
        }
    }
    suspend fun payload(uri: android.net.Uri): Triple<String, String, ByteArray> = withContext(Dispatchers.IO) {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "document"
        val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; require(output.size().toLong() + n <= 32L * 1024 * 1024) { "文件不能超过 32 MiB" }; output.write(buffer, 0, n) }; output.toByteArray()
        }
        Triple(name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val old = replacement; replacement = null
        val targetDir = old?.string("directory_id")?.takeIf(String::isNotBlank) ?: directory
        if (uris.isNotEmpty()) run { client ->
            results = emptyList()
            val uploaded = mutableListOf<Pair<String, String>>()
            for (uri in if (old != null) uris.take(1) else uris) {
                var name = uri.lastPathSegment.orEmpty()
                try {
                    val data = payload(uri); name = data.first
                    check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                    val file = client.upload(data.first, data.second, data.third)
                    check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                    check(file.string("id").isNotBlank()) { "OpenWebUI 未确认文件上传" }
                    check(file.obj("data").string("status") != "failed") { file.obj("data").string("error").ifBlank { "文件处理失败" } }
                    uploaded += name to file.string("id")
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { results = results + "$name: ${failure.message}" }
            }
            if (uploaded.isNotEmpty()) {
                try {
                    val linked = client.addKnowledgeFiles(item.id, uploaded.map { it.second }, targetDir)
                    val confirmed = linked.array("files").mapNotNull { (it as? JsonObject)?.string("id") }.toSet()
                    linked.obj("warnings").array("errors").forEach { results = results + ((it as? JsonPrimitive)?.content ?: it.toString()) }
                    check(old == null || uploaded.all { it.second in confirmed }) { "替换文件未完成索引，原文件已保留" }
                    // Never remove the existing file until the replacement has been indexed and linked.
                    if (old != null) client.changeKnowledgeFile(item.id, old.string("id"), false)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { results = results + failure.message.orEmpty() }
                val visible = mutableListOf<JsonObject>(); var p = 1
                while (true) {
                    val loaded = client.knowledgeFiles(item.id, targetDir, "", p++)
                    val rows = loaded.array("items").mapNotNull { it as? JsonObject }.filter { row -> visible.none { it.string("id") == row.string("id") } }
                    if (rows.isEmpty()) break
                    visible += rows
                }
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                uploaded.forEach { (name, id) ->
                    val row = visible.firstOrNull { it.string("id") == id }
                    val state = row?.obj("data")?.string("status").orEmpty()
                    results = results + ("$name: " + when { row == null -> "未确认加入知识库"; state == "failed" -> row.obj("data").string("error").ifBlank { "索引失败" }; state == "completed" -> "已索引"; else -> "${state.ifBlank { "已加入，索引状态未知" }}" })
                }
            }
            refresh(client); viewModel.openWebUi.refreshKnowledge()
        }
    }
    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.owu_search_files)) }, modifier = Modifier.fillMaxWidth())
    Row {
        TextButton(onClick = { directory = null }) { Text(stringResource(R.string.owu_root_directory)) }
        crumbs.forEach { crumb -> TextButton(onClick = { directory = crumb.string("id") }) { Text(crumb.string("name")) } }
        IconButton(enabled = !busy, onClick = { run { refresh(it) } }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.retry)) }
    }
    if (writable) Row {
        TextButton(enabled = !busy, onClick = { upload.launch("*/*") }) { Text(stringResource(R.string.owu_batch_upload)) }
        TextButton(enabled = !busy, onClick = { dirEditor = JsonObject(emptyMap()) }) { Text(stringResource(R.string.owu_new_directory)) }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    SettingsGroup(title = "", items = buildList {
        dirs.forEach { dir -> add {
            SettingsItem(headlineContent = { Text(dir.string("name")) }, leadingContent = { Icon(Icons.Rounded.Folder, null) }, modifier = Modifier.clickable(enabled = !busy) { directory = dir.string("id") },
                trailingContent = { if (writable) Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, null) }
                    AgoraDropdownMenu(menu, { menu = false }) {
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_edit)) }, onClick = { menu = false; dirEditor = dir })
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deletingDir = dir })
                    }
                } })
        } }
        files.forEach { file -> add {
            val id = file.string("id"); val data = file.obj("data"); val state = data.string("status")
            SettingsItem(headlineContent = { Text(file.string("filename").ifBlank { file.obj("meta").string("name") }.ifBlank { id }, maxLines = 2) },
                supportingContent = { Text(when (state) { "completed" -> stringResource(R.string.owu_index_completed); "failed" -> data.string("error").ifBlank { stringResource(R.string.owu_index_failed) }; "processing", "pending" -> stringResource(R.string.owu_index_processing); else -> stringResource(R.string.owu_index_unknown) }, color = if (state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                leadingContent = { Icon(Icons.Rounded.Description, null) }, trailingContent = { Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Rounded.MoreVert, null) }
                    AgoraDropdownMenu(menu, { menu = false }) {
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_open_file)) }, onClick = { menu = false; run { client ->
                            val bytes = client.file(id)
                            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                            val cached = withContext(Dispatchers.IO) { File.createTempFile("OWU-", "-" + file.string("filename").substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_"), File(context.cacheDir, "shared").apply { mkdirs() }).also { it.writeBytes(bytes) } }
                            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", cached)
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.obj("meta").string("content_type").ifBlank { "application/octet-stream" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), file.string("filename")))
                        } })
                        if (writable) {
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_replace_file)) }, onClick = { menu = false; replacement = file; upload.launch("*/*") })
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_reindex_file)) }, onClick = { menu = false; run { it.reindexKnowledgeFile(item.id, id); refresh(it) } })
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_move_file)) }, onClick = { menu = false; moving = file })
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deletingFile = file })
                        }
                    }
                } })
        } }
    })
    if (files.size < ((listing["total"] as? JsonPrimitive)?.intOrNull ?: 0)) TextButton(enabled = !busy, onClick = { run { refresh(it, true) } }) { Text(stringResource(R.string.owu_load_more_files)) }
    results.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    dirEditor?.let { dir ->
        var name by remember(dir) { mutableStateOf(dir.string("name")) }
        var parent by remember(dir) { mutableStateOf(dir.string("parent_id").takeIf(String::isNotBlank) ?: directory) }
        val existing = dir.string("id").takeIf(String::isNotBlank)
        val commit = rememberOwuDirectSave(viewModel, "knowledge-dir:${item.id}:$existing", name to parent, existing != null && name.isNotBlank()) { (name, parent) ->
            val client = checkNotNull(viewModel.openWebUi.api); client.knowledgeDirectory(item.id, existing, name, parent); refresh(client)
        }
        AlertDialog(onDismissRequest = { commit(); dirEditor = null }, title = { Text(stringResource(R.string.owu_new_directory)) }, text = { Column {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.skills_name)) })
            TextButton(onClick = { parent = null }) { Text(stringResource(R.string.owu_root_directory)) }
            (crumbs + dirs).filter { it.string("id") != existing }.distinctBy { it.string("id") }.forEach { target -> FilterChip(parent == target.string("id"), { parent = target.string("id") }, label = { Text(target.string("name")) }) }
        } }, confirmButton = { TextButton(enabled = name.isNotBlank() && !busy, onClick = {
            if (existing != null) { commit(); dirEditor = null } else run { client -> client.knowledgeDirectory(item.id, null, name, parent); dirEditor = null; refresh(client) }
        }) { Text(stringResource(if (existing == null) R.string.owu_create else R.string.owu_close)) } })
    }
    deletingDir?.let { dir -> AlertDialog(onDismissRequest = { deletingDir = null }, title = { Text(stringResource(R.string.delete)) }, text = { Text(stringResource(R.string.owu_delete_directory_notice, dir.string("name"))) },
        confirmButton = { TextButton(enabled = !busy, onClick = { run { it.deleteKnowledgeDirectory(item.id, dir.string("id")); deletingDir = null; refresh(it) } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { deletingDir = null }) { Text(stringResource(R.string.cancel)) } }) }
    deletingFile?.let { file -> AlertDialog(onDismissRequest = { deletingFile = null }, title = { Text(stringResource(R.string.delete)) }, text = { Text(file.string("filename")) },
        confirmButton = { TextButton(enabled = !busy, onClick = { run { it.changeKnowledgeFile(item.id, file.string("id"), false); deletingFile = null; refresh(it); viewModel.openWebUi.refreshKnowledge() } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { deletingFile = null }) { Text(stringResource(R.string.cancel)) } }) }
    moving?.let { file -> AlertDialog(onDismissRequest = { moving = null }, title = { Text(stringResource(R.string.owu_move_file)) }, text = { Column {
        TextButton(enabled = !busy, onClick = { run { it.moveKnowledgeFile(item.id, file.string("id"), null); moving = null; refresh(it) } }) { Text(stringResource(R.string.owu_root_directory)) }
        (crumbs + dirs).distinctBy { it.string("id") }.forEach { target -> TextButton(enabled = !busy, onClick = { run { it.moveKnowledgeFile(item.id, file.string("id"), target.string("id")); moving = null; refresh(it) } }) { Text(target.string("name")) } }
    } }, confirmButton = { TextButton(onClick = { moving = null }) { Text(stringResource(R.string.owu_close)) } }) }
}
