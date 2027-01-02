package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
    var toolMenu by remember { mutableStateOf(false) }
    var knowledgeMenu by remember { mutableStateOf(false) }
    var capabilitiesOpen by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var avatarAddress by remember { mutableStateOf(false) }
    var invalidParameters by remember { mutableStateOf<Set<String>>(emptySet()) }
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
    val valid = name.isNotBlank() && id.isNotBlank() && parsed != null && invalidParameters.isEmpty() && (account?.role == "admin" || base.isNotBlank())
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
    val close = { if (!busy) { commit(); dismiss() } }
    val none = stringResource(R.string.owu_none)
    val summary: (Int) -> String = { count -> if (count == 0) none else context.getString(R.string.owu_ui_selected_count, count) }
    SmoothBottomSheet(onDismissRequest = close, contentAtTop = { scroll.value == 0 }, header = {
        OwuSheetHeader(stringResource(R.string.owu_server_model), close, closeEnabled = !busy) {
            if (record == null) TextButton(enabled = valid && writable && !busy, onClick = { scope.launch {
                busy = true; try { save(form) } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message } finally { busy = false }
            } }) { Text(stringResource(R.string.owu_create)) }
        }
    }, content = {
        SettingsGroupColumn(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = smoothSheetBottomPadding())) {
            OwuFormSection(stringResource(R.string.owu_ui_basic)) {
                OutlinedTextField(name, { name = it }, enabled = writable && !busy, singleLine = true, label = { Text(stringResource(R.string.skills_name)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(id, { id = it }, readOnly = record != null, enabled = writable && !busy, singleLine = true, label = { Text(stringResource(R.string.owu_model_id)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, enabled = writable && !busy, minLines = 2, maxLines = 4, label = { Text(stringResource(R.string.skills_description)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            }
            SettingsGroup(title = "", items = listOf({
                OwuValueRow(stringResource(R.string.owu_base_model), bases.firstOrNull { it.id == base }?.name ?: base.ifBlank { none }, writable && !busy) { baseMenu = true }
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_avatar)) }, supportingContent = { Text(stringResource(if (image.isBlank()) R.string.owu_ui_unset else R.string.owu_ui_set)) },
                    trailingContent = { IconButton(enabled = writable && !busy, onClick = { avatar.launch("image/*") }) { Icon(Icons.Rounded.Upload, stringResource(R.string.owu_upload_avatar)) } },
                    modifier = Modifier.clickable(enabled = writable && !busy) { avatarAddress = !avatarAddress })
            }))
            if (avatarAddress) OwuFormSection("") { OutlinedTextField(image, { image = it }, enabled = writable && !busy, singleLine = true, label = { Text(stringResource(R.string.owu_avatar)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) }
            OwuFormSection(stringResource(R.string.owu_system_prompt)) {
                OutlinedTextField(system, { system = it }, enabled = writable && !busy, minLines = 4, maxLines = 10, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            }
            SettingsGroup(title = stringResource(R.string.owu_ui_defaults), items = listOf({
                OwuValueRow(stringResource(R.string.owu_capabilities), summary(listOf("vision", "file_context", "citations", "web_search", "code_interpreter", "image_generation", "builtin_tools").count { (capabilities[it] as? JsonPrimitive)?.booleanOrNull != false }), writable && !busy) { capabilitiesOpen = !capabilitiesOpen }
            }, {
                OwuValueRow(stringResource(R.string.tools), summary(tools.size), writable && !busy) { toolMenu = true }
            }, {
                OwuValueRow(stringResource(R.string.owu_knowledge), summary(knowledge.size), writable && !busy) { knowledgeMenu = true }
            }))
            if (capabilitiesOpen) SettingsGroup(title = stringResource(R.string.owu_capabilities), items =
                listOf("vision" to R.string.owu_cap_vision, "file_context" to R.string.owu_cap_files, "citations" to R.string.owu_cap_citations,
                    "web_search" to R.string.owu_cap_search, "code_interpreter" to R.string.owu_cap_code, "image_generation" to R.string.owu_cap_images, "builtin_tools" to R.string.tools).map { (key, label) -> {
                    OwuToggleRow(stringResource(label), (capabilities[key] as? JsonPrimitive)?.booleanOrNull ?: true, writable && !busy) { capabilities = JsonObject(capabilities + (key to JsonPrimitive(it))) }
                } })
            SettingsGroup(title = stringResource(R.string.owu_default_features), items = listOf("web_search" to R.string.owu_cap_search, "code_interpreter" to R.string.owu_cap_code, "image_generation" to R.string.owu_cap_images).map { (key, label) -> {
                OwuToggleRow(stringResource(label), key.j() in features, writable && !busy) { checked -> features = JsonArray(if (checked) (features + key.j()).distinct() else features - key.j()) }
            } })
            OwuFormSection(stringResource(R.string.owu_ui_parameters)) {
                listOf("temperature" to R.string.local_temperature, "top_p" to R.string.local_top_p, "max_tokens" to R.string.local_max_tokens).forEach { (key, label) ->
                    var input by remember(key, parsed?.get(key)) { mutableStateOf((parsed?.get(key) as? JsonPrimitive)?.content.orEmpty()) }
                    OutlinedTextField(input, { entered ->
                        input = entered
                        val number = if (key == "max_tokens") entered.toLongOrNull()?.takeIf { it > 0 }?.let(::JsonPrimitive) else entered.toDoubleOrNull()?.takeIf(Double::isFinite)?.let(::JsonPrimitive)
                        val invalid = entered.isNotBlank() && number == null
                        invalidParameters = if (invalid) invalidParameters + key else invalidParameters - key
                        if (!invalid && parsed != null) extra = JsonObject(if (entered.isBlank()) parsed - key else parsed + (key to checkNotNull(number))).toString()
                    }, enabled = writable && !busy && parsed != null, singleLine = true, label = { Text(stringResource(label)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                }
                TextButton(onClick = { advanced = !advanced }) { Text(stringResource(R.string.owu_ui_advanced)) }
                if (advanced) OutlinedTextField(extra, { extra = it; invalidParameters = emptySet() }, enabled = writable && !busy, minLines = 3, maxLines = 10, isError = parsed == null,
                    label = { Text("JSON") }, shape = RoundedCornerShape(16.dp), supportingText = if (parsed == null) ({ Text(stringResource(R.string.owu_invalid_json)) }) else null, modifier = Modifier.fillMaxWidth())
            }
            OwuAccessEditor(grants, writable && !busy) { grants = it }
            OwuSaveStatus(viewModel, "model:${original?.id ?: "create"}")
            if (invalidParameters.isNotEmpty()) OwuStatusCard(stringResource(R.string.owu_ui_invalid_number), true)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { OwuStatusCard(it, true) }
        }
    })
    if (baseMenu) OwuChoiceSheet(stringResource(R.string.owu_base_model),
        (if (account?.role == "admin") listOf("" to none) else emptyList()) + bases.filter { it.id != id && !it.id.startsWith("agent:") }.map { it.id to it.name }, setOf(base), onSelect = { base = it }) { baseMenu = false }
    if (toolMenu) OwuChoiceSheet(stringResource(R.string.tools), catalogTools.map { it.id to it.name } + tools.map { it.jsonPrimitive.content }.filter { id -> catalogTools.none { it.id == id } }.map { it to it },
        tools.map { it.jsonPrimitive.content }.toSet(), true, onSelect = { key -> tools = JsonArray(if (key.j() in tools) tools - key.j() else tools + key.j()) }) { toolMenu = false }
    if (knowledgeMenu) OwuChoiceSheet(stringResource(R.string.owu_knowledge), catalogKnowledge.map { it.id to it.name } + knowledge.mapNotNull { (it as? JsonObject)?.let { row -> row.string("id") to row.string("name").ifBlank { row.string("id") } } },
        knowledge.mapNotNull { (it as? JsonObject)?.string("id") }.toSet(), true, onSelect = { key ->
            val selected = knowledge.any { (it as? JsonObject)?.string("id") == key }
            knowledge = JsonArray(if (selected) knowledge.filterNot { (it as? JsonObject)?.string("id") == key } else knowledge + jsonObject("id" to key.j(), "name" to (catalogKnowledge.firstOrNull { it.id == key }?.name ?: key).j(), "type" to "collection".j()))
        }) { knowledgeMenu = false }
}
