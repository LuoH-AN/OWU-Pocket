package com.newoether.agora.ui.chat

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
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
    val labels = listOf(R.string.owu_export_chat_json, R.string.owu_export_chat_markdown, R.string.owu_export_chat_pdf)
    val notice = stringResource(R.string.owu_export_references_notice)
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { true }, header = {
        Text(stringResource(R.string.owu_export_chat), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge)
    }, content = {
    Column(Modifier.fillMaxWidth().padding(bottom = smoothSheetBottomPadding())) {
    Text(notice, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
    labels.forEachIndexed { index, label ->
        AgoraDropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { Icon(Icons.Rounded.Download, null) },
            enabled = !loading, onClick = {
                val target = owner
                val client = viewModel.openWebUi.api
                dismiss()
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
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = listOf("application/json", "text/markdown", "application/pdf")[index]
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, chat.title)
                            clipData = android.content.ClipData.newRawUri(chat.title, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }, chat.title))
                        viewModel.emitSnackbar(notice)
                    }
                    catch (cancelled: CancellationException) { file?.delete(); throw cancelled }
                    catch (failure: Exception) { file?.delete(); viewModel.emitSnackbar(failure.message ?: "导出失败") }
                }
            })
    }
    }
    })
}
