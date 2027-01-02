package com.newoether.agora.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.*

@Stable
internal class OwuWorkspaceState(private val scope: CoroutineScope, val owner: OwuCollaboration) {
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var retry: (suspend () -> Unit)? = null
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null; retry = action
        scope.launch { try { owner.current(); action(); owner.current(); retry = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "操作失败" }
            finally { busy = false } }
    }
    fun refresh(action: suspend () -> Unit) { if (!busy && error == null) run(action) }
    fun again() { retry?.let(::run) }
}
@Composable
internal fun rememberWorkspaceState(owner: OwuCollaboration): OwuWorkspaceState {
    val scope = rememberCoroutineScope()
    return remember(owner) { OwuWorkspaceState(scope, owner) }
}
@Composable
internal fun OwuWorkspaceStatus(state: OwuWorkspaceState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let { OwuStatusCard(it, true, state::again) }
}
@Composable
internal fun OwuWorkspaceChips(choices: List<Pair<String, String>>, selected: String?, enabled: Boolean = true, choose: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (id, label) -> FilterChip(selected == id, { choose(id) }, enabled = enabled, label = { Text(label) }) }
    }
}
@Composable
internal fun OwuWorkspacePermissions(owner: OwuCollaboration, kind: OwuWorkspaceKind, row: JsonObject, allowed: Boolean,
    state: OwuWorkspaceState, refresh: suspend () -> Unit) {
    OwuAccessEditor(row.array("access_grants"), allowed && !state.busy) { grants ->
        state.run { owner.grants(kind, row.string("id"), grants); refresh() }
    }
}
@Composable
internal fun OwuWorkspaceDelete(title: String, state: OwuWorkspaceState, delete: suspend () -> Unit, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!state.busy) dismiss() }, title = { Text("删除$title") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("删除后无法恢复。"); OwuWorkspaceStatus(state) } },
        confirmButton = { TextButton(enabled = !state.busy, onClick = { state.run { delete(); dismiss() } }) { Text("删除") } },
        dismissButton = { TextButton(enabled = !state.busy, onClick = dismiss) { Text("取消") } })
}
@Composable
internal fun OwuCollaborationPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val api = viewModel.openWebUi.api
    if (api == null || account == null) {
        CollapsingSettingsScaffold(title = stringResource(R.string.owu_collaboration), onBack = onBack) { OwuStatusCard("请先登录 OpenWebUI") }
        return
    }
    key(api) {
        val owner = remember(api) { OwuCollaboration(viewModel.openWebUi, api) }
        var kind by remember { mutableStateOf(OwuWorkspaceKind.CHANNELS) }
        var selected by remember { mutableStateOf<JsonObject?>(null) }
        BackHandler(selected != null) { selected = null }
        val close = { selected = null }
        selected?.let { row -> key(kind, row.string("id")) {
            when (kind) {
                OwuWorkspaceKind.CHANNELS -> OwuChannelPage(owner, row, viewModel, close)
                OwuWorkspaceKind.TEAMS -> OwuTeamPage(owner, row, account?.role == "admin", close)
                OwuWorkspaceKind.NOTES -> OwuNotePage(owner, row, viewModel, { onBack() }, close)
                OwuWorkspaceKind.CANVASES -> OwuCanvasPage(owner, row, viewModel, close)
                OwuWorkspaceKind.ARTIFACTS -> OwuArtifactPage(owner, row, viewModel, close)
                OwuWorkspaceKind.APPS -> OwuAppPage(owner, row, account?.role == "admin", close)
            }
        } } ?: key(kind) {
            OwuWorkspaceList(owner, kind, account?.role == "admin", { kind = it }, { selected = it }, onBack)
        }
    }
}
@Composable
private fun OwuWorkspaceList(owner: OwuCollaboration, kind: OwuWorkspaceKind, admin: Boolean,
    chooseKind: (OwuWorkspaceKind) -> Unit, open: (JsonObject) -> Unit, back: () -> Unit) {
    val state = rememberWorkspaceState(owner)
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var more by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    var dm by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    suspend fun load(append: Boolean = false) {
        val nextPage = if (append) page + 1 else 1
        val result = owner.list(kind, query, nextPage, view)
        val next = result.workspaceRows()
        rows = if (append) (rows + next).distinctBy { it.string("id") } else next
        page = nextPage; more = (result as? JsonObject)?.number("total")?.let { rows.size < it } ?: false; loaded = true
    }
    LaunchedEffect(query, view) { delay(300); state.run { load() } }
    LaunchedEffect(owner, kind) { owner.socket.collaborationEvents.collectLatest { event ->
        val type = event.obj("data").string("type")
        if (event.string("channel_id").isNotBlank() && kind == OwuWorkspaceKind.CHANNELS || type.startsWith(kind.route.removeSuffix("s") + ":") || type == "client:reconnected") {
            delay(350); state.refresh { load() }
        }
    } }
    CollapsingSettingsLazyScaffold(title = kind.label, onBack = back, actions = {
        IconButton(enabled = !state.busy, onClick = { state.run { load() } }) { Icon(Icons.Rounded.Refresh, "刷新") }
        if (kind != OwuWorkspaceKind.APPS || admin) IconButton(onClick = { create = true }) { Icon(Icons.Rounded.Add, "新建") }
    }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceChips(OwuWorkspaceKind.entries.map { it.route to it.label }, kind.route) { value -> chooseKind(OwuWorkspaceKind.entries.first { it.route == value }) }
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("搜索${kind.label}") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            if (kind == OwuWorkspaceKind.CHANNELS) TextButton(onClick = { dm = true }) { Text("发起私信") }
            if (kind == OwuWorkspaceKind.TEAMS) OwuWorkspaceChips(listOf("" to "我的团队", "joinable" to "可加入", "archived" to "已归档"), view) { view = it }
            OwuWorkspaceStatus(state)
        } }
        val shown = if (kind in setOf(OwuWorkspaceKind.CHANNELS, OwuWorkspaceKind.TEAMS, OwuWorkspaceKind.APPS)) rows.filter { it.workspaceTitle().contains(query, true) } else rows
        if (loaded && shown.isEmpty() && state.error == null) item { OwuStatusCard("暂无${kind.label}") }
        items(shown, key = { it.string("id") }) { row ->
            Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { open(row) }) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.workspaceTitle(), style = MaterialTheme.typography.titleMedium)
                    val status = listOf(row.string("description"), row.string("role"), row.string("connection_status"),
                        row.number("unread_count").takeIf { it > 0 }?.let { "${it.toInt()} 条未读" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (kind == OwuWorkspaceKind.CANVASES) OwuCanvasPreview(row.obj("data"), Modifier.fillMaxWidth().height(160.dp)) {}
                }
            }
        }
        if (more) item { OutlinedButton(enabled = !state.busy, onClick = { state.run { load(true) } }, modifier = Modifier.fillMaxWidth()) { Text("加载更多") } }
    }
    if (create) when (kind) {
        OwuWorkspaceKind.CHANNELS -> OwuChannelCreate(owner, admin, { create = false; open(it) }) { create = false }
        OwuWorkspaceKind.APPS -> OwuAppInstall(owner, { create = false; open(it) }) { create = false }
        else -> OwuMachineAction("新建${kind.label}", linkedMapOf("title" to ""), mapOf("title" to "名称"), submit = { fields ->
            val title = fields.getValue("title").trim(); require(title.isNotBlank()) { "请输入名称" }
            val row = owner.create(kind, when (kind) {
                OwuWorkspaceKind.TEAMS -> jsonObject("name" to title.j(), "is_private" to JsonPrimitive(true))
                OwuWorkspaceKind.ARTIFACTS -> jsonObject("title" to title.j(), "operations" to JsonArray(listOf(jsonObject("op" to "put".j(), "path" to "index.html".j(), "content" to "<!doctype html><html><body></body></html>".j()))))
                else -> jsonObject("title" to title.j())
            }); create = false; open(row); null
        }, dismiss = { create = false })
    }
    if (dm) OwuWorkspacePeople(owner, "发起私信", { person ->
        val row = owner.request(owner.route(OwuWorkspaceKind.CHANNELS) + "/users/${owuSegment(person.string("id"))}").jsonObject
        dm = false; open(row)
    }) { dm = false }
}

@Composable
internal fun OwuWorkspacePeople(owner: OwuCollaboration, title: String, select: suspend (JsonObject) -> Unit, dismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(0) }
    val state = rememberWorkspaceState(owner)
    val list = rememberLazyListState()
    suspend fun load(append: Boolean = false) {
        val nextPage = if (append) page + 1 else 1
        val value = owner.request(owner.api.query("api/v1/users/search", "query" to query, "page" to "$nextPage"))
        rows = if (append) (rows + value.workspaceRows()).distinctBy { it.string("id") } else value.workspaceRows()
        total = (value as? JsonObject)?.number("total")?.toInt() ?: rows.size; page = nextPage
    }
    LaunchedEffect(query) { delay(300); state.run { load() } }
    SmoothBottomSheet(onDismissRequest = { if (!state.busy) dismiss() }, contentAtTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }, header = {
        OwuSheetHeader(title, dismiss, !state.busy)
        OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("搜索成员") }, modifier = Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(16.dp))
    }, content = {
        LazyColumn(state = list, contentPadding = PaddingValues(16.dp)) {
            item { OwuWorkspaceStatus(state) }
            items(rows, key = { it.string("id") }) { row -> OwuValueRow(row.string("name"), row.string("email"), !state.busy) { state.run { select(row); dismiss() } } }
            if (rows.size < total) item { TextButton(enabled = !state.busy, onClick = { state.run { load(true) } }) { Text("加载更多") } }
            if (rows.isEmpty() && !state.busy && state.error == null) item { OwuStatusCard("没有匹配的成员") }
        }
    })
}
