package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.ArrowForward
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import com.newoether.agora.R
import com.newoether.agora.owu.OwuDirectoryListing
import com.newoether.agora.owu.OwuMachineDirectory
import com.newoether.agora.ui.settings.SettingsItem
import com.newoether.agora.ui.components.optionClickable
import com.newoether.agora.ui.motion.MotionAwareCircularProgressIndicator as CircularProgressIndicator
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException

@Composable
internal fun OwuDirectoryPicker(machine: String, local: String?, initial: String, viewModel: ChatViewModel,
    onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    var location by remember(machine, local) { mutableStateOf<OwuMachineDirectory?>(null) }
    var path by remember(machine, local) { mutableStateOf(initial) }
    var requestedPath by remember(machine, local) { mutableStateOf<String?>(null) }
    var listing by remember(machine, local) { mutableStateOf<OwuDirectoryListing?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedPath by remember(machine, local) { mutableStateOf(initial) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(machine, local, requestedPath, reload) {
        busy = true; error = null
        try {
            val current = location ?: viewModel.openWebUi.machineDirectory(machine, local).also { location = it }
            val target = requestedPath ?: current.initialPath(initial)
            check(current.contains(target)) { "请选择终端允许访问的工作目录" }
            val result = viewModel.openWebUi.machineDirectories(machine, target, local)
            path = target; listing = result
            if (result.writable != false && target != selectedPath) { selectedPath = target; onSelect(target) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    fun browse(target: String) { path = target; requestedPath = target; reload++ }
    LaunchedEffect(path) {
        kotlinx.coroutines.delay(350)
        if (!busy && path.isNotBlank() && path != listing?.path) browse(path)
    }
    fun close() {
        if (path != selectedPath && path.isNotBlank() && location?.contains(path) == true && listing?.takeIf { it.path == path }?.writable != false) onSelect(path)
        onDismiss()
    }
    val listState = rememberLazyListState()
    SmoothBottomSheet(onDismissRequest = ::close, contentAtTop = {
        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
    }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.owu_working_directory), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)

        }
    }, content = {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding())) {
                OutlinedTextField(path, { path = it }, enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.owu_working_directory)) },
                    leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                    trailingIcon = { IconButton(enabled = !busy && path.isNotBlank(), onClick = { browse(path) }) { Icon(Icons.Rounded.ArrowForward, stringResource(R.string.owu_browse)) } },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (!busy && path.isNotBlank()) browse(path) }))
                LazyColumn(Modifier.weight(1f), state = listState) {
                    item(key = "parent") {
                        SettingsItem(headlineContent = { Text(stringResource(R.string.owu_parent_directory)) },
                            leadingContent = { Icon(Icons.Rounded.ArrowUpward, null) },
                            modifier = Modifier.optionClickable(enabled = !busy && location?.parent(listing?.path ?: path) != null) {
                                location?.parent(listing?.path ?: path)?.let(::browse)
                            })
                    }
                    item(key = "home") {
                        SettingsItem(headlineContent = { Text(stringResource(R.string.owu_home_directory)) },
                            leadingContent = { Icon(Icons.Rounded.Home, null) },
                            modifier = Modifier.optionClickable(enabled = !busy && location?.home?.takeIf(String::isNotBlank)?.let { location?.contains(it) } == true) {
                                location?.home?.let(::browse)
                            })
                    }
                    if (busy) item(key = "loading") { CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp)) }
                    error?.let { failure -> item(key = "error") {
                        Text(failure, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { reload++ }) { Text(stringResource(R.string.owu_retry)) }
                    } }
                    listing?.let { current ->
                        if (current.writable == false) item(key = "readonly") {
                            Text(stringResource(R.string.owu_directory_read_only), color = MaterialTheme.colorScheme.error)
                        }
                        if (current.directories.isEmpty() && !busy) item(key = "empty") { Text(stringResource(R.string.owu_no_subdirectories)) }
                        items(current.directories, key = { "directory:$it" }) { name ->
                            SettingsItem(headlineContent = { Text(name) }, leadingContent = { Icon(Icons.Rounded.Folder, null) },
                                modifier = Modifier.optionClickable(enabled = !busy) { browse(current.child(name)) })
                        }
                    }
                }
            }
    })
}
