package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun SettingsMachinesPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    CollapsingSettingsScaffold(title = stringResource(R.string.owu_machines), onBack = onBack) {
        SettingsGroupColumn {
            if (account == null) OwuStatusCard("请先登录 OpenWebUI")
            else key(account?.server, account?.id) {
                val api = viewModel.openWebUi.api
                if (api != null) OwuMachinesHome(viewModel, api, account?.role == "admin")
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun OwuMachinesHome(viewModel: ChatViewModel, api: OwuApi, adminAllowed: Boolean) {
    val admin = remember(api) { OwuMachineAdmin(viewModel.openWebUi, api) }
    val machines by viewModel.openWebUi.machines.collectAsState()
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var runtimes by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var section by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var progress by remember { mutableStateOf<Map<String, JsonObject>>(emptyMap()) }
    LaunchedEffect(api) { viewModel.openWebUi.socket.events.collect { envelope ->
        if (viewModel.openWebUi.api !== api) return@collect
        val event = envelope.obj("data")
        if (event.string("type") in setOf("machines:progress", "runtimes:progress")) {
            progress = progress + (event.string("id") to event)
            if (event.string("step") in setOf("ready", "error")) reload++
        }
        if (event.string("type") in setOf("machines:changed", "client:reconnected")) reload++
    } }
    LaunchedEffect(reload, section) {
        error = null; loading = true
        try {
            viewModel.openWebUi.refreshMachines()
            if (adminAllowed) {
                if (section == 0) rows = admin.connections()
                if (section == 1) runtimes = admin.runtimes()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { loading = false }
    }
    // Poll only server task states. No invented completion or percentages.
    LaunchedEffect(rows, runtimes, section) {
        if ((if (section == 0) rows else runtimes).any { it.string("status") == "installing" }) { delay(3000); reload++ }
    }
    PrimaryTabRow(selectedTabIndex = section) {
        listOf("机器", "运行时", "Tether").forEachIndexed { index, title -> Tab(section == index, { section = index }, text = { Text(title) }) }
    }
    error?.let { OwuStatusCard(it, true) { reload++ } }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    progress.values.filter { event -> if (section == 0) event.string("type") == "machines:progress" else if (section == 1) event.string("type") == "runtimes:progress" else false }.forEach { event ->
        OwuStatusCard(listOf(event.string("id"), event.string("step"), event.string("message"), event.string("output")).filter(String::isNotBlank).joinToString("\n"), event.string("step") == "error")
    }
    when (section) {
        0 -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (adminAllowed) Button({ adding = "machine" }, Modifier.weight(1f)) { Text("添加机器") }
                else Button({ adding = "template" }, Modifier.weight(1f)) { Text("创建模板") }
                OutlinedButton({ reload++ }, Modifier.weight(1f)) { Text("刷新") }
            }
            val displayed = if (adminAllowed) rows + machines.filter { choice -> rows.none { it.string("id") == choice.id } }.map { it.raw } else machines.map { it.raw }
            if (displayed.isEmpty() && !loading && error == null) OwuStatusCard("暂无可访问的机器")
            displayed.forEach { row ->
                Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    SettingsItem(headlineContent = { Text(row.string("name").ifBlank { row.string("id") }) },
                        supportingContent = { Text(machineStatus(row).ifBlank { if (row.string("id").startsWith("tether:")) "Tether 在线设备" else row.string("url") }) },
                        modifier = Modifier.fillMaxWidth().clickable { selected = row })
                }
            }
        }
        1 -> {
            if (!adminAllowed) OwuStatusCard("运行时安装与管理需要管理员权限")
            else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button({ adding = "runtime" }, Modifier.weight(1f)) { Text("安装运行时") }
                    OutlinedButton({ reload++ }, Modifier.weight(1f)) { Text("刷新") }
                }
                if (runtimes.isEmpty() && !loading && error == null) OwuStatusCard("暂无运行时")
                runtimes.forEach { row -> SettingsItem(headlineContent = { Text(row.string("name")) }, supportingContent = { Text(machineStatus(row)) }, modifier = Modifier.clickable { selected = row }) }
            }
        }
        2 -> OwuTetherPanel(viewModel.openWebUi, api)
    }
    selected?.let { row ->
        if (section == 1) OwuRuntimeDetail(admin, row, { selected = null; reload++ })
        else OwuMachineDetail(viewModel, admin, row, adminAllowed && rows.any { it.string("id") == row.string("id") }, null) { selected = null; reload++ }
    }
    when (adding) {
        "machine" -> OwuChoiceSheet("添加机器", listOf("ssh" to "通过 SSH 安装", "local" to "OpenWebUI 所在计算机", "connection" to "已有 Open Terminal / 编排器", "template" to "创建模板"), emptySet(), onSelect = { adding = it }, dismiss = { if (adding == "machine") adding = null })
        "ssh", "local" -> OwuMachineCreate(admin, adding == "local", false) { adding = null; reload++ }
        "runtime" -> OwuChoiceSheet("安装运行时", listOf("runtime-local" to "OpenWebUI 所在计算机", "runtime-ssh" to "SSH 计算机"), emptySet(), onSelect = { adding = it }, dismiss = { if (adding == "runtime") adding = null })
        "runtime-local", "runtime-ssh" -> OwuMachineCreate(admin, adding == "runtime-local", true) { adding = null; reload++ }
        "template" -> OwuMachineAction("创建模板", linkedMapOf("connection_id" to "", "data" to "{}"), mapOf("connection_id" to "编排器连接 ID", "data" to "Open Terminal 模板数据（JSON）"),
            warning = "模板需要编排器写权限；连接 ID 可在机器连接设置中查看。", submit = { values ->
                val connections = (admin.request("api/v1/machines/templates/connections") as JsonArray).map { it.jsonObject }
                require(connections.any { it.string("id") == values.getValue("connection_id") }) { "请选择具有写权限的编排器连接 ID：" + connections.joinToString { it.string("name") + " · " + it.string("id") } }
                val data = wireJson.parseToJsonElement(values.getValue("data")).jsonObject
                val result = admin.request("api/v1/machines/templates", buildJsonObject { put("id", java.util.UUID.randomUUID().toString()); put("connection_id", values.getValue("connection_id")); put("data", data) }); "服务端返回：$result"
            }, dismiss = { adding = null; reload++ })
        "connection" -> OwuMachineAction("保存连接", linkedMapOf("name" to "", "url" to "", "key" to "", "server_type" to "terminal"),
            mapOf("name" to "名称", "url" to "Open Terminal 地址", "key" to "连接密钥", "server_type" to "类型（terminal / orchestrator）"), secrets = setOf("key"), submit = { fields ->
                val body = JsonObject(machineFields(fields) + mapOf("id" to java.util.UUID.randomUUID().toString().j(), "enabled" to JsonPrimitive(true), "auth_type" to "bearer".j(), "path" to "/openapi.json".j()))
                admin.request("api/v1/configs/machines/verify", body)
                admin.saveConnection(body); null
            }, dismiss = { adding = null })
    }
}
