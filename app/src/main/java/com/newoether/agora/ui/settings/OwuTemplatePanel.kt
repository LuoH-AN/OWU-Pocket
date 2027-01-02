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
internal fun OwuTemplatePanel(admin: OwuMachineAdmin, row: JsonObject, local: String?, dismiss: () -> Unit) {
    val route = "api/v1/machines/templates/${owuSegment(row.string("id"))}"
    var data by remember { mutableStateOf<JsonElement?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var action by remember { mutableStateOf<String?>(null) }
    var template by remember { mutableStateOf<JsonObject?>(null) }
    var templateError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(action) { if (action == "edit") {
        template = null; templateError = null
        try { template = admin.request(route).jsonObject }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { templateError = failure.message }
    } }
    val remote = local?.let(admin.bridge::remoteChat)
    LaunchedEffect(reload) { error = null
        try { data = admin.request(admin.api.query("$route/instance", *listOfNotNull(remote?.let { "chat_id" to it }).toTypedArray())) }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("模板实例", dismiss) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            error?.let { OwuStatusCard(it, true) { reload++ } }
            data?.let { OwuStatusCard(it.toString()) }
            if (data == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button({ action = "start" }, Modifier.weight(1f)) { Text("启动") }
                OutlinedButton({ action = "stop" }, Modifier.weight(1f)) { Text("停止") }
                OutlinedButton({ action = "restart" }, Modifier.weight(1f)) { Text("重启") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton({ action = "instances" }, Modifier.weight(1f)) { Text("全部实例") }
                FilledTonalButton({ action = "edit" }, Modifier.weight(1f)) { Text("编辑模板") }
            }
            Row {
                TextButton({ action = "reset" }) { Text("重置实例") }
                TextButton({ action = "instance" }) { Text("删除实例") }
            }
        }
    })
    when (action) {
        "instances" -> OwuMachineLogs("全部实例", { append -> append(admin.request("$route/instances").toString()) }) { action = null }
        "edit" -> if (template != null) OwuMachineAction("保存模板", mapOf("data" to template!!.obj("data").toString()), warning = "模板数据由 Open Terminal 校验，修改需要写权限。", submit = { values ->
            val body = wireJson.parseToJsonElement(values.getValue("data")).jsonObject
            admin.request(route, jsonObject("data" to body), "PATCH"); null
        }, dismiss = { action = null; reload++ }) else SmoothBottomSheet(onDismissRequest = { action = null }, contentAtTop = { true }, header = { OwuSheetHeader("读取模板", { action = null }) }, content = {
            Column(Modifier.fillMaxWidth().padding(16.dp)) { if (templateError == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else OwuStatusCard(templateError!!, true) }
        })
        null -> Unit
        else -> { val current = action!!
            OwuMachineAction(when (current) { "start" -> "启动实例"; "stop" -> "停止实例"; "restart" -> "重启实例"; "reset" -> "重置实例"; else -> "删除实例" },
                linkedMapOf("user_id" to "", "chat_id" to remote.orEmpty(), "model_id" to ""), mapOf("user_id" to "实例用户 ID（留空当前账户）", "chat_id" to "聊天 ID（按模板范围填写）", "model_id" to "模型 ID（按模板范围填写）"),
                warning = if (current in setOf("reset", "instance")) "此操作会删除当前实例的数据。" else null,
                submit = { values -> val body = machineFields(values.filterValues(String::isNotBlank)); val result = admin.request("$route/$current", body, if (current == "instance") "DELETE" else "POST"); "服务端返回：$result" }, dismiss = { action = null; reload++ })
        }
    }
}
