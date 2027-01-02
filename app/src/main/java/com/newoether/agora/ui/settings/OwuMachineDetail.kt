package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.serialization.json.*

@Composable
internal fun OwuMachineDetail(viewModel: ChatViewModel, admin: OwuMachineAdmin, row: JsonObject, manageable: Boolean, localChat: String?, dismiss: () -> Unit) {
    val id = row.string("id")
    val target = remember(id, localChat, admin.api) { OwuMachineTarget(viewModel.openWebUi, admin.api, id, localChat?.let(viewModel.openWebUi::remoteChat)) }
    var panel by remember { mutableStateOf<String?>(null) }
    val managed = row["ssh"] is JsonObject || row["local"] is JsonObject
    val template = row.string("template_id").isNotBlank()
    val scroll = rememberScrollState()
    if (panel == "files") { OwuMachineFiles(target) { panel = null }; return }
    if (panel == "terminal") { OwuTerminalSheet(target) { panel = null }; return }
    if (panel == "template") { OwuTemplatePanel(admin, row, localChat) { panel = null }; return }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(row.string("name").ifBlank { id }, dismiss) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            machineStatus(row).takeIf(String::isNotBlank)?.let { OwuStatusCard(it) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button({ panel = "files" }, Modifier.weight(1f)) { Text("文件") }
                FilledTonalButton({ panel = "terminal" }, Modifier.weight(1f)) { Text("交互终端") }
            }
            if (template) OutlinedButton({ panel = "template" }, Modifier.fillMaxWidth()) { Text("模板实例") }
            if (manageable) {
                Text("维护", style = MaterialTheme.typography.titleMedium)
                if (managed) {
                    OwuValueRow("升级 / 修复", row.string("version").ifBlank { "当前版本" }) { panel = "upgrade" }
                    OwuValueRow("安装依赖", "依赖组与系统软件包") { panel = "install" }
                    OwuValueRow("启动配置", row.string("start_dir")) { panel = "configure" }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton({ panel = "restart" }) { Text("重启") }
                        OutlinedButton({ panel = "logs" }) { Text("日志") }
                        TextButton({ panel = "delete" }) { Text("卸载") }
                    }
                }
                OwuValueRow("连接设置", row.string("name")) { panel = "connection" }
                if (!managed) TextButton({ panel = "remove-connection" }) { Text("移除连接") }
            }
        }
    })
    when (panel) {
        "logs" -> OwuMachineLogs("机器日志", load = { append -> append(admin.request("api/v1/machines/managed/${owuSegment(id)}/logs?lines=200").jsonObject.string("logs")) }, dismiss = { panel = null })
        "connection" -> OwuMachineAction("保存连接设置", linkedMapOf("name" to row.string("name"), "enabled" to (row["enabled"]?.toString() ?: "true")) +
            (if (managed) emptyMap() else linkedMapOf("url" to row.string("url"), "key" to row.string("key"), "server_type" to row.string("server_type"))),
            mapOf("name" to "名称", "enabled" to "启用（true / false）", "url" to "地址", "key" to "密钥", "server_type" to "类型（terminal / orchestrator）"), secrets = setOf("key"), submit = { values ->
                val enabled = requireNotNull(values["enabled"]?.toBooleanStrictOrNull()) { "启用填写 true 或 false" }
                val patch = JsonObject(row + machineFields(values - "enabled") + ("enabled" to JsonPrimitive(enabled)))
                if (!managed) admin.request("api/v1/configs/machines/verify", patch)
                admin.saveConnection(patch); null
            }, dismiss = { panel = null })
        "upgrade", "install", "configure", "restart", "delete", "remove-connection" -> {
            val action = panel!!
            val initial = when (action) {
                "upgrade" -> linkedMapOf("version" to row.string("version").ifBlank { "latest" }, "deps" to "", "packages" to "")
                "install" -> linkedMapOf("deps" to "", "packages" to "")
                "configure" -> linkedMapOf("start_dir" to row.string("start_dir"), "flags" to row.string("flags"))
                else -> emptyMap()
            }
            val title = when (action) { "upgrade" -> "升级 / 修复"; "install" -> "安装依赖"; "configure" -> "保存启动配置"; "restart" -> "重启机器"; "delete" -> "卸载机器"; else -> "移除连接" }
            OwuMachineAction(title, initial, mapOf("version" to "版本", "deps" to "依赖组（空格分隔）", "packages" to "系统软件包（空格分隔）", "start_dir" to "初始目录", "flags" to "启动参数"),
                warning = when (action) { "delete" -> "卸载 Open Terminal 并移除机器连接。"; "restart", "configure" -> "当前终端连接会中断。"; "install" -> "系统依赖安装需要无密码 sudo。"; else -> null },
                submit = { values ->
                    if (action == "remove-connection") {
                        val current = admin.connections(); admin.request("api/v1/configs/machines", jsonObject("MACHINE_CONNECTIONS" to JsonArray(current.filter { it.string("id") != id }))); viewModel.openWebUi.refreshMachines(); dismiss(); null
                    } else {
                        val body = buildJsonObject { values.forEach { (key, value) ->
                            if (key in setOf("deps", "packages")) { if (value.isNotBlank()) put(key, JsonArray(value.trim().split(Regex("\\s+")).map(String::j))) }
                            else put(key, value.trim())
                        } }
                        val response = admin.request("api/v1/machines/managed/${owuSegment(id)}" + if (action == "delete") "" else "/$action",
                            if (action == "delete") null else body, if (action == "delete") "DELETE" else "POST").jsonObject
                        if (action == "delete") { dismiss(); null } else "服务端返回：${response["status"] ?: response}"
                    }
                }, dismiss = { panel = null })
        }
    }
}
