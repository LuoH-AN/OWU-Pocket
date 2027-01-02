package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

@Composable
internal fun OwuKnowledgeDirectoryPicker(knowledge: String, viewModel: ChatViewModel, excluded: String? = null,
    onSelect: (String?) -> Unit, dismiss: () -> Unit) {
    var directory by remember { mutableStateOf<String?>(null) }
    var listing by remember { mutableStateOf(JsonObject(emptyMap())) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(directory, attempt) {
        busy = true; error = null
        try {
            val client = checkNotNull(viewModel.openWebUi.api)
            val loaded = client.knowledgeFiles(knowledge, directory, "", 1)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; listing = loaded; list.scrollToItem(0)
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }, header = {
        OwuSheetHeader(stringResource(R.string.owu_ui_choose_directory), dismiss) {
            TextButton(enabled = !busy && error == null && (directory == null || directory != excluded), onClick = { onSelect(directory); dismiss() }) { Text(stringResource(R.string.owu_ui_choose_here)) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !busy, onClick = { directory = null }) { Text(stringResource(R.string.owu_root_directory)) }
            listing.array("breadcrumbs").forEach { crumb -> TextButton(enabled = !busy, onClick = { directory = crumb.jsonObject.string("id") }) { Text(crumb.jsonObject.string("name")) } }
        }
    }, content = {
        LazyColumn(state = list, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = smoothSheetBottomPadding())) {
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message -> item { OwuStatusCard(message, true) { attempt++ } } }
            val rows = listing.array("directories").map { it.jsonObject }.filter { it.string("id") != excluded }
            if (!busy && error == null && rows.isEmpty()) item { OwuStatusCard(stringResource(R.string.owu_ui_no_subdirectories)) }
            rows.forEachIndexed { index, row -> item(key = row.string("id")) {
                SettingsGroupRow(index, rows.size) { SettingsItem(headlineContent = { Text(row.string("name"), maxLines = 2) }, leadingContent = { Icon(Icons.Rounded.Folder, null) },
                    trailingContent = { Icon(Icons.Rounded.ChevronRight, null) }, modifier = Modifier.heightIn(min = 64.dp).clickable(enabled = !busy) { directory = row.string("id") }) }
            } }
        }
    })
}
