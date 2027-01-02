package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuAppInstall(owner: OwuCollaboration, installed: (JsonObject) -> Unit, dismiss: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var slug by remember { mutableStateOf("") }
    var manifest by remember { mutableStateOf<JsonObject?>(null) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var grants by remember { mutableStateOf(JsonArray(listOf(jsonObject("principal_type" to "user".j(), "principal_id" to "*".j(), "permission" to "read".j())))) }
    var scopes by remember { mutableStateOf(false) }
    var installedRow by remember { mutableStateOf<JsonObject?>(null) }
    val state = rememberWorkspaceState(owner)
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { if (!state.busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("安装应用", dismiss, !state.busy) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (manifest == null) {
                OutlinedTextField(url, { url = it }, label = { Text("应用服务地址") }, singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secret, { secret = it }, label = { Text("应用 API Key") }, singleLine = true, enabled = !state.busy, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(enabled = !state.busy && url.isNotBlank() && secret.isNotBlank(), onClick = { state.run {
                    manifest = owner.request("api/v1/apps/manifest/preview", jsonObject("url" to url.trim().j(), "api_key" to secret.j())).jsonObject
                    slug = manifest!!.string("id").lowercase().replace(Regex("[^a-z0-9-]"), "-").take(40).let { if (it.firstOrNull()?.isLetter() == true) it else "app-$it".take(40) }
                    granted = emptySet()
                } }, modifier = Modifier.fillMaxWidth()) { Text("读取安装清单") }
            } else {
                val info = manifest!!
                OwuFormSection(info.string("name")) {
                    Text(info.string("description")); Text(info.string("id"), style = MaterialTheme.typography.labelMedium)
                    TextButton(enabled = !state.busy && installedRow == null, onClick = { manifest = null }) { Text("修改地址") }
                }
                OutlinedTextField(slug, { slug = it }, label = { Text("应用标识") }, singleLine = true, enabled = !state.busy && installedRow == null, modifier = Modifier.fillMaxWidth())
                OwuValueRow("允许的功能", if (granted.isEmpty()) "尚未授予" else granted.joinToString(" · ") { appScopeLabel(it) }, installedRow == null) { scopes = true }
                OwuAccessEditor(grants, !state.busy && installedRow == null) { grants = it }
                installedRow?.let { row -> OwuStatusCard("已安装 · ${row.string("connection_status").ifBlank { "尚未连接" }}") }
                if (installedRow == null) Button(enabled = !state.busy && slug.matches(Regex("[a-z][a-z0-9-]{0,39}")), onClick = { state.run {
                    val row = owner.create(OwuWorkspaceKind.APPS, jsonObject("manifest" to info, "url" to url.trim().j(), "api_key" to secret.j(), "slug" to slug.j(), "granted_scopes" to JsonArray(granted.map(String::j)), "access_grants" to grants))
                    installedRow = row; secret = ""; installed(row)
                } }, modifier = Modifier.fillMaxWidth()) { Text("安装应用") }
            }
            OwuWorkspaceStatus(state)
        }
    })
    if (scopes) OwuChoiceSheet("应用请求的功能", manifest!!.array("requested_scopes").map { it.jsonPrimitive.content to appScopeLabel(it.jsonPrimitive.content) }, granted, true, onSelect = { granted = if (it in granted) granted - it else granted + it }, dismiss = { scopes = false })
}
@Composable
internal fun OwuAppPage(owner: OwuCollaboration, initial: JsonObject, admin: Boolean, close: () -> Unit) {
    var app by remember { mutableStateOf(initial) }
    var action by remember { mutableStateOf<String?>(null) }
    var manifest by remember { mutableStateOf<JsonObject?>(null) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scopes by remember { mutableStateOf(false) }
    val state = rememberWorkspaceState(owner)
    val id = initial.string("id")
    suspend fun load() { if (admin) app = owner.detail(OwuWorkspaceKind.APPS, id) }
    LaunchedEffect(Unit) { if (admin) state.run { load() } }
    LaunchedEffect(app.string("connection_status")) { if (admin && app.string("connection_status") == "connecting") {
        while (true) { delay(3000); state.refresh { load() } }
    } }
    CollapsingSettingsScaffold(title = app.workspaceTitle(), onBack = close) {
        SettingsGroupColumn {
            OwuWorkspaceStatus(state)
            OwuFormSection(app.workspaceTitle()) {
                OwuWorkspaceMarkdown(app.obj("data").obj("manifest").string("description"))
                Text(when (app.string("connection_status")) { "connected" -> "已连接"; "connecting" -> "正在连接"; else -> "已断开" }, style = MaterialTheme.typography.titleMedium)
                if (!app.flag("is_active")) Text("应用未启用", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (admin) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !state.busy, onClick = { action = "connect" }) { Text(if (app.flag("configured")) "重新连接" else "连接应用") }
                    OutlinedButton(enabled = !state.busy, onClick = { state.run { load() } }) { Text("刷新") }
                }
            }
            if (admin) {
                OwuToggleRow("启用", app.flag("is_active"), !state.busy) { active -> state.run { owner.update(OwuWorkspaceKind.APPS, id, jsonObject("is_active" to JsonPrimitive(active))); load() } }
                OwuWorkspacePermissions(owner, OwuWorkspaceKind.APPS, app, true, state) { load() }
                OwuValueRow("允许的功能", app.obj("data").array("granted_scopes").joinToString(" · ") { appScopeLabel(it.jsonPrimitive.content) }, !state.busy) { action = "scopes" }
                TextButton(enabled = !state.busy, onClick = { action = "manifest" }) { Text("更新安装清单") }
                TextButton(enabled = !state.busy, onClick = { action = "uninstall" }) { Text("卸载应用") }
            }
        }
    }
    when (action) {
        "connect" -> OwuMachineAction("连接应用", mapOf("api_key" to ""), mapOf("api_key" to "应用 API Key（留空使用已保存密钥）"), secrets = setOf("api_key"), submit = {
            owner.request(owner.route(OwuWorkspaceKind.APPS, id, "/connect"), buildJsonObject { it.getValue("api_key").takeIf(String::isNotBlank)?.let { put("api_key", it) } }); load(); null
        }, dismiss = { action = null })
        "scopes" -> OwuChoiceSheet("允许的功能", app.obj("data").obj("manifest").array("requested_scopes").map { it.jsonPrimitive.content to appScopeLabel(it.jsonPrimitive.content) }, app.obj("data").array("granted_scopes").map { it.jsonPrimitive.content }.toSet(), true, onSelect = { scope -> state.run {
            val current = app.obj("data").array("granted_scopes").map { it.jsonPrimitive.content }.toSet()
            owner.update(OwuWorkspaceKind.APPS, id, jsonObject("granted_scopes" to JsonArray((if (scope in current) current - scope else current + scope).map(String::j)))); load()
        } }, dismiss = { action = null })
        "manifest" -> {
            val scroll = rememberScrollState()
            LaunchedEffect(Unit) { state.run { manifest = owner.request("api/v1/apps/manifest/preview", jsonObject("url" to app.obj("data").string("url").j(), "app_id" to id.j())).jsonObject; granted = emptySet() } }
            SmoothBottomSheet(onDismissRequest = { action = null }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("更新安装清单", { action = null }) }, content = {
                Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OwuWorkspaceStatus(state)
                    manifest?.let { info -> Text(info.string("name"), style = MaterialTheme.typography.titleMedium); Text(info.string("description")); OwuValueRow("重新授予功能", granted.joinToString(" · ") { appScopeLabel(it) }.ifBlank { "尚未授予" }) { scopes = true }
                        Button(enabled = !state.busy, onClick = { state.run { owner.update(OwuWorkspaceKind.APPS, id, jsonObject("manifest" to info, "granted_scopes" to JsonArray(granted.map(String::j)))); load(); action = null } }) { Text("更新（应用将停用）") }
                    }
                }
            })
        }
        "uninstall" -> OwuWorkspaceDelete("应用", state, { owner.delete(OwuWorkspaceKind.APPS, id); close() }) { action = null }
    }
    if (scopes) OwuChoiceSheet("应用请求的功能", manifest!!.array("requested_scopes").map { it.jsonPrimitive.content to appScopeLabel(it.jsonPrimitive.content) }, granted, true, onSelect = { granted = if (it in granted) granted - it else granted + it }, dismiss = { scopes = false })
}

private fun appScopeLabel(scope: String): String = when (scope) {
    "channels:mentions:read" -> "读取频道中的提及"
    "channels:messages:read" -> "读取频道消息"
    "channels:messages:write" -> "发送频道消息"
    "channels:read" -> "读取频道资料"
    else -> scope
}
