package com.newoether.agora.ui.settings

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.chat.message.HtmlPreviewCodeContent
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.*

@Composable
internal fun OwuArtifactPage(owner: OwuCollaboration, initial: JsonObject, viewModel: ChatViewModel, close: () -> Unit) {
    var artifact by remember { mutableStateOf(initial) }
    var savedState by remember { mutableStateOf(JsonObject(emptyMap())) }
    var action by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var editor by remember { mutableStateOf<Pair<JsonObject, String>?>(null) }
    var preview by remember { mutableStateOf<Pair<JsonObject, String>?>(null) }
    var uploadTarget by remember { mutableStateOf<JsonObject?>(null) }
    val state = rememberWorkspaceState(owner)
    val context = LocalContext.current
    val id = initial.string("id")
    val connected by owner.socket.connected.collectAsState()
    suspend fun load() { artifact = owner.detail(OwuWorkspaceKind.ARTIFACTS, id); savedState = owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/state")).jsonObject }
    LaunchedEffect(Unit) { state.run { load() } }
    LaunchedEffect(connected) { if (connected) { owner.watch(OwuWorkspaceKind.ARTIFACTS, id, true); state.run { load() } } }
    DisposableEffect(owner, id) { onDispose { owner.watch(OwuWorkspaceKind.ARTIFACTS, id, false) } }
    LaunchedEffect(owner, id) { owner.socket.collaborationEvents.collectLatest { event ->
        val data = event.obj("data"); if (data.string("type").startsWith("artifact:") && data.obj("data").string("id") == id) { delay(250); state.run { load() } }
    } }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val original = uploadTarget
        if (uri != null && original != null) state.run {
            check(original.string("version_id") == artifact.string("version_id")) { "Artifact 版本已改变，请重新选择文件" }
            val file = withContext(Dispatchers.IO) {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(65536)
                    while (true) { val n = input.read(buffer); if (n < 0) break; require(out.size().toLong() + n <= 32L * 1024 * 1024) { "文件超过 32 MiB" }; out.write(buffer, 0, n) }; out.toByteArray()
                }
                Triple(name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
            }
            val result = owner.api.upload(file.first, file.second, file.third, process = false); owner.current()
            selected = jsonObject("path" to file.first.j(), "source" to "/api/v1/files/${result.string("id")}/content".j(), "original" to original); action = "upload-path"
        }
    }
    CollapsingSettingsLazyScaffold(title = artifact.workspaceTitle(), onBack = close, actions = {
        IconButton(enabled = !state.busy, onClick = { state.run { load() } }) { Icon(Icons.Rounded.Refresh, "刷新") }
        IconButton(onClick = { action = "artifact" }) { Icon(Icons.Rounded.MoreVert, "Artifact 操作") }
    }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            Text("版本 ${artifact.string("version_id").take(10)} · ${if (artifact.flag("write_access")) "可编辑" else "只读"}", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { preview = artifact to "index.html" }) { Text("预览") }
                OutlinedButton(onClick = { action = "history" }) { Text("历史") }
                if (artifact.flag("write_access")) TextButton(onClick = { editor = artifact to "" }) { Text("新建文件") }
            }
            if (artifact.flag("write_access")) TextButton(enabled = !state.busy, onClick = { uploadTarget = artifact; upload.launch("*/*") }) { Text("上传文件") }
        } }
        items(artifact.obj("data").array("files").workspaceRows(), key = { it.string("path") }) { file -> OwuValueRow(file.string("path"), "${file.number("size").toLong()} 字节 · ${file.string("content_type")}", !state.busy) { selected = file; action = "file" } }
        item { OwuFormSection("作品状态") {
            if (savedState.isEmpty()) Text("尚无保存状态") else savedState.forEach { (key, value) -> Text("$key: $value", maxLines = 4) }
            if (artifact.flag("write_access")) TextButton(onClick = { action = "state" }) { Text("修改状态值") }
        } }
    }
    editor?.let { (snapshot, path) -> OwuArtifactEditor(owner, snapshot, path, { artifact = it; load(); editor = null }) { editor = null } }
    preview?.let { (snapshot, path) -> OwuArtifactPreview(owner, snapshot, path) { preview = null } }
    when (action) {
        "artifact" -> OwuChoiceSheet("Artifact", buildList {
            add("history" to "历史版本")
            if (artifact.flag("write_access")) { add("rename" to "重命名"); add("access" to "权限") }
            if (artifact.string("user_id") == owner.bridge.account.value?.id || owner.bridge.account.value?.role == "admin") add("delete" to "删除作品")
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "artifact") action = null })
        "file" -> OwuChoiceSheet(selected!!.string("path"), buildList {
            if (selected!!.string("content_type") == "text/html") add("preview-file" to "预览页面")
            if (artifact.flag("write_access") && (selected!!.string("content_type").startsWith("text/") || selected!!.string("path").substringAfterLast('.') in setOf("js", "json", "css", "svg", "md", "ts", "jsx", "tsx"))) add("edit-file" to "编辑源文件")
            add("download-file" to "保存文件")
            if (artifact.flag("write_access") && selected!!.string("path") != "index.html") add("delete-file" to "删除文件")
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "file") action = null })
        "preview-file" -> LaunchedEffect(selected) { preview = artifact to selected!!.string("path"); action = null }
        "edit-file" -> LaunchedEffect(selected) { editor = artifact to selected!!.string("path"); action = null }
        "download-file" -> OwuArtifactDownload(owner, artifact, selected!!.string("path"), viewModel) { action = null }
        "delete-file" -> { val snapshot = remember { artifact }; val file = remember { selected!! }
            OwuMachineAction("删除文件", emptyMap(), submit = { artifact = owner.saveArtifact(snapshot, JsonArray(listOf(jsonObject("op" to "delete".j(), "path" to file.string("path").j())))); load(); null }, dismiss = { action = null })
        }
        "upload-path" -> OwuMachineAction("保存上传文件", mapOf("path" to selected!!.string("path")), mapOf("path" to "作品内路径"), submit = {
            artifact = owner.saveArtifact(selected!!.obj("original"), JsonArray(listOf(jsonObject("op" to "put".j(), "path" to it.getValue("path").j(), "source" to selected!!["source"])))); load(); null
        }, dismiss = { action = null })
        "rename" -> { val snapshot = remember { artifact }
            OwuMachineAction("保存名称", mapOf("title" to artifact.workspaceTitle()), mapOf("title" to "名称"), submit = { artifact = owner.saveArtifact(snapshot, JsonArray(emptyList()), it.getValue("title")); load(); null }, dismiss = { action = null })
        }
        "state" -> OwuMachineAction("保存状态", linkedMapOf("key" to "", "content" to "null"), mapOf("key" to "状态名称", "content" to "状态值（JSON，null 删除此项）"), submit = {
            val key = it.getValue("key").trim(); require(key.isNotBlank()) { "请输入状态名称" }
            owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/state/update"), jsonObject("changes" to jsonObject(key to wireJson.parseToJsonElement(it.getValue("content"))))); load(); null
        }, dismiss = { action = null })
        "history" -> OwuArtifactHistory(owner, artifact, { artifact = it; load() }, { version -> preview = version to "index.html" }) { action = null }
        "access" -> OwuPermissionsSheet(owner, OwuWorkspaceKind.ARTIFACTS, artifact, artifact.flag("write_access"), { load() }) { action = null }
        "delete" -> OwuWorkspaceDelete("作品", state, { owner.delete(OwuWorkspaceKind.ARTIFACTS, id); close() }) { action = null }
    }
}
@Composable
private fun OwuArtifactEditor(owner: OwuCollaboration, artifact: JsonObject, initialPath: String, saved: suspend (JsonObject) -> Unit, dismiss: () -> Unit) {
    var path by remember { mutableStateOf(initialPath) }
    var content by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(initialPath.isBlank()) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    LaunchedEffect(initialPath) { if (initialPath.isNotBlank()) state.run { content = owner.artifactFile(artifact, initialPath); loaded = true } }
    SmoothBottomSheet(onDismissRequest = { if (!state.busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("编辑文件", dismiss, !state.busy) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(path, { path = it }, enabled = initialPath.isBlank() && !state.busy, label = { Text("作品内路径") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(content, { content = it }, minLines = 12, enabled = loaded && !state.busy, modifier = Modifier.fillMaxWidth())
            if (loaded && path.endsWith(".html")) HtmlPreviewCodeContent(content, "html", true, false, source = { Text(content) })
            OwuWorkspaceStatus(state)
            Button(enabled = loaded && !state.busy && path.isNotBlank(), onClick = { state.run {
                require(content.length <= 2 * 1024 * 1024) { "源文件超过 2 MiB" }
                val result = owner.saveArtifact(artifact, JsonArray(listOf(jsonObject("op" to "put".j(), "path" to path.j(), "content" to content.j()))))
                saved(result)
            } }, modifier = Modifier.fillMaxWidth()) { Text("保存文件") }
        }
    })
}
@Composable
private fun OwuArtifactHistory(owner: OwuCollaboration, initial: JsonObject, changed: suspend (JsonObject) -> Unit, preview: (JsonObject) -> Unit, dismiss: () -> Unit) {
    var artifact by remember { mutableStateOf(initial) }
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    val id = initial.string("id")
    suspend fun load() { val next = owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/history?page=${page + 1}")).workspaceRows(); rows = (rows + next).distinctBy { it.string("id") }; page++; more = next.isNotEmpty() }
    LaunchedEffect(Unit) { state.run { load() } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("版本历史", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            selected?.let { version ->
                OwuFormSection(version.string("commit_message").ifBlank { "版本 ${version.string("id").take(10)}" }) {
                    version.obj("data").array("files").workspaceRows().forEach { Text(it.string("path")) }
                    TextButton(onClick = { preview(JsonObject(artifact + ("version_id" to version["id"]!!) + ("data" to version.obj("data")))) }) { Text("预览此版本") }
                    if (artifact.flag("write_access")) Button(enabled = !state.busy && version.string("id") != artifact.string("version_id"), onClick = { state.run {
                        artifact = owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/update/version"), jsonObject("version_id" to version["id"], "expected_version_id" to artifact["version_id"])).jsonObject
                        changed(artifact)
                    } }) { Text("恢复此版本") }
                }
            }
            rows.forEach { version -> OwuValueRow(version.string("commit_message").ifBlank { version.string("id").take(10) }, version.string("created_at"), !state.busy) { state.run { selected = owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/history/${owuSegment(version.string("id"))}")).jsonObject } } }
            if (more) TextButton(enabled = !state.busy, onClick = { state.run { load() } }) { Text("加载更多") }
            if (rows.isEmpty() && !state.busy) Text("暂无版本历史")
        }
    })
}
@Composable
private fun OwuArtifactDownload(owner: OwuCollaboration, artifact: JsonObject, path: String, viewModel: ChatViewModel, dismiss: () -> Unit) {
    val context = LocalContext.current
    val state = rememberWorkspaceState(owner)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) dismiss() else state.run { val bytes = owner.artifactBytes(artifact, path, 32 * 1024 * 1024); withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) } }; owner.current(); viewModel.emitSnackbar("文件已保存"); dismiss() }
    }
    LaunchedEffect(Unit) { launcher.launch(path.substringAfterLast('/')) }
    SmoothBottomSheet(onDismissRequest = dismiss, header = { OwuSheetHeader("保存文件", dismiss) }, content = { Column(Modifier.padding(16.dp)) { OwuWorkspaceStatus(state) } })
}
