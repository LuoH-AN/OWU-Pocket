package com.newoether.agora.ui.chat

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import com.newoether.agora.ui.settings.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OwuChatExportSheet(viewModel: ChatViewModel, owner: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val loading by viewModel.isLoading.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(-1) }
    var failure by remember { mutableStateOf<String?>(null) }
    val labels = listOf(R.string.owu_export_chat_json, R.string.owu_export_chat_markdown, R.string.owu_export_chat_pdf)
    val notice = stringResource(R.string.owu_export_references_notice)
    fun share(index: Int) {
                if (busy || loading) return
                val target = owner
                val client = viewModel.openWebUi.api
                busy = true; failure = null; selected = index
                viewModel.openWebUi.scope.launch {
                    var file: File? = null
                    try {
                        checkNotNull(client) { "请先连接 OpenWebUI" }
                        val chat = if (viewModel.openWebUi.messageSync.isTemporary(target)) {
                            viewModel.openWebUi.messageSync.snapshots.value[target] ?: viewModel.openWebUi.remoteChats[target] ?: error("临时聊天已结束")
                        } else client.chat(checkNotNull(viewModel.openWebUi.remoteChat(target)) { "会话尚未同步" })
                        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                        val extension = listOf("json", "md", "pdf")[index]
                        file = withContext(Dispatchers.IO) {
                            val directory = File(context.cacheDir, "shared").apply { mkdirs() }
                            File.createTempFile("OpenWebUI-", ".$extension", directory).also { destination ->
                                destination.outputStream().use { output ->
                                    if (index == 0) output.write(chat.raw.toString().toByteArray(Charsets.UTF_8))
                                    else {
                                        val markdown = owuChatMarkdown(chat, client.endpoint)
                                        if (index == 2) writeOwuChatPdf(markdown, output) else output.write(markdown.toByteArray(Charsets.UTF_8))
                                    }
                                }
                            }
                        }
                        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", checkNotNull(file))
                        withContext(Dispatchers.Main.immediate) { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = listOf("application/json", "text/markdown", "application/pdf")[index]
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, chat.title)
                            clipData = android.content.ClipData.newRawUri(chat.title, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }, chat.title))
                        dismiss() }
                    }
                    catch (cancelled: CancellationException) { file?.delete(); throw cancelled }
                    catch (error: Exception) { file?.delete(); failure = error.message ?: "导出失败" }
                    finally { busy = false }
                }
    }
    val close = { if (!busy) dismiss() }
    SmoothBottomSheet(onDismissRequest = close, contentAtTop = { true }, header = {
        OwuSheetHeader(stringResource(R.string.owu_export_chat), close, closeEnabled = !busy)
    }, content = {
        SettingsGroupColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding())) {
            SettingsGroup(title = "", items = labels.mapIndexed { index, label -> {
                SettingsItem(headlineContent = { Text(stringResource(label)) }, leadingContent = { Icon(when (index) { 0 -> Icons.Rounded.DataObject; 1 -> Icons.Rounded.TextSnippet; else -> Icons.Rounded.PictureAsPdf }, null) },
                    trailingContent = { if (busy && selected == index) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Share, null) },
                    modifier = Modifier.heightIn(min = 64.dp).clickable(enabled = !loading && !busy) { share(index) })
            } })
            Text(notice, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            failure?.let { OwuStatusCard(it, true) { if (!busy && selected >= 0) share(selected) } }
        }
    })
}
