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
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

@Composable
internal fun OwuRuntimeDetail(admin: OwuMachineAdmin, initial: JsonObject, dismiss: () -> Unit) {
    val id = initial.string("id")
    val route = "api/v1/runtimes/${owuSegment(id)}"
    var row by remember { mutableStateOf(initial) }
    var action by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { try { row = admin.runtimes().firstOrNull { it.string("id") == id } ?: initial } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    val scroll = rememberScrollState()
    if (action == "models") { if (row.string("type") == "ollama") OwuOllamaModels(admin, row) { action = null } else OwuRuntimeModels(admin, id) { action = null }; return }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(row.string("name"), dismiss) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OwuStatusCard(machineStatus(row)); error?.let { OwuStatusCard(it, true) { reload++ } }
            Text(row.string("url"), style = MaterialTheme.typography.bodyMedium)
            Button({ action = "models" }, Modifier.fillMaxWidth(), enabled = row.string("status") == "ready") { Text("模型下载与安装") }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedButton({ action = "logs" }) { Text("实时日志") }; OutlinedButton({ reload++ }) { Text("刷新") } }
            OwuValueRow("连接状态", if (row["enabled"] == JsonPrimitive(false)) "已停用" else "已启用") { action = "enabled" }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedButton({ action = "update" }, enabled = row.string("status") == "ready") { Text("更新") }; OutlinedButton({ action = "restart" }) { Text("重启") }; TextButton({ action = "delete" }) { Text("卸载") } }
        }
    })
    when (action) {
        "logs" -> OwuMachineLogs("运行时实时日志", { append -> admin.checkCurrent(); admin.api.lines("$route/logs?lines=200").collect { line -> admin.checkCurrent(); val parsed = runCatching { wireJson.parseToJsonElement(line) }.getOrNull(); append(if (parsed is JsonPrimitive) parsed.content else line) } }) { action = null }
        "enabled", "update", "restart", "delete" -> { val current = action!!
            OwuMachineAction(when (current) { "enabled" -> "切换连接状态"; "update" -> "更新运行时"; "restart" -> "重启运行时"; else -> "卸载运行时" }, emptyMap(),
                warning = if (current == "delete") "卸载运行时并移除连接；请先停止依赖它的任务。" else null,
                submit = {
                    val body = if (current == "enabled") jsonObject("enabled" to JsonPrimitive(row["enabled"] == JsonPrimitive(false))) else JsonObject(emptyMap())
                    val result = admin.request(if (current == "delete") route else "$route/$current", if (current == "delete") null else body, if (current == "delete") "DELETE" else "POST").jsonObject
                    reload++
                    if (current == "delete") { dismiss(); null } else if (current == "update" && result["updating"] == JsonPrimitive(false)) "已是服务端检测到的最新版本：${result.string("version")}" else "服务端返回：$result"
                }, dismiss = { action = null; reload++ })
        }
    }
}

@Composable
private fun OwuRuntimeModels(admin: OwuMachineAdmin, id: String, dismiss: () -> Unit) {
    val route = "api/v1/runtimes/${owuSegment(id)}/models"
    var data by remember { mutableStateOf<JsonElement?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var action by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var repos by remember { mutableStateOf<List<JsonObject>?>(null) }
    var variants by remember { mutableStateOf<List<JsonObject>?>(null) }
    var repo by remember { mutableStateOf("") }
    var pull by remember { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(admin.api, id) { admin.bridge.socket.events.collect { envelope ->
        if (admin.bridge.api !== admin.api) return@collect
        val event = envelope.obj("data")
        if (event.string("type") == "runtimes:pull" && event.string("id") == id) { pull = event; if (event.string("step") in setOf("done", "error")) reload++ }
    } }
    LaunchedEffect(reload) { error = null; try { data = admin.request(route) } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("运行时模型", dismiss) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Button({ action = "search" }) { Text("下载模型") }; OutlinedButton({ reload++ }) { Text("刷新") }; TextButton({ action = "cancel" }) { Text("停止下载") } }
            error?.let { OwuStatusCard(it, true) { reload++ } }
            pull?.let { event ->
                val bytes = (event["bytes"] as? JsonPrimitive)?.longOrNull
                val total = (event["total"] as? JsonPrimitive)?.longOrNull
                val label = when (event.string("step")) { "done" -> "服务端已完成模型下载"; "error" -> "模型下载失败"; "progress" -> "已下载 ${bytes ?: 0} / ${total ?: 0} 字节"; else -> event.string("step") }
                OwuStatusCard(label + event.string("message").takeIf(String::isNotBlank)?.let { "\n$it" }.orEmpty(), event.string("step") == "error")
            }
            val rows = (data as? JsonArray) ?: (data as? JsonObject)?.array("models")
            if (rows?.isEmpty() == true) OwuStatusCard("暂无已安装模型")
            rows.orEmpty().mapNotNull { it as? JsonObject }.forEach { row -> OwuValueRow(row.string("name").ifBlank { row.string("stem") }, listOf(machineStatus(row), row["size"]?.let { "$it 字节" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")) { selected = row; action = "model" } }
            (data as? JsonObject)?.let { obj -> obj.filterKeys { it != "models" }.takeIf { it.isNotEmpty() }?.let { OwuStatusCard(JsonObject(it).toString()) } }
        }
    })
    when (action) {
        "search" -> OwuMachineAction("搜索 Hugging Face", mapOf("q" to ""), mapOf("q" to "模型名称 / 仓库"), submit = { fields ->
            val response = admin.request(admin.api.query("api/v1/runtimes/huggingface/search", "q" to fields.getValue("q")))
            repos = (response as JsonArray).mapNotNull { if (it is JsonObject) it else (it as? JsonPrimitive)?.contentOrNull?.let { name -> jsonObject("id" to name.j()) } }; action = "repos"; null
        }, dismiss = { if (action == "search") action = null })
        "repos" -> OwuChoiceSheet("模型仓库", repos.orEmpty().map { it.string("repo").ifBlank { it.string("id") } to it.string("repo").ifBlank { it.string("id") } }, emptySet(), onSelect = { repo = it; action = "variants" }, dismiss = { if (action == "repos") action = null })
        "variants" -> {
            LaunchedEffect(repo) { variants = null; try { variants = (admin.request(admin.api.query("api/v1/runtimes/huggingface", "repo" to repo)) as JsonArray).map { it.jsonObject } } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message; action = null } }
            OwuChoiceSheet("GGUF 版本", variants.orEmpty().map { it.string("stem") to listOf(it.string("stem"), it["size"]?.let { size -> "$size 字节" }.orEmpty()).joinToString(" · ") }, emptySet(), onSelect = { selected = jsonObject("stem" to it.j()); action = "pull" }, dismiss = { if (action == "variants") action = null })
        }
        "model" -> OwuChoiceSheet("已安装模型", listOf("info" to "查看文件信息", "remove" to "删除模型"), emptySet(), onSelect = { action = it }, dismiss = { if (action == "model") action = null })
        "info" -> OwuMachineLogs("模型文件", { append -> append(admin.request("$route/${owuSegment(selected?.string("name")?.ifBlank { selected?.string("stem").orEmpty() }.orEmpty())}").toString()) }) { action = null }
        "pull", "cancel", "remove" -> { val current = action!!
            OwuMachineAction(if (current == "pull") "下载所选模型" else if (current == "cancel") "停止模型下载" else "删除模型", emptyMap(), warning = if (current == "pull") "$repo · ${selected?.string("stem")}" else if (current == "remove") "删除已安装模型文件。" else null,
                submit = { val result = when (current) {
                    "pull" -> admin.request(route, jsonObject("repo" to repo.j(), "stem" to selected!!.string("stem").j()))
                    "cancel" -> admin.request("$route/pull", method = "DELETE")
                    else -> admin.request("$route/${owuSegment(selected?.string("name")?.ifBlank { selected?.string("stem").orEmpty() }.orEmpty())}", method = "DELETE")
                }; reload++; "服务端返回：$result。可刷新模型列表并查看运行时日志。" }, dismiss = { action = null; reload++ })
        }
    }
}
