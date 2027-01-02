package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuTeamPage(owner: OwuCollaboration, initial: JsonObject, admin: Boolean, close: () -> Unit) {
    val id = initial.string("id")
    var team by remember { mutableStateOf(initial) }
    var members by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var query by remember { mutableStateOf("") }
    var action by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    val state = rememberWorkspaceState(owner)
    val own = admin || team.string("role") == "owner"
    val manageMembers = own || team.string("role") == "member" && team.obj("permissions").string("manage_members") == "member"
    val manageTeam = own || team.string("role") == "member" && team.obj("permissions").string("manage_team") == "member"
    suspend fun load(append: Boolean = false) {
        team = owner.detail(OwuWorkspaceKind.TEAMS, id)
        val next = if (append) page + 1 else 1
        val result = owner.request(owner.api.query(owner.route(OwuWorkspaceKind.TEAMS, id, "/members"), "query" to query, "page" to "$next"))
        members = if (append) (members + result.workspaceRows()).distinctBy { it.string("id") } else result.workspaceRows()
        total = (result as? JsonObject)?.number("total")?.toInt() ?: members.size; page = next
    }
    suspend fun mutate(suffix: String, body: JsonObject = JsonObject(emptyMap())) { owner.request(owner.route(OwuWorkspaceKind.TEAMS, id, suffix), body); load() }
    LaunchedEffect(query) { delay(300); state.run { load() } }
    CollapsingSettingsLazyScaffold(title = team.workspaceTitle(), onBack = close, actions = {
        IconButton(enabled = !state.busy, onClick = { state.run { load() } }) { Icon(Icons.Rounded.Refresh, "刷新") }
        IconButton(onClick = { action = "team" }) { Icon(Icons.Rounded.MoreVert, "团队操作") }
    }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            team.string("description").takeIf(String::isNotBlank)?.let { OwuWorkspaceMarkdown(it) }
            Text(if (own) "所有者" else if (team.string("role") == "member") "成员" else "尚未加入", style = MaterialTheme.typography.labelLarge)
            if (team["archived_at"] != null && team["archived_at"] != JsonNull) OwuStatusCard("团队已归档")
            OwuWorkspaceStatus(state)
            if (team.string("role").isBlank()) Button(enabled = !state.busy, onClick = { state.run { mutate("/join") } }) { Text("加入团队") }
            if (manageTeam) OutlinedButton(onClick = { action = "edit" }) { Text("编辑团队") }
            if (own) OwuToggleRow("私密团队", team.flag("is_private"), !state.busy) { isPrivate -> state.run {
                val fresh = owner.detail(OwuWorkspaceKind.TEAMS, id)
                owner.update(OwuWorkspaceKind.TEAMS, id, jsonObject("name" to fresh.string("name").j(), "is_private" to JsonPrimitive(isPrivate))); load()
            } }
            if (own) OwuWorkspaceChips(listOf("manage_team" to "团队设置", "manage_members" to "成员管理", "manage_pins" to "团队置顶"), null) { action = it }
            OutlinedTextField(query, { query = it }, placeholder = { Text("搜索成员") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (manageMembers) TextButton(onClick = { action = "add" }) { Text("添加成员") }
        } }
        items(members, key = { it.string("id") }) { member ->
            OwuValueRow(member.string("name"), (if (member.string("role") == "owner") "所有者" else "成员") + " · " + member.string("email"), own || manageMembers) { selected = member; action = "member" }
        }
        if (members.size < total) item { TextButton(enabled = !state.busy, onClick = { state.run { load(true) } }) { Text("加载更多") } }
    }
    when (action) {
        "team" -> OwuChoiceSheet("团队", buildList {
            if (manageTeam) add("edit" to "编辑团队")
            if (own) { add("child" to "新建子团队"); add("archive" to if (team["archived_at"] != null && team["archived_at"] != JsonNull) "恢复团队" else "归档团队"); add("delete" to "删除团队") }
            if (team.string("role").isNotBlank()) add("leave" to "离开团队")
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "team") action = null })
        "edit" -> OwuMachineAction("保存团队", linkedMapOf("name" to team.string("name"), "identifier" to team.string("identifier"), "content" to team.string("description")),
            mapOf("name" to "名称", "identifier" to "团队标识", "content" to "描述"), submit = { values ->
                owner.update(OwuWorkspaceKind.TEAMS, id, jsonObject("name" to values.getValue("name").j(), "identifier" to values.getValue("identifier").j(), "description" to values.getValue("content").j())); load(); null
            }, dismiss = { action = null })
        "add" -> OwuWorkspacePeople(owner, "添加成员", { mutate("/members/add", jsonObject("user_ids" to JsonArray(listOf(it.string("id").j())))) }) { action = null }
        "member" -> OwuChoiceSheet(selected!!.string("name"), buildList { if (own) { add("owner" to "设为所有者"); add("member-role" to "设为成员") }; if (manageMembers) add("remove" to "移除成员") }, emptySet(), onSelect = { choice ->
            if (choice == "remove") action = "remove" else state.run { mutate("/members/role", jsonObject("user_ids" to JsonArray(listOf(selected!!.string("id").j())), "role" to (if (choice == "owner") "owner" else "member").j())); action = null }
        }, dismiss = { if (action == "member") action = null })
        "remove", "leave" -> OwuMachineAction(if (action == "leave") "离开团队" else "移除成员", emptyMap(), submit = {
            val person = if (action == "leave") owner.bridge.account.value!!.id else selected!!.string("id")
            owner.request(owner.route(OwuWorkspaceKind.TEAMS, id, "/members/remove"), jsonObject("user_ids" to JsonArray(listOf(person.j()))))
            if (action == "leave") close() else load(); null
        }, dismiss = { action = null })
        "manage_team", "manage_members", "manage_pins" -> { val permission = action!!
            OwuChoiceSheet("允许谁管理", listOf("owner" to "所有者", "member" to "所有成员"), setOf(team.obj("permissions").string(permission).ifBlank { "owner" }), onSelect = { role -> state.run {
                val fresh = owner.detail(OwuWorkspaceKind.TEAMS, id)
                owner.update(OwuWorkspaceKind.TEAMS, id, jsonObject("name" to fresh.string("name").j(), "permissions" to jsonObject(permission to role.j()))); load(); action = null
            } }, dismiss = { action = null })
        }
        "child" -> OwuMachineAction("创建子团队", mapOf("name" to ""), mapOf("name" to "名称"), submit = {
            owner.create(OwuWorkspaceKind.TEAMS, jsonObject("name" to it.getValue("name").j(), "parent_id" to id.j(), "is_private" to JsonPrimitive(true))); null
        }, dismiss = { action = null })
        "archive" -> OwuMachineAction(if (team["archived_at"] != null && team["archived_at"] != JsonNull) "恢复团队" else "归档团队", emptyMap(), submit = {
            mutate(if (team["archived_at"] != null && team["archived_at"] != JsonNull) "/restore" else "/archive"); null
        }, dismiss = { action = null })
        "delete" -> OwuWorkspaceDelete("团队", state, { owner.delete(OwuWorkspaceKind.TEAMS, id); close() }) { action = null }
    }
}
