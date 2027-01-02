package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuWorkspaceMarkdown(text: String) { if (text.isNotBlank()) Markdown(text) }
@Composable
internal fun OwuPermissionsSheet(owner: OwuCollaboration, kind: OwuWorkspaceKind, initial: JsonObject, allowed: Boolean,
    refresh: suspend () -> Unit, dismiss: () -> Unit) {
    var row by remember { mutableStateOf(initial) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("权限", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            OwuWorkspacePermissions(owner, kind, row, allowed, state) { row = owner.detail(kind, row.string("id")); refresh() }
        }
    })
}
@Composable
internal fun OwuChannelCreate(owner: OwuCollaboration, admin: Boolean, created: (JsonObject) -> Unit, dismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(if (admin) "channel" else "group") }
    var people by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var picker by remember { mutableStateOf(false) }
    var isPrivate by remember { mutableStateOf(true) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { if (!state.busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("新建频道", dismiss, !state.busy) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OwuWorkspaceChips(buildList { if (admin) add("channel" to "频道"); add("group" to "群组"); add("dm" to "私信") }, type, !state.busy) { type = it }
            if (type != "dm") OutlinedTextField(name, { name = it }, label = { Text("名称") }, enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            if (type == "channel") OwuToggleRow("私密频道", isPrivate, !state.busy) { isPrivate = it }
            if (type != "channel") {
                people.forEach { person -> InputChip(false, { people = people.filterNot { it == person } }, label = { Text(person.string("name") + " ×") }, enabled = !state.busy) }
                OutlinedButton(enabled = !state.busy, onClick = { picker = true }) { Text("添加成员") }
            }
            OwuWorkspaceStatus(state)
            Button(enabled = !state.busy && (type == "dm" && people.isNotEmpty() || type != "dm" && name.isNotBlank()), onClick = {
                state.run { val result = owner.create(OwuWorkspaceKind.CHANNELS, jsonObject("name" to name.trim().j(),
                    "type" to (if (type == "channel") JsonNull else type.j()), "is_private" to JsonPrimitive(isPrivate), "user_ids" to JsonArray(people.map { it.string("id").j() }))); created(result) }
            }, modifier = Modifier.fillMaxWidth()) { Text("创建") }
        }
    })
    if (picker) OwuWorkspacePeople(owner, "添加成员", { people = (people + it).distinctBy { row -> row.string("id") } }) { picker = false }
}
@Composable
internal fun OwuChannelMembers(owner: OwuCollaboration, channel: JsonObject, refresh: suspend () -> Unit, dismiss: () -> Unit) {
    val id = channel.string("id")
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(0) }
    var add by remember { mutableStateOf(false) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    suspend fun load(append: Boolean = false) {
        val next = if (append) page + 1 else 1
        val result = owner.request(owner.api.query(owner.route(OwuWorkspaceKind.CHANNELS, id, "/members"), "query" to query, "page" to "$next"))
        rows = if (append) (rows + result.workspaceRows()).distinctBy { it.string("id") } else result.workspaceRows()
        total = (result as? JsonObject)?.number("total")?.toInt() ?: rows.size; page = next
    }
    LaunchedEffect(query) { delay(300); state.run { load() } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("成员", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("搜索成员") }, modifier = Modifier.fillMaxWidth())
            OwuWorkspaceStatus(state)
            rows.forEach { person -> Row {
                Column(Modifier.weight(1f).padding(vertical = 12.dp)) { Text(person.string("name")); Text(person.string("role"), style = MaterialTheme.typography.labelMedium) }
                if (channel.flag("is_manager")) TextButton(enabled = !state.busy, onClick = { state.run {
                    owner.request(owner.route(OwuWorkspaceKind.CHANNELS, id, "/update/members/remove"), jsonObject("user_ids" to JsonArray(listOf(person.string("id").j())))); load(); refresh()
                } }) { Text("移除") }
            } }
            if (rows.size < total) TextButton(enabled = !state.busy, onClick = { state.run { load(true) } }) { Text("加载更多") }
            if (channel.flag("is_manager")) OutlinedButton(onClick = { add = true }) { Text("添加成员") }
        }
    })
    if (add) OwuWorkspacePeople(owner, "添加成员", { person -> owner.request(owner.route(OwuWorkspaceKind.CHANNELS, id, "/update/members/add"), jsonObject("user_ids" to JsonArray(listOf(person.string("id").j())))); load(); refresh() }) { add = false }
}
@Composable
internal fun OwuChannelFiles(owner: OwuCollaboration, channel: String, message: JsonObject, viewModel: ChatViewModel,
    preview: (List<JsonObject>) -> Unit, dismiss: () -> Unit) {
    var files by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    val state = rememberWorkspaceState(owner)
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val downloader = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file = selected
        if (uri != null && file != null) state.run { withContext(Dispatchers.IO) {
            owner.current(); checkNotNull(context.contentResolver.openOutputStream(uri)).use { owner.api.download("api/v1/files/${owuSegment(file.string("id"))}/content", it) }; owner.current()
        }; viewModel.emitSnackbar("文件已保存") }
    }
    LaunchedEffect(message) { state.run { files = owner.request(owner.route(OwuWorkspaceKind.CHANNELS, channel, "/messages/${owuSegment(message.string("id"))}/data")).jsonObject.array("files").workspaceRows() } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("附件", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            if (files.isEmpty() && !state.busy && state.error == null) Text("没有附件")
            files.forEach { file -> OwuFormSection(file.string("name")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (file.string("type") in setOf("image", "video", "audio") || file.string("content_type").substringBefore('/') in setOf("image", "video", "audio")) TextButton(onClick = { preview(listOf(file)) }) { Text("查看") }
                    TextButton(enabled = !state.busy, onClick = { selected = file; downloader.launch(file.string("name").ifBlank { "attachment" }) }) { Text("保存") }
                }
            } }
        }
    })
}
@Composable
internal fun OwuChannelApps(owner: OwuCollaboration, channel: String, dismiss: () -> Unit) {
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var available by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var picker by remember { mutableStateOf(false) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    suspend fun load() { rows = owner.request(owner.route(OwuWorkspaceKind.CHANNELS, channel, "/apps")).workspaceRows() }
    LaunchedEffect(Unit) { state.run { load() } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("频道应用", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            rows.forEach { app -> Row {
                Text(app.workspaceTitle(), Modifier.weight(1f))
                TextButton(enabled = !state.busy, onClick = { state.run { owner.request(owner.route(OwuWorkspaceKind.CHANNELS, channel, "/apps/${owuSegment(app.string("id"))}"), method = "DELETE"); load() } }) { Text("移除") }
            } }
            OutlinedButton(enabled = !state.busy, onClick = { state.run { available = owner.request("api/v1/apps").workspaceRows(); picker = true } }) { Text("添加应用") }
        }
    })
    if (picker) OwuChoiceSheet("添加应用", available.map { it.string("id") to it.workspaceTitle() }, emptySet(), onSelect = { id -> state.run {
        owner.request(owner.route(OwuWorkspaceKind.CHANNELS, channel, "/apps"), jsonObject("app_id" to id.j())); load(); picker = false
    } }, dismiss = { picker = false })
}

@Composable
internal fun OwuChannelAppActions(owner: OwuCollaboration, channel: String, message: JsonObject, dismiss: () -> Unit) {
    var row by remember { mutableStateOf(message) }
    var result by remember { mutableStateOf<String?>(null) }
    val state = rememberWorkspaceState(owner)
    val context = LocalContext.current
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { state.run { row = owner.message(channel, message.string("id")) } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("应用操作", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            result?.let { OwuStatusCard(it) }
            row.obj("data").obj("app").array("actions").workspaceRows().forEach { action ->
                OutlinedButton(enabled = !state.busy, onClick = { state.run {
                    if (action.string("url").isNotBlank()) {
                        val uri = android.net.Uri.parse(action.string("url")); require(uri.scheme in setOf("http", "https")) { "链接不受支持" }
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
                    } else {
                        val response = owner.request("api/v1/apps/${owuSegment(row.string("app_id"))}/interactions", jsonObject("message_id" to row.string("id").j(), "action_id" to action.string("action_id").j()))
                        val reply = response as? JsonObject ?: error("应用未返回有效响应")
                        result = if (reply.string("type") == "ack") "应用已收到请求" else reply.string("content").ifBlank { reply.obj("message").string("content") }.ifBlank { "应用返回了 ${reply.string("type")} 响应" }
                    }
                } }, modifier = Modifier.fillMaxWidth()) { Text(action.string("label")) }
            }
        }
    })
}
