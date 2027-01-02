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
import android.util.Base64

@Composable
internal fun OwuResourceEditor(kind: OwuResourceKind, original: OwuResource?, draft: JsonObject?, viewModel: ChatViewModel,
    onChanged: suspend (OwuResource) -> Unit, dismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    var record by remember { mutableStateOf(original) }
    val initial = original?.raw ?: draft ?: JsonObject(emptyMap())
    var id by remember { mutableStateOf(if (original != null) original.id else initial.string("id")) }
    var name by remember { mutableStateOf(initial.string("name")) }
    var description by remember { mutableStateOf(initial.string("description").ifBlank { initial.obj("meta").string("description") }) }
    var content by remember { mutableStateOf(initial.string("content")) }
    var files by remember { mutableStateOf(initial.array("files").ifEmpty { listOf(jsonObject("path" to "SKILL.md".j(), "content" to content.j())) }.map { it.jsonObject }) }
    var selected by remember { mutableStateOf("SKILL.md") }
    var newPath by remember { mutableStateOf("") }
    var grants by remember { mutableStateOf(initial.array("access_grants")) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val writable = record?.writable(account) ?: (account?.canCreate(kind) == true)
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val form = jsonObject("id" to id.j(), "name" to name.j(), "description" to description.j(),
        "meta" to JsonObject(initial.obj("meta") + ("description" to description.j())), "access_grants" to grants,
        "is_active" to (record?.raw?.get("is_active") ?: JsonPrimitive(true)),
        (if (kind == OwuResourceKind.SKILLS) "files" else "content") to (if (kind == OwuResourceKind.SKILLS) JsonArray(files) else content.j()))
    val valid = id.isNotBlank() && name.isNotBlank() && (kind == OwuResourceKind.SKILLS || content.isNotBlank())
    suspend fun save(value: JsonObject) {
        val client = checkNotNull(viewModel.openWebUi.api)
        val saved = client.saveAdvancedResource(kind, record, value)
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
        record = saved; error = null; onChanged(saved)
    }
    val commit = rememberOwuDirectSave(viewModel, "resource:${kind.route}:${original?.id ?: "create"}", form, writable && record != null && valid, ::save)
    fun putFile(file: JsonObject) { files = files.filterNot { it.string("path") == file.string("path") } + file; selected = file.string("path") }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val bytes = withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                    while (true) { val n = input.read(buffer); if (n < 0) break; require(output.size() + n <= 10 * 1024 * 1024) { "文件不能超过 10 MiB" }; output.write(buffer, 0, n) }; output.toByteArray()
                } }
                val path = newPath.trim().ifBlank { selected }
                val text = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().also { require('\u0000' !in it) } }.getOrNull()
                putFile(jsonObject("path" to path.j(), "content" to (text ?: Base64.encodeToString(bytes, Base64.NO_WRAP)).j(), "encoding" to (if (text == null) "base64".j() else JsonNull)))
                newPath = ""
            } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    SmoothBottomSheet(onDismissRequest = { commit(); dismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Text(name.ifBlank { stringResource(R.string.skills_add) }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (record == null) TextButton(enabled = valid && writable && !busy, onClick = { scope.launch {
                busy = true; try { save(form) } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message } finally { busy = false }
            } }) { Text(stringResource(R.string.owu_create)) }
        }
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(id, { id = it }, readOnly = record != null, enabled = writable && !busy, singleLine = true, label = { Text("ID") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it }, enabled = writable && !busy, label = { Text(stringResource(R.string.skills_name)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(description, { description = it }, enabled = writable && !busy, label = { Text(stringResource(R.string.skills_description)) }, modifier = Modifier.fillMaxWidth())
            if (kind == OwuResourceKind.SKILLS) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { menu = true }) { Text(selected) }
                    AgoraDropdownMenu(menu, { menu = false }) { files.forEach { file -> AgoraDropdownMenuItem(text = { Text(file.string("path")) }, onClick = { selected = file.string("path"); menu = false }) } }
                }
                files.firstOrNull { it.string("path") == selected }?.let { file ->
                    if (file.string("encoding") == "base64") Text(stringResource(R.string.owu_binary_file))
                    else OutlinedTextField(file.string("content"), { putFile(JsonObject(file + ("content" to it.j()))) }, enabled = writable && !busy, minLines = 5, maxLines = 12, modifier = Modifier.fillMaxWidth())
                }
                if (writable) {
                    OutlinedTextField(newPath, { newPath = it }, singleLine = true, label = { Text(stringResource(R.string.owu_file_path)) }, modifier = Modifier.fillMaxWidth())
                    Row {
                        TextButton(enabled = !busy && newPath.isNotBlank() && files.none { it.string("path") == newPath.trim() }, onClick = { putFile(jsonObject("path" to newPath.trim().j(), "content" to "".j())); newPath = "" }) { Text(stringResource(R.string.skills_add)) }
                        TextButton(enabled = !busy, onClick = { upload.launch("*/*") }) { Text(stringResource(R.string.owu_upload_file)) }
                        TextButton(enabled = !busy && selected != "SKILL.md", onClick = { files = files.filterNot { it.string("path") == selected }; selected = "SKILL.md" }) { Text(stringResource(R.string.delete)) }
                        TextButton(enabled = !busy && selected != "SKILL.md" && newPath.isNotBlank() && files.none { it.string("path") == newPath.trim() }, onClick = {
                            val file = files.first { it.string("path") == selected }; files = files.filterNot { it == file }; putFile(JsonObject(file + ("path" to newPath.trim().j()))); newPath = ""
                        }) { Text(stringResource(R.string.owu_rename_file)) }
                    }
                }
            } else OutlinedTextField(content, { content = it }, enabled = writable && !busy, minLines = 5, maxLines = 16, modifier = Modifier.fillMaxWidth())
            if (kind != OwuResourceKind.FUNCTIONS) OwuAccessEditor(grants, writable && !busy) { grants = it }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    })
}
