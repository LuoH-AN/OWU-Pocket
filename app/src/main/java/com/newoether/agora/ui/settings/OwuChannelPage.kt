package com.newoether.agora.ui.settings

import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.chat.OwuMediaResultPreview
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.*

@Composable
internal fun OwuChannelPage(owner: OwuCollaboration, initial: JsonObject, viewModel: ChatViewModel, close: () -> Unit) {
    val id = initial.string("id")
    var channel by remember { mutableStateOf(initial) }
    var messages by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var thread by remember { mutableStateOf<JsonObject?>(null) }
    var pinned by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf<JsonObject?>(null) }
    var content by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(JsonArray(emptyList())) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var action by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var skip by remember { mutableIntStateOf(0) }
    var loadedView by remember { mutableStateOf<Pair<String?, Boolean>?>(null) }
    var preview by remember { mutableStateOf<List<JsonObject>?>(null) }
    var uploadTarget by remember { mutableStateOf<Pair<String?, Boolean>?>(null) }
    val state = rememberWorkspaceState(owner)
    val context = LocalContext.current
    val user by owner.bridge.account.collectAsState()
    val connected by owner.socket.connected.collectAsState()
    suspend fun load(append: Boolean = false) {
        channel = owner.detail(OwuWorkspaceKind.CHANNELS, id)
        val viewKey = thread?.string("id") to pinned
        val batch = if (pinned) 20 else 50
        val nextSkip = if (append && loadedView == viewKey) skip else 0
        val desired = if (!append && loadedView == viewKey) skip.coerceAtLeast(batch) else batch
        var next = owner.messages(id, viewKey.first, nextSkip, pinned)
        var lastCount = next.size
        while (!append && next.size < desired && lastCount == batch) {
            val older = owner.messages(id, viewKey.first, next.size, pinned); lastCount = older.size; next = next + older
        }
        messages = if (append && loadedView == viewKey) (messages + next).distinctBy { it.string("id") } else next
        skip = nextSkip + next.size; more = lastCount == batch; loadedView = viewKey
        if (!pinned && connected) owner.readChannel(id)
    }
    LaunchedEffect(thread?.string("id"), pinned) { state.run { load() } }
    LaunchedEffect(owner, id, connected) { if (connected) state.refresh { load() } }
    LaunchedEffect(owner, id) { owner.socket.collaborationEvents.collectLatest { event ->
        if (event.string("channel_id") == id && event.obj("data").string("type") != "typing" || event.obj("data").string("type") == "client:reconnected") {
            delay(250); state.refresh { load() }
        }
    } }
    LaunchedEffect(owner, id) { while (true) { delay(10000); state.refresh { load() } } }
    BackHandler(thread != null || pinned) { thread = null; pinned = false; reply = null }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val captured = uploadTarget
        if (uri != null) state.run {
            check(captured == (thread?.string("id") to pinned)) { "消息目标已改变，请重新添加附件" }
            owner.current()
            val file = withContext(Dispatchers.IO) {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "attachment"
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(65536)
                    while (true) { val n = input.read(buffer); if (n < 0) break; require(out.size().toLong() + n <= 32L * 1024 * 1024) { "附件超过 32 MiB" }; out.write(buffer, 0, n) }; out.toByteArray()
                }
                Triple(name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
            }
            val saved = owner.api.upload(file.first, file.second, file.third, process = false); owner.current()
            check(captured == (thread?.string("id") to pinned)) { "消息目标已改变，附件已上传，请重新选择" }
            files = JsonArray(files + jsonObject("id" to saved["id"], "name" to file.first.j(), "type" to (if (file.second.startsWith("image/")) "image" else "file").j(),
                "content_type" to file.second.j(), "url" to "/api/v1/files/${saved.string("id")}/content".j()))
        }
    }
    Column(Modifier.fillMaxSize()) {
    CollapsingSettingsLazyScaffold(modifier = Modifier.weight(1f), title = if (thread != null) "消息线程" else if (pinned) "置顶消息" else channel.workspaceTitle(),
        onBack = { if (thread != null || pinned) { thread = null; pinned = false; reply = null } else close() }, actions = {
            IconButton(enabled = !state.busy, onClick = { state.run { load() } }) { Icon(Icons.Rounded.Refresh, "刷新") }
            IconButton(onClick = { action = "channel" }) { Icon(Icons.Rounded.MoreVert, "频道操作") }
        }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!connected) OwuStatusCard("实时连接已断开，消息可手动刷新")
            if (pinned) OwuWorkspaceStatus(state)
            if (thread == null) OwuWorkspaceChips(listOf("messages" to "消息", "pins" to "置顶"), if (pinned) "pins" else "messages") { pinned = it == "pins" }
            thread?.let { OwuChannelMessage(it, user?.id.orEmpty(), false, { selected = it; action = "message" }, {}) }
        } }
        items(messages.sortedBy { it.number("created_at") }, key = { it.string("id") }) { message ->
            OwuChannelMessage(message, user?.id.orEmpty(), !state.busy, { selected = message; action = "message" }, { reaction ->
                state.run {
                    val reacted = reaction.array("users").any { (it as? JsonObject)?.string("id") == user?.id }
                    owner.reaction(id, message.string("id"), reaction.string("name"), reacted); load()
                }
            })
        }
        if (more) item { TextButton(enabled = !state.busy, onClick = { state.run { load(true) } }) { Text("加载更多消息") } }
    }
        if (!pinned) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OwuWorkspaceStatus(state)
            reply?.let { row -> AssistChip(onClick = { reply = null }, label = { Text("回复：${row.string("content").take(60)} ×") }) }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { files.workspaceRows().forEach { file -> InputChip(false, { files = JsonArray(files.filterNot { it == file }) }, label = { Text(file.string("name") + " ×") }) } }
            OutlinedTextField(content, { content = it }, enabled = !state.busy && channel.flag("write_access"), placeholder = { Text("发送消息") }, minLines = 2,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Row {
                IconButton(enabled = !state.busy && channel.flag("write_access"), onClick = { uploadTarget = thread?.string("id") to pinned; upload.launch("*/*") }) { Icon(Icons.Rounded.AttachFile, "添加附件") }
                Spacer(Modifier.weight(1f))
                Button(enabled = !state.busy && channel.flag("write_access") && (content.isNotBlank() || files.isNotEmpty()), onClick = {
                    val draft = content; val attached = files; val parent = thread?.string("id"); val replying = reply?.string("id")
                    state.run { owner.send(id, draft, parent, replying, attached); content = ""; files = JsonArray(emptyList()); reply = null; load() }
                }) { Text("发送") }
            }
            if (!channel.flag("write_access")) Text("此频道只读", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val target = selected
    when (action) {
        "message" -> target?.let { message -> OwuChoiceSheet("消息操作", buildList {
            add("thread" to "打开线程"); add("reply" to "回复"); add("react" to "添加表情"); add("pin" to if (message.flag("is_pinned")) "取消置顶" else "置顶")
            add("files" to "附件"); if (message.string("app_id").isNotBlank()) add("app-actions" to "应用操作")
            if (message.string("user_id") == user?.id || user?.role == "admin") { add("edit" to "编辑消息"); add("delete-message" to "删除消息") }
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "message") action = null }) }
        "thread" -> LaunchedEffect(target) { thread = if (target?.string("parent_id").isNullOrBlank()) target else owner.message(id, target!!.string("parent_id")); pinned = false; reply = null; action = null }
        "reply" -> LaunchedEffect(target) { reply = target; action = null; pinned = false }
        "react" -> OwuChoiceSheet("表情", listOf("👍", "❤️", "😂", "🎉", "👀", "🙏", "👎").map { it to it }, emptySet(), onSelect = { name -> state.run { owner.reaction(id, target!!.string("id"), name, false); action = null; load() } }, dismiss = { action = null })
        "pin" -> OwuMachineAction(if (target?.flag("is_pinned") == true) "取消置顶" else "置顶消息", emptyMap(), submit = {
            owner.request(owner.route(OwuWorkspaceKind.CHANNELS, id, "/messages/${owuSegment(target!!.string("id"))}/pin"), jsonObject("is_pinned" to JsonPrimitive(!target.flag("is_pinned")))); load(); null
        }, dismiss = { action = null })
        "edit" -> OwuMachineAction("保存消息", mapOf("content" to target!!.string("content")), mapOf("content" to "消息"), submit = { fields ->
            val original = owner.message(id, target.string("id"))
            check(original.string("updated_at") == target.string("updated_at")) { "消息已被修改，请重新打开后编辑" }
            owner.request(owner.route(OwuWorkspaceKind.CHANNELS, id, "/messages/${owuSegment(target.string("id"))}/update"), jsonObject("content" to fields.getValue("content").j(), "data" to original["data"], "meta" to original["meta"], "parent_id" to original["parent_id"], "reply_to_id" to original["reply_to_id"])); load(); null
        }, dismiss = { action = null })
        "delete-message" -> OwuWorkspaceDelete("消息", state, { owner.request(owner.route(OwuWorkspaceKind.CHANNELS, id, "/messages/${owuSegment(target!!.string("id"))}/delete"), method = "DELETE"); load() }) { action = null }
        "files" -> OwuChannelFiles(owner, id, target!!, viewModel, { preview = it }) { action = null }
        "app-actions" -> OwuChannelAppActions(owner, id, target!!) { action = null }
        "channel" -> OwuChoiceSheet("频道", buildList {
            add("members" to "成员"); add("mute" to if (channel.flag("is_channel_muted")) "取消静音" else "静音")
            if (channel.flag("is_manager")) { add("settings" to "编辑频道"); add("access" to "权限"); add("apps" to "频道应用"); add("delete-channel" to "删除频道") }
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "channel") action = null })
        "members" -> OwuChannelMembers(owner, channel, { load() }) { action = null }
        "settings" -> OwuMachineAction("保存频道", linkedMapOf("name" to channel.string("name"), "content" to channel.string("description")), mapOf("name" to "名称", "content" to "描述"), submit = {
            owner.update(OwuWorkspaceKind.CHANNELS, id, jsonObject("name" to it.getValue("name").j(), "description" to it.getValue("content").j())); load(); null
        }, dismiss = { action = null })
        "access" -> OwuPermissionsSheet(owner, OwuWorkspaceKind.CHANNELS, channel, channel.flag("is_manager"), { load() }) { action = null }
        "mute" -> OwuMachineAction(if (channel.flag("is_channel_muted")) "取消静音" else "静音频道", emptyMap(), submit = {
            owner.request(owner.route(OwuWorkspaceKind.CHANNELS, id, "/members/mute"), jsonObject("is_channel_muted" to JsonPrimitive(!channel.flag("is_channel_muted")))); load(); null
        }, dismiss = { action = null })
        "apps" -> OwuChannelApps(owner, id) { action = null }
        "delete-channel" -> OwuWorkspaceDelete("频道", state, { owner.delete(OwuWorkspaceKind.CHANNELS, id); close() }) { action = null }
    }
    preview?.let { OwuMediaResultPreview(viewModel, it) { preview = null } }
}

@Composable
private fun OwuChannelMessage(message: JsonObject, user: String, enabled: Boolean, click: () -> Unit, reaction: (JsonObject) -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = if (message.string("user_id") == user) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = click)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Text(message.obj("user").string("name").ifBlank { message.obj("meta").string("model_id") }.ifBlank { "消息" }, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                if (message.flag("is_pinned")) Icon(Icons.Rounded.PushPin, "置顶", Modifier.size(18.dp)) }
            message.obj("reply_to_message").string("content").takeIf(String::isNotBlank)?.let { Text("↪ ${it.take(160)}", style = MaterialTheme.typography.bodySmall) }
            OwuWorkspaceMarkdown(message.string("content"))
            message.obj("data").obj("app").array("embeds").workspaceRows().forEach { embed ->
                embed.string("title").takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                OwuWorkspaceMarkdown(embed.string("description"))
            }
            if (message.number("reply_count") > 0) Text("${message.number("reply_count").toInt()} 条回复", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            OwuWorkspaceChips(message.array("reactions").workspaceRows().map { it.string("name") to "${it.string("name")} ${it.number("count").toInt()}" }, null, enabled) { name -> reaction(message.array("reactions").workspaceRows().first { it.string("name") == name }) }
        }
    }
}
