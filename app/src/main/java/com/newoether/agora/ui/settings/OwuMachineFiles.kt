package com.newoether.agora.ui.settings

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File

@Composable
internal fun OwuMachineFiles(target: OwuMachineTarget, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var root by remember { mutableStateOf<OwuMachineDirectory?>(null) }
    var path by remember { mutableStateOf("") }
    var listing by remember { mutableStateOf<JsonObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var downloadPath by remember { mutableStateOf<String?>(null) }
    var archivePath by remember { mutableStateOf<String?>(null) }
    var uploadDirectory by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    fun work(block: suspend () -> Unit) { busy = true; error = null; scope.launch {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "文件操作失败" } finally { busy = false }
    } }
    val download = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val fixed = downloadPath; val archived = archivePath; downloadPath = null; archivePath = null
        if (uri != null && (fixed != null || archived != null)) work { checkNotNull(context.contentResolver.openOutputStream(uri)).use { if (archived != null) target.archive(listOf(archived), it) else target.download(fixed!!, it) } }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val directory = uploadDirectory; uploadDirectory = null
        if (uri != null && directory != null) work {
            val file = File.createTempFile("owu-machine-", ".upload", context.cacheDir)
            try {
                var name = "upload"
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor -> if (cursor.moveToFirst()) name = cursor.getString(0) }
                withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openInputStream(uri)).use { input -> file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024); var total = 0L
                    while (true) { ensureActive(); val count = input.read(buffer); if (count < 0) break; total += count; require(total <= 256L * 1024 * 1024) { "单文件上传上限为 256 MiB" }; output.write(buffer, 0, count) }
                } } }
                target.upload(directory, file, name, context.contentResolver.getType(uri) ?: "application/octet-stream"); reload++
            } finally { file.delete() }
        }
    }
    LaunchedEffect(path, reload, searchMode, search) {
        error = null; listing = null
        try {
            val current = root ?: OwuMachineDirectory.parse(target.json("files/cwd").jsonObject).also { root = it }
            if (path.isBlank()) { path = current.initialPath(""); return@LaunchedEffect }
            if (searchMode && search.isNotBlank()) {
                delay(350); target.checkCurrent()
                listing = target.api.json(target.api.query(target.route("files/search"), "query" to search, "path" to path, "type" to "any", "limit" to "100", "show_hidden" to "true")).jsonObject
                target.checkCurrent()
            } else listing = target.files(path)
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    }
    val entries = listing?.array(if (searchMode && search.isNotBlank()) "results" else "entries").orEmpty().mapNotNull { it as? JsonObject }.sortedWith(compareBy<JsonObject> { it.string("type") != "directory" }.thenBy { it.string("name").lowercase() })
    val writable = (listing?.get("writable") as? JsonPrimitive)?.booleanOrNull != false
    fun entryPath(entry: JsonObject): String = entry.string("path").ifBlank { path.trimEnd('/') + "/" + entry.string("name") }
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }, header = {
        OwuSheetHeader("远端文件", dismiss, !busy) { IconButton(enabled = !busy, onClick = { searchMode = !searchMode }) { Icon(Icons.Rounded.Search, "搜索文件") } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(enabled = !busy && root?.parent(path) != null, onClick = { root?.parent(path)?.let { path = it; search = "" } }) { Icon(Icons.Rounded.ArrowUpward, "上级目录") }
            TextButton(enabled = !busy, onClick = { action = "path" }, modifier = Modifier.weight(1f)) { Text(path, maxLines = 2) }
            IconButton(enabled = !busy, onClick = { reload++ }) { Icon(Icons.Rounded.Refresh, "刷新") }
            IconButton(enabled = !busy && writable, onClick = { action = "create" }) { Icon(Icons.Rounded.Add, "新建与上传") }
        }
        if (searchMode) OutlinedTextField(search, { search = it }, placeholder = { Text("搜索当前目录") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    }, content = {
        LazyColumn(state = list, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { item { OwuStatusCard(it, true) { reload++ } } }
            if (busy || listing == null && error == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (listing != null && entries.isEmpty()) item { OwuStatusCard(if (search.isBlank()) "此目录为空" else "没有搜索结果") }
            items(entries, key = { entryPath(it) }) { entry ->
                SettingsItem(headlineContent = { Text(entry.string("name").ifBlank { entryPath(entry) }) },
                    supportingContent = { Text(listOf(entry.string("type"), entry["size"]?.toString()?.let { "$it 字节" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")) },
                    leadingContent = { Icon(if (entry.string("type") == "directory") Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile, null) },
                    trailingContent = { IconButton(enabled = !busy, onClick = { selected = entry; action = "entry" }) { Icon(Icons.Rounded.MoreVert, "文件操作") } },
                    modifier = Modifier.clickable(enabled = !busy) { if (entry.string("type") == "directory") { path = entryPath(entry); search = "" } else { selected = entry; action = "read" } })
            }
        }
    })
    when (action) {
        "create" -> OwuChoiceSheet("新建与上传", listOf("mkdir" to "新建目录", "new-file" to "新建文本文件", "upload" to "上传文件"), emptySet(), onSelect = { if (it == "upload") { uploadDirectory = path; upload.launch(arrayOf("*/*")); action = null } else action = it }, dismiss = { if (action == "create") action = null })
        "entry" -> OwuChoiceSheet(selected?.string("name").orEmpty(), buildList {
            if (selected?.string("type") != "directory") { add("read" to "查看 / 编辑文本"); add("download" to "下载文件") }
            add("archive" to "下载 ZIP 归档")
            if (writable) { add("move" to "移动 / 重命名"); if (selected?.string("type") != "directory") add("copy" to "复制文件"); add("delete" to "删除") }
        }, emptySet(), onSelect = { if (it == "download" || it == "archive") { if (it == "archive") { archivePath = selected?.let(::entryPath); download.launch((selected?.string("name") ?: "files") + ".zip") } else { downloadPath = selected?.let(::entryPath); download.launch(selected?.string("name") ?: "file") }; action = null } else action = it }, dismiss = { if (action == "entry") action = null })
        "read" -> selected?.let { entry -> OwuRemoteText(target, entryPath(entry), writable) { action = null; reload++ } }
        "path", "mkdir", "new-file", "move", "copy", "delete" -> {
            val current = action!!; val source = selected?.let(::entryPath).orEmpty()
            val title = when (current) { "path" -> "打开目录"; "mkdir" -> "新建目录"; "new-file" -> "新建文件"; "move" -> "移动 / 重命名"; "copy" -> "复制文件"; else -> "删除文件" }
            OwuMachineAction(title, when (current) { "delete" -> emptyMap(); "new-file" -> linkedMapOf("path" to "$path/", "content" to ""); "move", "copy" -> mapOf("destination" to source); else -> mapOf("path" to if (current == "path") path else "$path/") },
                mapOf("path" to "完整路径", "destination" to "目标完整路径", "content" to "内容"), warning = if (current == "delete") "删除 $source；目录删除可能包含其全部内容。" else null,
                submit = { values -> when (current) {
                    "path" -> { val next = values.getValue("path"); require(root?.contains(next) == true) { "路径超出机器根目录" }; path = next; search = "" }
                    "delete" -> target.delete(source)
                    "move" -> target.json("files/move", jsonObject("source" to source.j(), "destination" to values.getValue("destination").j()))
                    "copy" -> {
                        val destination = values.getValue("destination"); require(destination != source && root?.contains(destination) == true) { "请选择机器内不同的目标文件路径" }
                        val cached = File.createTempFile("owu-copy-", ".file", context.cacheDir)
                        try { cached.outputStream().use { output -> target.download(source, object : java.io.FilterOutputStream(output) {
                            var total = 0L
                            override fun write(bytes: ByteArray, offset: Int, length: Int) { total += length; require(total <= 256L * 1024 * 1024) { "复制文件上限为 256 MiB" }; out.write(bytes, offset, length) }
                        }) }; target.upload(destination.substringBeforeLast('/').ifBlank { "/" }, cached, destination.substringAfterLast('/'), "application/octet-stream") }
                        finally { cached.delete() }
                    }
                    else -> target.json(if (current == "mkdir") "files/mkdir" else "files/write", machineFields(values))
                }; reload++; null }, dismiss = { action = null })
        }
    }
}

@Composable
private fun OwuRemoteText(target: OwuMachineTarget, path: String, writable: Boolean, dismiss: () -> Unit) {
    var content by remember { mutableStateOf<String?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) { try { content = target.read(path) } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    if (content != null) OwuMachineAction(if (writable) "保存文件" else "查看文件", mapOf("content" to content!!), mapOf("content" to path),
        warning = "保存会覆盖远端文件，请确认内容。", submit = { fields -> if (writable) target.json("files/write", jsonObject("path" to path.j(), "content" to fields.getValue("content").j())); null }, dismiss = dismiss)
    else SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { true }, header = { OwuSheetHeader("读取文件", dismiss) }, content = {
        Column(Modifier.padding(16.dp)) { if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else OwuStatusCard(error!!, true) { error = null; retry++ } }
    })
}
