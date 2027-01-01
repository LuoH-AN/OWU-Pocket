package com.newoether.agora.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuFolder
import com.newoether.agora.owu.OwuFolderState
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.ui.common.LocalAgoraHaptics
import com.newoether.agora.ui.motion.LocalAgoraMotionPolicy
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class OwuFolderEditor(val folder: OwuFolder? = null, val parentId: String? = null)

@Composable
internal fun OwuFolderPageControls(id: String, page: com.newoether.agora.owu.OwuFolderPage?, enabled: Boolean, viewModel: ChatViewModel) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        page?.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (page?.loading != true && (page == null || page.hasMore || page.error != null)) TextButton(enabled = enabled, onClick = {
            scope.launch {
                try { viewModel.openWebUi.loadFolderChats(id, refresh = page?.let { it.error != null && it.refresh } == true) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* The page retains its error and retry action. */ }
            }
        }) { Text(stringResource(if (page?.error != null) R.string.owu_retry else R.string.owu_load_more)) }
        if (page != null && page.page > 0 && page.ids.isEmpty() && page.error == null && !page.loading)
            Text(stringResource(R.string.owu_folder_empty), style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OwuDrawerFolder(
    folder: OwuFolder,
    depth: Int,
    expanded: Boolean,
    enabled: Boolean,
    viewModel: ChatViewModel,
    onEdit: (OwuFolderEditor) -> Unit,
    onDelete: (OwuFolder) -> Unit,
    onNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalAgoraHaptics.current
    val motionPolicy = LocalAgoraMotionPolicy.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (motionPolicy.allowSpatialTransitions) 180 else 0),
        label = "owuFolderArrowRotation",
    )
    Box(modifier = modifier) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (depth.coerceAtMost(8) * 12).dp)
                .height(44.dp)
                .padding(vertical = 2.dp)
                .clip(CircleShape)
                .combinedClickable(
                    enabled = enabled,
                    hapticFeedbackEnabled = false,
                    onClick = {
                        haptics.selection()
                        viewModel.openWebUi.expandFolder(folder.id, !expanded)
                    },
                    onLongClick = {
                        haptics.longPress()
                        menu = true
                    },
                ),
            color = Color.Transparent,
            shape = CircleShape,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    folder.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onNewChat, enabled = enabled && folder.writable, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.new_chat), Modifier.size(20.dp))
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = arrowRotation },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AgoraDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.new_chat)) },
                leadingIcon = { Icon(Icons.Rounded.Add, null) }, enabled = folder.writable,
                onClick = { menu = false; onNewChat() })
            AgoraDropdownMenuItem(
                text = { Text(stringResource(R.string.owu_new_subfolder)) },
                enabled = folder.writable,
                onClick = { menu = false; onEdit(OwuFolderEditor(parentId = folder.id)) },
            )
            AgoraDropdownMenuItem(
                text = { Text(stringResource(R.string.rename)) },
                enabled = folder.writable,
                onClick = { menu = false; onEdit(OwuFolderEditor(folder)) },
            )
            AgoraDropdownMenuItem(
                text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                enabled = folder.writable,
                onClick = { menu = false; onDelete(folder) },
            )
        }
    }
}

@Composable
internal fun OwuDeleteFolderDialog(folder: OwuFolder, viewModel: ChatViewModel, onDismiss: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.owu_delete_folder, folder.name)) },
        text = { Column {
            Text(stringResource(R.string.owu_delete_folder_description))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { viewModel.openWebUi.deleteFolder(folder.id); onDismiss() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { busy = false }
            }
        }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun OwuNewFolderButton(enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.owu_new_folder))
    }
}

@Composable
internal fun OwuFolderEditorDialog(editor: OwuFolderEditor, viewModel: ChatViewModel, onDismiss: () -> Unit) {
    var name by remember(editor) { mutableStateOf(editor.folder?.name.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(if (editor.folder == null) R.string.owu_new_folder else R.string.owu_rename_folder)) },
        text = {
            Column {
                OutlinedTextField(name, { name = it; error = null }, singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.owu_folder_name)) })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        if (editor.folder == null) viewModel.openWebUi.createFolder(name, editor.parentId)
                        else viewModel.openWebUi.renameFolder(editor.folder.id, name)
                        onDismiss()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun OwuMoveChatDialog(local: String, state: OwuFolderState, viewModel: ChatViewModel, onDismiss: () -> Unit) {
    var selected by remember(local) { mutableStateOf(state.chatFolders[local]) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ungrouped = stringResource(R.string.owu_ungrouped)
    val choices = listOf(null to ungrouped) + state.tree().filter { it.first.writable }.map { (folder, _) ->
        folder.id to state.path(folder.id)
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.owu_move_to_folder)) },
        text = {
            Column {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    choices.forEach { (id, label) ->
                        Row(Modifier.fillMaxWidth().combinedClickable(enabled = !busy, onClick = { selected = id })
                            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected == id, onClick = { selected = id }, enabled = !busy)
                            Text(label, Modifier.weight(1f))
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && selected != state.chatFolders[local] && choices.any { it.first == selected }, onClick = {
                busy = true
                scope.launch {
                    try { viewModel.openWebUi.moveChat(local, selected); onDismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}
