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
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** Match the runtime URL against the server's current ordered Ollama connections before each mutation. */
@Composable
internal fun OwuOllamaModels(admin: OwuMachineAdmin, runtime: JsonObject, dismiss: () -> Unit) {
    var models by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var action by remember { mutableStateOf<String?>(null) }
    var model by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    suspend fun index(): Int {
        val urls = admin.request("ollama/config").jsonObject.array("OLLAMA_BASE_URLS").map { it.jsonPrimitive.content.trimEnd('/') }
        return urls.indexOf(runtime.string("url").trimEnd('/')).also { require(it >= 0) { "此运行时的 Ollama 连接尚未启用或已变化，请刷新运行时" } }
    }
    LaunchedEffect(reload) { try { models = admin.request("ollama/api/tags/${index()}").jsonObject.array("models").map { it.jsonObject } }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("Ollama 模型", dismiss) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Button({ action = "pull" }, enabled = job?.isActive != true) { Text("下载模型") }; OutlinedButton({ reload++ }) { Text("刷新") } }
            error?.let { OwuStatusCard(it, true) { error = null; reload++ } }
            progress?.let { OwuStatusCard(it) }
            if (job?.isActive == true) { LinearProgressIndicator(Modifier.fillMaxWidth()); TextButton({ job?.cancel(); progress = "本机等待已停止；Ollama 下载可能继续，请刷新结果。" }) { Text("停止本机等待") } }
            models.forEach { row -> OwuValueRow(row.string("name"), row["size"]?.let { "$it 字节" }.orEmpty(), job?.isActive != true) { model = row.string("name"); action = "model" } }
        }
    })
    when (action) {
        "model" -> OwuChoiceSheet(model, listOf("show" to "模型信息", "delete" to "删除模型"), emptySet(), onSelect = { action = it }, dismiss = { if (action == "model") action = null })
        "show" -> OwuMachineLogs("模型信息", { append -> append(admin.request("ollama/api/show/${index()}", jsonObject("model" to model.j())).toString()) }) { action = null }
        "pull" -> OwuMachineAction("开始模型下载", mapOf("model" to ""), mapOf("model" to "Ollama 模型名称与标签"), submit = { values ->
            val idx = index(); val fixed = values.getValue("model").trim(); require(fixed.isNotBlank())
            job = scope.launch { try {
                admin.checkCurrent(); var success = false
                admin.api.transfer("ollama/api/pull/$idx", jsonObject("model" to fixed.j()).toString().toRequestBody("application/json".toMediaType())) { response ->
                    val source = response.body.source()
                    while (!source.exhausted()) { val line = source.readUtf8LineStrict(1024 * 1024); val data = wireJson.parseToJsonElement(line).jsonObject
                        data.string("error").takeIf(String::isNotBlank)?.let { throw java.io.IOException(it) }
                        if (data.string("status") == "success") success = true
                        scope.launch { progress = data.toString() }
                    }
                }; admin.checkCurrent(); progress = if (success) "Ollama 返回下载成功" else "下载流已结束，未收到成功状态，请刷新模型列表"; reload++
            } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
            null
        }, dismiss = { action = null })
        "delete" -> OwuMachineAction("删除 Ollama 模型", emptyMap(), warning = "删除 $model 的远端模型文件。", submit = { admin.request("ollama/api/delete/${index()}", jsonObject("model" to model.j()), "DELETE"); reload++; null }, dismiss = { action = null })
    }
}
