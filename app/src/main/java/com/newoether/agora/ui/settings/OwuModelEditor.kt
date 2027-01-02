package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuModelEditor(original: OwuChoice?, bases: List<OwuChoice>, viewModel: ChatViewModel,
    onChanged: suspend () -> Unit, dismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    var record by remember { mutableStateOf(original) }
    var id by remember { mutableStateOf(original?.id.orEmpty()) }
    var name by remember { mutableStateOf(original?.name.orEmpty()) }
    var base by remember { mutableStateOf(original?.raw?.string("base_model_id").orEmpty()) }
    var description by remember { mutableStateOf(original?.raw?.obj("meta")?.string("description").orEmpty()) }
    var image by remember { mutableStateOf(original?.raw?.obj("meta")?.string("profile_image_url").orEmpty()) }
    var params by remember { mutableStateOf(original?.raw?.obj("params") ?: JsonObject(emptyMap())) }
    var system by remember { mutableStateOf(params.string("system")) }
    var extra by remember { mutableStateOf(JsonObject(params - "system").toString()) }
    var capabilities by remember { mutableStateOf(original?.raw?.obj("meta")?.obj("capabilities") ?: JsonObject(emptyMap())) }
    var tools by remember { mutableStateOf(original?.raw?.obj("meta")?.array("toolIds") ?: JsonArray(emptyList())) }
    var knowledge by remember { mutableStateOf(original?.raw?.obj("meta")?.array("knowledge") ?: JsonArray(emptyList())) }
    var features by remember { mutableStateOf(original?.raw?.obj("meta")?.array("defaultFeatureIds") ?: JsonArray(emptyList())) }
    var grants by remember { mutableStateOf(original?.raw?.array("access_grants") ?: JsonArray(emptyList())) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var baseMenu by remember { mutableStateOf(false) }
    val catalogTools by viewModel.openWebUi.tools.collectAsState()
    val catalogKnowledge by viewModel.openWebUi.knowledge.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val writable = record == null || record!!.modelWritable(account)
    val parsed = runCatching { wireJson.parseToJsonElement(extra).jsonObject }.getOrNull()
    val form = JsonObject(mapOf(
        "id" to id.j(), "name" to name.j(), "base_model_id" to (base.takeIf(String::isNotBlank)?.j() ?: JsonNull),
        "params" to JsonObject((parsed ?: params) + ("system" to system.j())),
        "meta" to JsonObject(record?.raw?.obj("meta").orEmpty() + mapOf("description" to description.j(),
            "profile_image_url" to (image.takeIf(String::isNotBlank)?.j() ?: JsonNull), "capabilities" to capabilities,
            "toolIds" to tools, "knowledge" to knowledge, "defaultFeatureIds" to features)), "access_grants" to grants, "is_active" to (record?.raw?.get("is_active") ?: JsonPrimitive(true))))
    val valid = name.isNotBlank() && id.isNotBlank() && parsed != null && (account?.role == "admin" || base.isNotBlank())
    suspend fun save(value: JsonObject) {
        val client = checkNotNull(viewModel.openWebUi.api)
        val saved = client.saveWorkspaceModel(record, value)
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        record = saved; error = null; onChanged()
    }
    val commit = rememberOwuDirectSave(viewModel, "model:${original?.id ?: "create"}", form, writable && record != null && valid, ::save)
    val avatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val client = checkNotNull(viewModel.openWebUi.api)
                val bytes = withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                    while (true) { val n = input.read(buffer); if (n < 0) break; require(output.size() + n <= 5 * 1024 * 1024) { "头像不能超过 5 MiB" }; output.write(buffer, 0, n) }; output.toByteArray()
                } }
                val uploaded = client.upload("avatar", context.contentResolver.getType(uri) ?: "image/png", bytes, process = false)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                check(uploaded.string("id").isNotBlank()) { "OpenWebUI 未确认头像上传" }
                image = "/api/v1/files/${uploaded.string("id")}/content"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { try { viewModel.openWebUi.refreshTools(); viewModel.openWebUi.refreshKnowledge() }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { commit(); dismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.owu_server_model), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (record == null) TextButton(enabled = valid && !busy, onClick = { scope.launch {
                busy = true; try { save(form) } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message } finally { busy = false }
            } }) { Text(stringResource(R.string.owu_create)) }
        }
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(id, { id = it }, readOnly = record != null, enabled = writable && !busy, singleLine = true, label = { Text(stringResource(R.string.owu_model_id)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it }, enabled = writable && !busy, singleLine = true, label = { Text(stringResource(R.string.skills_name)) }, modifier = Modifier.fillMaxWidth())
            Box {
                TextButton(enabled = writable && !busy, onClick = { baseMenu = true }) { Text(stringResource(R.string.owu_base_model) + ": " + base) }
                AgoraDropdownMenu(baseMenu, { baseMenu = false }) {
                    if (account?.role == "admin") AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_none)) }, onClick = { base = ""; baseMenu = false })
                    bases.filter { it.id != id && !it.id.startsWith("agent:") }.forEach { model -> AgoraDropdownMenuItem(text = { Text(model.name) }, onClick = { base = model.id; baseMenu = false }) }
                }
            }
            OutlinedTextField(description, { description = it }, enabled = writable && !busy, label = { Text(stringResource(R.string.skills_description)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(image, { image = it }, enabled = writable && !busy, singleLine = true, label = { Text(stringResource(R.string.owu_avatar)) }, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = writable && !busy, onClick = { avatar.launch("image/*") }) { Text(stringResource(R.string.owu_upload_avatar)) }
            OutlinedTextField(system, { system = it }, enabled = writable && !busy, minLines = 3, maxLines = 8, label = { Text(stringResource(R.string.owu_system_prompt)) }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.owu_capabilities), style = MaterialTheme.typography.titleSmall)
            listOf("vision" to R.string.owu_cap_vision, "file_context" to R.string.owu_cap_files, "citations" to R.string.owu_cap_citations,
                "web_search" to R.string.owu_cap_search, "code_interpreter" to R.string.owu_cap_code, "image_generation" to R.string.owu_cap_images,
                "builtin_tools" to R.string.tools).forEach { (key, label) ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(stringResource(label), Modifier.weight(1f))
                    Switch((capabilities[key] as? JsonPrimitive)?.booleanOrNull ?: true, enabled = writable && !busy,
                        onCheckedChange = { capabilities = JsonObject(capabilities + (key to JsonPrimitive(it))) })
                }
            }
            Text(stringResource(R.string.owu_default_features), style = MaterialTheme.typography.titleSmall)
            listOf("web_search" to R.string.owu_cap_search, "code_interpreter" to R.string.owu_cap_code, "image_generation" to R.string.owu_cap_images).forEach { (key, label) ->
                FilterChip(features.contains(key.j()), { features = JsonArray(if (key.j() in features) features - key.j() else features + key.j()) }, label = { Text(stringResource(label)) }, enabled = writable && !busy)
            }
            Text(stringResource(R.string.tools), style = MaterialTheme.typography.titleSmall)
            catalogTools.forEach { tool -> FilterChip(tool.id.j() in tools, { tools = JsonArray(if (tool.id.j() in tools) tools - tool.id.j() else tools + tool.id.j()) }, label = { Text(tool.name) }, enabled = writable && !busy) }
            Text(stringResource(R.string.owu_knowledge), style = MaterialTheme.typography.titleSmall)
            catalogKnowledge.forEach { item ->
                val checked = knowledge.any { (it as? JsonObject)?.string("id") == item.id }
                FilterChip(checked, { knowledge = JsonArray(if (checked) knowledge.filterNot { (it as? JsonObject)?.string("id") == item.id }
                    else knowledge + jsonObject("id" to item.id.j(), "name" to item.name.j(), "type" to "collection".j())) }, label = { Text(item.name) }, enabled = writable && !busy)
            }
            OutlinedTextField(extra, { extra = it }, enabled = writable && !busy, minLines = 3, maxLines = 8, isError = parsed == null,
                label = { Text(stringResource(R.string.owu_generation_parameters)) }, supportingText = if (parsed == null) ({ Text(stringResource(R.string.owu_invalid_json)) }) else null, modifier = Modifier.fillMaxWidth())
            OwuAccessEditor(grants, writable && !busy) { grants = it }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    })
}
