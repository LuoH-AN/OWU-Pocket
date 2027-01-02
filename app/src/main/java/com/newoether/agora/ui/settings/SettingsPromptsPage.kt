package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.*
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

@Composable
fun SettingsPromptsPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val prompts by viewModel.settings.systemPrompts.collectAsState()
    val active by viewModel.settings.activeSystemPromptId.collectAsState()
    val syncError by viewModel.openWebUi.libraryError.collectAsState()
    val context = LocalContext.current
    var editor by remember(account) { mutableStateOf<SystemPromptEntry?>(null) }
    var deletion by remember { mutableStateOf<SystemPromptEntry?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val duplicateTitle = stringResource(R.string.prompts_duplicate_title, "__TITLE__")
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { viewModel.emitSnackbar(failure.message ?: failure.toString()) }
            finally { busy = false }
        }
    }
    val importedCommands = remember(account?.server, account?.id) { mutableSetOf<String>() }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) run {
            val source = withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openInputStream(uri)).use {
                val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) { val n = it.read(buffer); if (n < 0) break; require(output.size() + n <= 8 * 1024 * 1024) { "提示词文件不能超过 8 MiB" }; output.write(buffer, 0, n) }; val bytes = output.toByteArray(); require(bytes.size <= 8 * 1024 * 1024) { "提示词文件不能超过 8 MiB" }; String(bytes, Charsets.UTF_8)
            } }
            try { val count = viewModel.openWebUi.importPrompts(wireJson.parseToJsonElement(source), importedCommands); viewModel.emitSnackbar("已导入 $count 条提示词") }
            finally { viewModel.openWebUi.refreshPrompts() }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run {
            val client = checkNotNull(viewModel.openWebUi.api); val rows = client.prompts()
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(JsonArray(rows).toString().toByteArray(Charsets.UTF_8)) } }
        }
    }
    LaunchedEffect(account?.server, account?.id) {
        if (account != null) run { viewModel.openWebUi.refreshPrompts() }
    }
    LaunchedEffect(syncError) { syncError?.let { viewModel.emitSnackbar(it) } }
    GuardedAnimatedContent(targetState = editor, forward = editor != null, contentKey = { it?.id }) { entry ->
        if (entry != null) {
            val raw = viewModel.openWebUi.promptRecords[entry.id]
            var command by remember(entry.id) { mutableStateOf(raw?.string("command").orEmpty()) }
            var tags by remember(entry.id) { mutableStateOf(raw?.array("tags")?.mapNotNull { (it as? JsonPrimitive)?.content }?.joinToString(", ").orEmpty()) }
            var grants by remember(entry.id) { mutableStateOf(raw?.array("access_grants") ?: JsonArray(emptyList())) }
            var variables by remember(entry.id) { mutableStateOf(raw?.obj("data")?.obj("agora_variables") ?: JsonObject(emptyMap())) }
            var created by remember(entry.id) { mutableStateOf(raw != null) }
            SettingsSecondaryPane {
                SystemPromptEditorPage(entry = entry, saveEnabled = !busy,
                    onSave = { title, system, user, assistant ->
                        val nextCommand = command; val nextTags = tags; val nextGrants = grants; val nextVariables = variables
                        viewModel.openWebUi.autosave.submit(null, "prompt:${entry.id}", { viewModel.emitSnackbar(it) }) {
                            viewModel.openWebUi.savePrompt(entry, title, system, user, assistant, nextCommand,
                                nextTags.split(',', '，').map(String::trim).filter(String::isNotBlank), nextGrants, nextVariables)
                            created = true
                        }
                    }, onBack = { editor = null }, showDocFab = false, directSave = created,
                    changeKey = listOf(command, tags, grants, variables), extraContent = { content ->
                        OwuSaveStatus(viewModel, "prompt:${entry.id}")
                        OwuPromptMetadata(command, tags, grants, { command = it }, { tags = it }, { grants = it }, content, variables, { variables = it })
                    })
            }
        } else PromptList(prompts, active,
            onSelectPrompt = { viewModel.settings.setActiveSystemPrompt(it) },
            onEdit = { if (!busy) editor = it },
            onDuplicate = { if (!busy) editor = it.duplicateAsDraft(duplicateTitle.replace("__TITLE__", it.title)) },
            onAdd = { if (!busy) editor = SystemPromptEntry(title = "") },
            onDeleteRequest = { if (!busy) deletion = it }, onBack = onBack,
            onRefresh = { run { viewModel.openWebUi.refreshPrompts() } },
            onImport = { importer.launch("application/json") }, onExport = { exporter.launch("OpenWebUI-prompts.json") },
            record = { viewModel.openWebUi.promptRecords[it.id] },
            canEdit = viewModel.openWebUi::promptWritable)
    }
    deletion?.let { entry ->
        AlertDialog(containerColor = MaterialTheme.colorScheme.surfaceContainer,
            onDismissRequest = { if (!busy) deletion = null },
            title = { Text(stringResource(R.string.prompts_delete_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.prompts_delete_text, entry.title)) },
            confirmButton = { TextButton(enabled = !busy, onClick = { run {
                viewModel.openWebUi.deletePrompt(entry); deletion = null
            } }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.provider_delete)) } },
            dismissButton = { TextButton(onClick = { deletion = null }, enabled = !busy) { Text(stringResource(R.string.provider_cancel)) } })
    }
}

private fun SystemPromptEntry.duplicateAsDraft(title: String): SystemPromptEntry =
    copy(
        id = UUID.randomUUID().toString(),
        title = title,
        content = "",
        systemItems = resolvedSystemItems.copyWithNewIds(),
        userItems = resolvedUserItems.copyWithNewIds(),
        assistantItems = resolvedAssistantItems.copyWithNewIds(),
        userPrependItems = emptyList(),
        userPostpendItems = emptyList(),
    )

private fun List<PromptTemplateItem>.copyWithNewIds(): List<PromptTemplateItem> =
    map { it.copy(id = UUID.randomUUID().toString()) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptList(
    systemPrompts: List<SystemPromptEntry>,
    activeSystemPromptId: String?,
    onSelectPrompt: (String) -> Unit,
    onEdit: (SystemPromptEntry) -> Unit,
    onDuplicate: (SystemPromptEntry) -> Unit,
    onAdd: () -> Unit,
    onDeleteRequest: (SystemPromptEntry) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    canEdit: (SystemPromptEntry) -> Boolean,
    onImport: () -> Unit, onExport: () -> Unit,
    record: (SystemPromptEntry) -> JsonObject?,
) {
    CollapsingSettingsScaffold(
        title = stringResource(R.string.prompts_title),
        onBack = onBack,
        actions = {
            var menu by remember { mutableStateOf(false) }
            IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, stringResource(R.string.prompts_add)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.options)) }
                AgoraDropdownMenu(menu, { menu = false }) {
                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_prompt_import)) }, onClick = { menu = false; onImport() })
                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_prompt_export)) }, onClick = { menu = false; onExport() })
                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.retry)) }, onClick = { menu = false; onRefresh() })
                }
            }
        }
    ) {
            var tag by remember { mutableStateOf<String?>(null) }
            val allTags = systemPrompts.flatMap { record(it)?.array("tags").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content } }.distinct()
            if (allTags.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { allTags.forEach { item -> FilterChip(selected = tag == item, onClick = { tag = item.takeUnless { tag == item } }, label = { Text(item) }) } }
            val promptItems: List<@Composable () -> Unit> = buildList {
                if (systemPrompts.isEmpty()) {
                    add {
                        SettingsItem(
                            headlineContent = { Text(stringResource(R.string.prompts_empty_title), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            supportingContent = { Text(stringResource(R.string.prompts_empty_desc), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
                            leadingContent = { Icon(Icons.Rounded.Psychology, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)) },
                            modifier = Modifier.heightIn(min = 64.dp)
                        )
                    }
                }
                systemPrompts.filter { entry -> tag == null || record(entry)?.array("tags")?.contains(tag!!.j()) == true }.forEach { entry ->
                    add {
                        var showMenu by remember { mutableStateOf(false) }
                        SettingsItem(
                            headlineContent = { Text(entry.title, fontWeight = FontWeight.Medium) },
                            supportingContent = {
                                val preview = entry.resolvedSystemItems
                                    .firstOrNull { it.value.isNotBlank() }
                                    ?.value
                                    ?: entry.content
                                val text = record(entry)?.string("command")?.takeIf(String::isNotBlank)?.let { "/$it · $preview" } ?: preview.ifBlank { stringResource(R.string.prompts_empty_preview) }
                                Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                RadioButton(selected = entry.id == activeSystemPromptId, onClick = { onSelectPrompt(entry.id) }, modifier = Modifier.size(24.dp))
                            },
                            trailingContent = {
                                Box {
                                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.options), modifier = Modifier.size(18.dp))
                                    }
                                    AgoraDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 16.dp) {
                                        if (canEdit(entry)) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_edit)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { showMenu = false; onEdit(entry) })
                                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.prompts_duplicate)) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.scale(0.9f)) }, onClick = { showMenu = false; onDuplicate(entry) })
                                        if (canEdit(entry)) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_delete), color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { showMenu = false; onDeleteRequest(entry) })
                                    }
                                }
                            },
                            leadingSpacing = 16.dp,
                            modifier = Modifier.clickable { onSelectPrompt(entry.id) }
                        )
                    }
                }

                add {
                    SettingsAddItem(
                        label = stringResource(R.string.prompts_add),
                        onClick = onAdd,
                    )
                }
            }
            SettingsGroupColumn {
                SettingsGroup(title = stringResource(R.string.prompts_title), items = promptItems)
            }
    }
}
