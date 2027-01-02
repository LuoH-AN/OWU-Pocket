package com.newoether.agora.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.*

internal fun notePages(note: JsonObject): List<JsonObject> = note.obj("data").array("pages").workspaceRows().ifEmpty {
    listOf(jsonObject("id" to "main".j(), "title" to note.workspaceTitle().j(), "content" to note.obj("data").obj("content"), "revision" to JsonPrimitive(0)))
}
@Composable
internal fun OwuNotePage(owner: OwuCollaboration, initial: JsonObject, viewModel: ChatViewModel, openChat: () -> Unit, close: () -> Unit) {
    var note by remember { mutableStateOf(initial) }
    var pageId by remember { mutableStateOf("main") }
    var action by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Pair<JsonObject, JsonObject>?>(null) }
    var chats by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var links by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    val state = rememberWorkspaceState(owner)
    val id = initial.string("id")
    val pages = notePages(note)
    val page = pages.firstOrNull { it.string("id") == pageId } ?: pages.first()
    val connected by owner.socket.connected.collectAsState()
    suspend fun load() { note = owner.detail(OwuWorkspaceKind.NOTES, id) }
    LaunchedEffect(Unit) { state.run { load() } }
    LaunchedEffect(connected) { if (connected) { owner.watch(OwuWorkspaceKind.NOTES, id, true); state.refresh { load() } } }
    DisposableEffect(owner, id) { onDispose { owner.watch(OwuWorkspaceKind.NOTES, id, false) } }
    LaunchedEffect(owner, id) { owner.socket.collaborationEvents.collectLatest { event ->
        val value = event.obj("data")
        if (value.string("type").startsWith("note:") && value.obj("data").string("id") == id) { delay(300); state.refresh { load() } }
    } }
    CollapsingSettingsLazyScaffold(title = note.workspaceTitle(), onBack = close, actions = {
        IconButton(enabled = !state.busy, onClick = { state.run { load() } }) { Icon(Icons.Rounded.Refresh, "刷新") }
        IconButton(onClick = { action = "note" }) { Icon(Icons.Rounded.MoreVert, "笔记操作") }
    }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            OwuWorkspaceChips(pages.map { it.string("id") to (if (it.string("parent_id").isNotBlank()) "↳ " else "") + it.workspaceTitle() }, page.string("id")) { pageId = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note.flag("write_access")) Button(onClick = { editing = note to page }) { Text("编辑页面") }
                OutlinedButton(onClick = { action = "page" }) { Text("页面操作") }
                TextButton(onClick = { action = "chats"; state.run { chats = owner.request(owner.route(OwuWorkspaceKind.NOTES, id, "/chats")).workspaceRows() } }) { Text("聊天") }
            }
            OwuWorkspaceMarkdown(page.obj("content").string("md").ifBlank { page.obj("content").string("html") })
            if (!note.flag("write_access")) OwuStatusCard("只读笔记")
        } }
    }
    editing?.let { (snapshot, original) -> OwuNoteEditor(owner, snapshot, original, { note = it; editing = null }) { editing = null } }
    when (action) {
        "note" -> OwuChoiceSheet("笔记", buildList {
            if (note.flag("write_access")) { add("rename-note" to "重命名笔记"); add("create-page" to "新建页面"); add("access" to "权限") }
            add("pin" to if (note.flag("is_pinned")) "取消置顶" else "置顶笔记")
            if (note.string("user_id") == owner.bridge.account.value?.id || owner.bridge.account.value?.role == "admin") add("delete-note" to "删除笔记")
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "note") action = null })
        "page" -> OwuChoiceSheet(page.workspaceTitle(), buildList {
            add("history" to "历史"); add("backlinks" to "关联笔记")
            if (note.flag("write_access")) { add("create-page" to "新建子页面"); add("rename" to "重命名页面"); add("duplicate" to "复制页面"); add("move" to "移动页面"); add("reorder" to "调整顺序"); if (page.string("id") != "main") add("delete-page" to "删除页面") }
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "page") action = null })
        "rename-note" -> OwuMachineAction("保存名称", mapOf("title" to note.workspaceTitle()), mapOf("title" to "笔记名称"), submit = { note = owner.update(OwuWorkspaceKind.NOTES, id, jsonObject("title" to it.getValue("title").j())); load(); null }, dismiss = { action = null })
        "create-page", "rename", "duplicate" -> { val operation = action!!; val snapshot = remember(operation) { note }; val original = remember(operation) { page }; val newId = remember(operation) { java.util.UUID.randomUUID().toString() }
            OwuMachineAction(if (operation == "rename") "重命名页面" else if (operation == "duplicate") "复制页面" else "创建页面", mapOf("title" to if (operation == "create-page") "" else original.workspaceTitle()), mapOf("title" to "页面名称"), submit = {
                note = owner.page(snapshot, if (operation == "create-page") "create" else operation, original.string("id"), it.getValue("title"), if (operation == "create-page") original.string("id") else original.string("parent_id").takeIf(String::isNotBlank), newId = newId); load(); null
            }, dismiss = { action = null })
        }
        "move" -> OwuChoiceSheet("移到页面下", listOf("" to "根目录") + pages.filter { it.string("id") != page.string("id") }.map { it.string("id") to it.workspaceTitle() }, setOf(page.string("parent_id")), onSelect = { parent -> state.run { note = owner.page(note, "move", page.string("id"), parent = parent.takeIf(String::isNotBlank)); load(); action = null } }, dismiss = { action = null })
        "reorder" -> OwuNoteOrder(owner, note, { note = it; load() }) { action = null }
        "delete-page" -> { val snapshot = remember { note }; val original = remember { page }
            OwuMachineAction("删除页面", emptyMap(), warning = "删除当前页面，子页面由服务端保留。", submit = { note = owner.page(snapshot, "delete", original.string("id")); pageId = "main"; load(); null }, dismiss = { action = null })
        }
        "history" -> OwuNoteHistory(owner, note, page, { note = it; load() }) { action = null }
        "backlinks" -> { val scroll = rememberScrollState()
            LaunchedEffect(pageId) { state.run { links = owner.request(owner.api.query(owner.route(OwuWorkspaceKind.NOTES, id, "/backlinks"), "page_id" to page.string("id"))).workspaceRows() } }
            SmoothBottomSheet(onDismissRequest = { action = null }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("关联笔记", { action = null }) }, content = {
                Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) { OwuWorkspaceStatus(state); if (links.isEmpty() && !state.busy) Text("没有关联笔记"); links.forEach { Text(it.workspaceTitle()) } }
            })
        }
        "chats" -> { val scroll = rememberScrollState()
            SmoothBottomSheet(onDismissRequest = { action = null }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("关联聊天", { action = null }) }, content = {
                Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OwuWorkspaceStatus(state)
                    chats.forEach { chat -> OwuValueRow(chat.workspaceTitle(), "打开聊天", !state.busy) { state.run { val local = owner.bridge.openWorkspaceChat(owner.api, chat.string("id")); owner.current(); viewModel.selectConversation(local); openChat() } } }
                    if (note.flag("write_access")) Button(enabled = !state.busy, onClick = { state.run {
                        val chat = owner.request(owner.route(OwuWorkspaceKind.NOTES, id, "/chat"), JsonObject(emptyMap())).jsonObject
                        val local = owner.bridge.openWorkspaceChat(owner.api, chat.string("id")); owner.current(); viewModel.selectConversation(local); openChat()
                    } }) { Text("新建关联聊天") }
                }
            })
        }
        "pin" -> LaunchedEffect(Unit) { state.run { owner.request(owner.route(OwuWorkspaceKind.NOTES, id, "/pin"), JsonObject(emptyMap())); load(); action = null } }
        "access" -> OwuPermissionsSheet(owner, OwuWorkspaceKind.NOTES, note, note.flag("write_access"), { load() }) { action = null }
        "delete-note" -> OwuWorkspaceDelete("笔记", state, { owner.delete(OwuWorkspaceKind.NOTES, id); close() }) { action = null }
    }
}
@Composable
private fun OwuNoteEditor(owner: OwuCollaboration, note: JsonObject, page: JsonObject, saved: (JsonObject) -> Unit, dismiss: () -> Unit) {
    var content by remember { mutableStateOf(page.obj("content").string("md")) }
    var preview by remember { mutableStateOf(false) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { if (!state.busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(page.workspaceTitle(), dismiss, !state.busy) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OwuWorkspaceChips(listOf("edit" to "编辑", "preview" to "预览"), if (preview) "preview" else "edit") { preview = it == "preview" }
            if (preview) OwuWorkspaceMarkdown(content) else OutlinedTextField(content, { content = it }, minLines = 12, enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            OwuWorkspaceStatus(state)
            Button(enabled = !state.busy, onClick = { state.run { saved(owner.savePage(note, page, content).let { owner.detail(OwuWorkspaceKind.NOTES, it.string("id")) }) } }, modifier = Modifier.fillMaxWidth()) { Text("保存页面") }
        }
    })
}
@Composable
private fun OwuNoteOrder(owner: OwuCollaboration, initial: JsonObject, changed: suspend (JsonObject) -> Unit, dismiss: () -> Unit) {
    var note by remember { mutableStateOf(initial) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("页面顺序", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding())) {
            OwuWorkspaceStatus(state)
            notePages(note).forEach { page -> Row {
                Text(page.workspaceTitle(), Modifier.weight(1f).padding(vertical = 16.dp))
                val siblings = notePages(note).filter { it.string("parent_id") == page.string("parent_id") }.map { it.string("id") }
                val at = siblings.indexOf(page.string("id"))
                listOf(-1 to "上移", 1 to "下移").forEach { (delta, label) -> TextButton(enabled = !state.busy && at + delta in siblings.indices && page.string("id") != "main" && siblings.getOrNull(at + delta) != "main", onClick = {
                    state.run { val order = notePages(note).map { it.string("id") }.toMutableList(); val from = order.indexOf(siblings[at]); val to = order.indexOf(siblings[at + delta]); java.util.Collections.swap(order, from, to); note = owner.page(note, "reorder", page.string("id"), order = order); changed(note) }
                }) { Text(label) } }
            } }
        }
    })
}
@Composable
private fun OwuNoteHistory(owner: OwuCollaboration, note: JsonObject, page: JsonObject, changed: suspend (JsonObject) -> Unit, dismiss: () -> Unit) {
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    val id = note.string("id")
    LaunchedEffect(Unit) { state.run { rows = owner.request(owner.api.query(owner.route(OwuWorkspaceKind.NOTES, id, "/history"), "page_id" to page.string("id"))).workspaceRows() } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("页面历史", dismiss) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            selected?.let { history ->
                Text(history.string("title"), style = MaterialTheme.typography.titleMedium)
                OwuWorkspaceMarkdown(history.obj("snapshot").string("md"))
                if (note.flag("write_access")) OutlinedButton(enabled = !state.busy, onClick = { state.run {
                    val updated = owner.request(owner.route(OwuWorkspaceKind.NOTES, id, "/history/${owuSegment(history.string("id"))}/restore"), JsonObject(emptyMap())).jsonObject
                    changed(updated); dismiss()
                } }) { Text("恢复此版本（替换当前页面）") }
            }
            rows.forEach { history -> OwuValueRow(history.string("title").ifBlank { "历史版本" }, history.string("created_at"), !state.busy) { state.run { selected = owner.request(owner.route(OwuWorkspaceKind.NOTES, id, "/history/${owuSegment(history.string("id"))}")).jsonObject } } }
            if (rows.isEmpty() && !state.busy && state.error == null) Text("暂无历史")
        }
    })
}
