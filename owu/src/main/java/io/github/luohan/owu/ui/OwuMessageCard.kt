package io.github.luohan.owu.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.newoether.agora.ui.chat.message.assistantContentPresentation
import io.github.luohan.owu.OwuState
import io.github.luohan.owu.OwuViewModel
import io.github.luohan.owu.data.*
import kotlinx.serialization.json.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwuMessageCard(raw: JsonObject, state: OwuState, vm: OwuViewModel) {
    val model = remember(raw) { agoraMessage(raw) }
    val user = raw.string("role") == "user"
    val presentation = remember(model, state.sending) { assistantContentPresentation(model, state.sending,
        "card", "card", "OWU 生成失败") }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var detail by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var answerCall by remember { mutableStateOf<JsonObject?>(null) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        Text(if (user) "你" else model.modelName?.takeIf { it.isNotBlank() } ?: "OWU", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        if (user) Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
            SelectionContainer { Text(model.text, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge) }
        } else {
            if (presentation.detailSegments.isNotEmpty()) {
                OutlinedCard(onClick = { detail = !detail }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp)); Text("思考与工具", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
                        Icon(if (detail) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    if (detail) Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        presentation.detailSegments.forEach { segment ->
                            if (segment.type == "thought") Text(segment.content, style = MaterialTheme.typography.bodySmall)
                            else { Text(segment.toolName.orEmpty(), style = MaterialTheme.typography.labelLarge); Text(segment.toolArgs.orEmpty().take(3000), style = MaterialTheme.typography.bodySmall) }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            if (model.text.isNotBlank()) SelectionContainer {
                com.mikepenz.markdown.m3.Markdown(content = model.text, modifier = Modifier.fillMaxWidth())
            } else if (state.sending && raw["done"] == JsonPrimitive(false)) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("正在回复…", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall)
            }
            raw.obj("error").string("content").takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        raw.array("files").mapNotNull { it as? JsonObject }.forEach { file ->
            val url = file.string("url").ifBlank { state.root + "/api/v1/files/" + file.string("id") + "/content" }
            if (file.string("type") == "image" || file.string("content_type").startsWith("image/")) {
                coil.compose.AsyncImage(model = remember(url) { vm.imageRequest(url) }, contentDescription = file.string("name"),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp))
            }
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) {
                Icon(Icons.Default.AttachFile, null, Modifier.size(16.dp)); Text(file.string("name").ifBlank { "附件" })
            }
        }
        val sources = (raw.array("sources") + raw.array("citations")).mapNotNull { it as? JsonObject }
        if (sources.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            sources.take(12).forEachIndexed { index, source ->
                val data = source.obj("source")
                val url = data.string("url").ifBlank { source.string("url") }
                val title = data.string("name").ifBlank { source.string("title") }.ifBlank { "来源 ${index + 1}" }
                AssistChip(onClick = { if (url.startsWith("https://") || url.startsWith("http://")) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }, label = { Text(title.take(40)) })
            }
        }
        pendingCalls(raw).forEach { call ->
            OutlinedCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("OWU 请求确认 · ${call.string("name")}", style = MaterialTheme.typography.titleSmall)
                    Text(call.string("arguments").take(1500), style = MaterialTheme.typography.bodySmall)
                    val callId = call.string("call_id").ifBlank { call.string("id") }
                    Row {
                        if (call.string("name") != "ask_user") TextButton(onClick = { vm.resolve(raw.string("id"), callId, "approve") }, enabled = !state.busy) { Text("允许") }
                        TextButton(onClick = { vm.resolve(raw.string("id"), callId, "reject") }, enabled = !state.busy) { Text("拒绝") }
                        if (call.string("name") == "ask_user") TextButton(onClick = { answerCall = call }, enabled = !state.busy) { Text("回答") }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { clipboard.setText(AnnotatedString(model.text)) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.ContentCopy, "复制", Modifier.size(16.dp)) }
            if (!state.sending && state.chat?.writable == true) {
                if (user) IconButton(onClick = { edit = true }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Edit, "编辑并重新发送", Modifier.size(16.dp)) }
                else IconButton(onClick = { vm.send(regenerate = raw) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Refresh, "重新生成", Modifier.size(16.dp)) }
            }
            val siblings = state.chat?.messages?.values?.filter { it.string("parentId") == raw.string("parentId") && it.string("role") == raw.string("role") }.orEmpty()
            if (siblings.size > 1 && !state.sending) {
                val index = siblings.indexOfFirst { it.string("id") == raw.string("id") }
                IconButton(onClick = { vm.selectBranch(siblings[(index - 1 + siblings.size) % siblings.size].string("id")) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.ChevronLeft, "上个分支") }
                Text("${index + 1}/${siblings.size}", style = MaterialTheme.typography.labelSmall)
                IconButton(onClick = { vm.selectBranch(siblings[(index + 1) % siblings.size].string("id")) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.ChevronRight, "下个分支") }
            }
        }
    }
    if (edit) TextEntryDialog("编辑并创建分支", model.text, "发送", { edit = false }) { vm.editMessage(raw, it); edit = false }
    answerCall?.let { call ->
        val payload = remember(call) { runCatching { wireJson.parseToJsonElement(call.string("arguments")).jsonObject }.getOrDefault(JsonObject(emptyMap())) }
        OwuQuestionDialog(payload, { answerCall = null }) {
            vm.resolve(raw.string("id"), call.string("call_id").ifBlank { call.string("id") }, "answer", it.toString()); answerCall = null
        }
    }
}
