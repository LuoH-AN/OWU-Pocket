package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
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

@Composable
fun SettingsPromptsPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val prompts by viewModel.settings.systemPrompts.collectAsState()
    val active by viewModel.settings.activeSystemPromptId.collectAsState()
    val syncError by viewModel.openWebUi.libraryError.collectAsState()
    var editor by remember { mutableStateOf<SystemPromptEntry?>(null) }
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
    LaunchedEffect(syncError) { syncError?.let { viewModel.emitSnackbar(it) } }
    GuardedAnimatedContent(targetState = editor, forward = editor != null, contentKey = { it?.id }) { entry ->
        if (entry != null) {
            SettingsSecondaryPane {
                SystemPromptEditorPage(entry = entry, saveEnabled = !busy,
                    onSave = { title, system, user, assistant -> run {
                        viewModel.openWebUi.savePrompt(entry, title, system, user, assistant)
                        editor = null
                    } }, onBack = { if (!busy) editor = null }, showDocFab = false)
            }
        } else PromptList(prompts, active,
            onSelectPrompt = { viewModel.settings.setActiveSystemPrompt(it) },
            onEdit = { if (!busy) editor = it },
            onDuplicate = { if (!busy) editor = it.duplicateAsDraft(duplicateTitle.replace("__TITLE__", it.title)) },
            onAdd = { if (!busy) editor = SystemPromptEntry(title = "") },
            onDeleteRequest = { if (!busy) deletion = it }, onBack = onBack,
            onRefresh = { run { viewModel.openWebUi.refreshPrompts() } },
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
) {
    CollapsingSettingsScaffold(
        title = stringResource(R.string.prompts_title),
        onBack = onBack
    ) {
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
                systemPrompts.forEach { entry ->
                    add {
                        var showMenu by remember { mutableStateOf(false) }
                        SettingsItem(
                            headlineContent = { Text(entry.title, fontWeight = FontWeight.Medium) },
                            supportingContent = {
                                val preview = entry.resolvedSystemItems
                                    .firstOrNull { it.value.isNotBlank() }
                                    ?.value
                                    ?: entry.content
                                val text = preview.ifBlank { stringResource(R.string.prompts_empty_preview) }
                                Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                RadioButton(selected = entry.id == activeSystemPromptId, onClick = { onSelectPrompt(entry.id) }, modifier = Modifier.size(24.dp))
                            },
                            trailingContent = {
                                Box {
                                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(24.dp)) {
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
                            modifier = Modifier.clickable { onSelectPrompt(entry.id) }.padding(start = 8.dp)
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
                SettingsGroup(title = "", items = listOf {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.owu_refresh)) }, modifier = Modifier.clickable { onRefresh() })
                })
                SettingsGroup(title = stringResource(R.string.prompts_title), items = promptItems)
            }
    }
}
