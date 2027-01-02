package com.newoether.agora.ui.settings

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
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
internal fun OwuKnowledgeBrowser(item: OwuChoice, writable: Boolean, viewModel: ChatViewModel, onAtTop: (Boolean) -> Unit = {}, onBusy: (Boolean) -> Unit = {}) {
    val account by viewModel.openWebUi.account.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var directory by remember(item.id, account) { mutableStateOf<String?>(null) }
    var query by remember(item.id, account) { mutableStateOf("") }
    var listing by remember(item.id, account) { mutableStateOf(JsonObject(emptyMap())) }
    var page by remember(item.id, account) { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var showingResults by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val atTop by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 } }
    LaunchedEffect(atTop) { onAtTop(atTop) }
    LaunchedEffect(busy) { onBusy(busy) }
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
        loading = true; error = null
        try { delay(300); refresh(checkNotNull(viewModel.openWebUi.api)); list.scrollToItem(0) }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
        finally { loading = false }
    }
    val files = listing.array("items").mapNotNull { it as? JsonObject }
    val dirs = listing.array("directories").mapNotNull { it as? JsonObject }
    val crumbs = listing.array("breadcrumbs").mapNotNull { it as? JsonObject }
    LaunchedEffect(item.id, account, directory, query) {
        while (isActive) {
            delay(3000)
            if (!busy && !loading && listing.array("items").any { (it as? JsonObject)?.obj("data")?.string("status") in listOf("pending", "processing") }) {
                try { refresh(checkNotNull(viewModel.openWebUi.api)) }
                catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
            }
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
    fun acceptUpload(uris: List<android.net.Uri>) {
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
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { acceptUpload(it) }
    val replacementUpload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { acceptUpload(listOfNotNull(it)) }
    fun openFile(file: JsonObject) { run { client ->
        val bytes = client.file(file.string("id"))
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        val cached = withContext(Dispatchers.IO) { File.createTempFile("OWU-", "-" + file.string("filename").substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_"), File(context.cacheDir, "shared").apply { mkdirs() }).also { it.writeBytes(bytes) } }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", cached)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.obj("meta").string("content_type").ifBlank { "application/octet-stream" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), file.string("filename")))
    } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(query, { query = it }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text(stringResource(R.string.owu_search_files)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(enabled = !busy, onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.options)) }
                AgoraDropdownMenu(menu, { menu = false }) {
                    if (writable) {
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_batch_upload)) }, leadingIcon = { Icon(Icons.Rounded.Upload, null) }, onClick = { menu = false; upload.launch("*/*") })
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_new_directory)) }, leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) }, onClick = { menu = false; dirEditor = JsonObject(emptyMap()) })
                    }
                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.retry)) }, onClick = { menu = false; run { refresh(it) } })
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !busy, onClick = { directory = null }) { Text(stringResource(R.string.owu_root_directory)) }
            crumbs.forEach { crumb -> TextButton(enabled = !busy, onClick = { directory = crumb.string("id") }) { Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp)); Text(crumb.string("name"), maxLines = 1) } }
        }
        if (busy || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = smoothSheetBottomPadding())) {
            error?.let { message -> item { OwuStatusCard(message, true) { run { refresh(it) } }; Spacer(Modifier.height(16.dp)) } }
            if (results.isNotEmpty()) item { SettingsGroup(title = "", items = listOf({ OwuValueRow(stringResource(R.string.owu_ui_upload_results), stringResource(R.string.owu_ui_results_count, results.size)) { showingResults = true } })); Spacer(Modifier.height(16.dp)) }
            if (!loading && dirs.isEmpty() && files.isEmpty() && error == null) item { OwuStatusCard(stringResource(if (query.isBlank()) R.string.owu_ui_empty_directory else R.string.owu_ui_no_results)) }
            dirs.forEachIndexed { index, dir -> item(key = "dir:${dir.string("id")}") {
                SettingsGroupRow(index, dirs.size + files.size) { SettingsItem(headlineContent = { Text(dir.string("name"), maxLines = 2, overflow = TextOverflow.Ellipsis) }, leadingContent = { Icon(Icons.Rounded.Folder, null) },
                    modifier = Modifier.heightIn(min = 64.dp).clickable(enabled = !busy && !loading) { directory = dir.string("id") }, trailingContent = {
                        if (writable) Box {
                            var menu by remember { mutableStateOf(false) }
                            IconButton(enabled = !busy, onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.options)) }
                            AgoraDropdownMenu(menu, { menu = false }) {
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_edit)) }, onClick = { menu = false; dirEditor = dir })
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deletingDir = dir })
                            }
                        } else Icon(Icons.Rounded.ChevronRight, null)
                    }) }
            } }
            files.forEachIndexed { index, file -> item(key = "file:${file.string("id")}") {
                val id = file.string("id"); val data = file.obj("data"); val state = data.string("status")
                SettingsGroupRow(dirs.size + index, dirs.size + files.size) { SettingsItem(
                    headlineContent = { Text(file.string("filename").ifBlank { file.obj("meta").string("name") }.ifBlank { id }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(when (state) { "completed" -> stringResource(R.string.owu_index_completed); "failed" -> data.string("error").ifBlank { stringResource(R.string.owu_index_failed) }; "processing", "pending" -> stringResource(R.string.owu_index_processing); else -> stringResource(R.string.owu_index_unknown) }, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                    leadingContent = { Icon(Icons.Rounded.Description, null) }, modifier = Modifier.clickable(enabled = !busy && !loading) { openFile(file) }, trailingContent = { Box {
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.options)) }
                        AgoraDropdownMenu(menu, { menu = false }) {
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_open_file)) }, onClick = { menu = false; openFile(file) })
                            if (writable) {
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_replace_file)) }, onClick = { menu = false; replacement = file; replacementUpload.launch("*/*") })
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_reindex_file)) }, onClick = { menu = false; run { it.reindexKnowledgeFile(item.id, id); refresh(it) } })
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_move_file)) }, onClick = { menu = false; moving = file })
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deletingFile = file })
                            }
                        }
                    } }) }
            } }
            if (files.size < ((listing["total"] as? JsonPrimitive)?.intOrNull ?: 0)) item { TextButton(enabled = !busy && !loading, onClick = { run { refresh(it, true) } }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.owu_load_more_files)) } }
        }
    }
    if (showingResults) {
        val resultList = rememberLazyListState()
        SmoothBottomSheet(onDismissRequest = { showingResults = false }, contentAtTop = { resultList.firstVisibleItemIndex == 0 && resultList.firstVisibleItemScrollOffset == 0 }, header = { OwuSheetHeader(stringResource(R.string.owu_ui_upload_results), { showingResults = false }) }, content = {
            LazyColumn(state = resultList, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) { results.forEach { result -> item { OwuStatusCard(result) } } }
        })
    }
    dirEditor?.let { dir ->
        var name by remember(dir) { mutableStateOf(dir.string("name")) }
        val existing = dir.string("id").takeIf(String::isNotBlank)
        var parent by remember(dir) { mutableStateOf(if (existing != null) dir.string("parent_id").takeIf(String::isNotBlank) else directory) }
        var chooseParent by remember { mutableStateOf(false) }
        val commit = rememberOwuDirectSave(viewModel, "knowledge-dir:${item.id}:$existing", name to parent, existing != null && name.isNotBlank()) { (name, parent) ->
            val client = checkNotNull(viewModel.openWebUi.api); client.knowledgeDirectory(item.id, existing, name, parent); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; refresh(client)
        }
        val close = { commit(); dirEditor = null }
        SmoothBottomSheet(onDismissRequest = close, contentAtTop = { true }, header = {
            OwuSheetHeader(stringResource(if (existing == null) R.string.owu_new_directory else R.string.owu_ui_edit_directory), close) {
                if (existing == null) TextButton(enabled = name.isNotBlank() && !busy, onClick = { run { client -> client.knowledgeDirectory(item.id, null, name, parent); dirEditor = null; refresh(client) } }) { Text(stringResource(R.string.owu_create)) }
            }
        }, content = {
            SettingsGroupColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding())) {
                OwuFormSection("") { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.skills_name)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) }
                SettingsGroup(title = "", items = listOf({ OwuValueRow(stringResource(R.string.owu_ui_parent_directory), (crumbs + dirs).firstOrNull { it.string("id") == parent }?.string("name") ?: parent ?: stringResource(R.string.owu_root_directory)) { chooseParent = true } }))
                OwuSaveStatus(viewModel, "knowledge-dir:${item.id}:$existing")
                error?.let { OwuStatusCard(it, true) }
            }
        })
        if (chooseParent) OwuKnowledgeDirectoryPicker(item.id, viewModel, existing, { parent = it }) { chooseParent = false }
    }
    deletingDir?.let { dir -> AlertDialog(onDismissRequest = { if (!busy) deletingDir = null }, title = { Text(stringResource(R.string.delete)) }, text = { Text(stringResource(R.string.owu_delete_directory_notice, dir.string("name"))) },
        confirmButton = { TextButton(enabled = !busy, onClick = { run { it.deleteKnowledgeDirectory(item.id, dir.string("id")); deletingDir = null; refresh(it) } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { deletingDir = null }) { Text(stringResource(R.string.cancel)) } }) }
    deletingFile?.let { file -> AlertDialog(onDismissRequest = { if (!busy) deletingFile = null }, title = { Text(stringResource(R.string.delete)) }, text = { Text(file.string("filename")) },
        confirmButton = { TextButton(enabled = !busy, onClick = { run { it.changeKnowledgeFile(item.id, file.string("id"), false); deletingFile = null; refresh(it); viewModel.openWebUi.refreshKnowledge() } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { deletingFile = null }) { Text(stringResource(R.string.cancel)) } }) }
    moving?.let { file -> OwuKnowledgeDirectoryPicker(item.id, viewModel, onSelect = { target -> run { it.moveKnowledgeFile(item.id, file.string("id"), target); moving = null; refresh(it) } }) { moving = null } }
}
