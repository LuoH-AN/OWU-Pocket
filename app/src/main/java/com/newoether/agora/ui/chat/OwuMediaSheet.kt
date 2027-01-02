package com.newoether.agora.ui.chat

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.settings.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

@Composable
internal fun OwuMediaSheet(viewModel: ChatViewModel, owner: String?, dismiss: () -> Unit) {
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = {
        OwuSheetHeader(stringResource(R.string.owu_generated_media), dismiss)
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OwuMediaForm(viewModel, owner)
        }
    })
}

@Composable
internal fun OwuMediaForm(viewModel: ChatViewModel, owner: String?) {
    val media = viewModel.openWebUi.media
    val account by viewModel.openWebUi.account.collectAsState()
    val accountIdentity = account?.let { it.server + "|" + it.id }.orEmpty()
    val state by media.state.collectAsState()
    val lastResult by media.lastResult.collectAsState()
    val busy by media.busy.collectAsState()
    val context = LocalContext.current
    var kind by remember(account?.id, account?.server) { mutableStateOf(OwuMediaKind.IMAGE) }
    var fields by remember(account?.id, account?.server, kind) { mutableStateOf(media.preferences(kind)) }
    var prompt by remember(owner, account?.id, account?.server) { mutableStateOf("") }
    var references by remember(owner, account?.id, account?.server, kind) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var catalog by remember(account?.id, account?.server) { mutableStateOf<OwuMediaCatalog?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var choosing by remember { mutableStateOf<String?>(null) }
    var preview by remember(account?.server, account?.id) { mutableStateOf<List<JsonObject>?>(null) }
    var fileField by remember { mutableStateOf("image") }
    var pickerTicket by remember { mutableStateOf("") }
    val currentTicket = "$accountIdentity|$owner|${kind.name}"
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!busy && pickerTicket == currentTicket) {
            uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
            references = references + (fileField to (if (fileField == "mask") uris.take(1) else uris).map { it.toString() })
        }
    }
    LaunchedEffect(account?.id, account?.server, reload) {
        catalog = null; error = null
        try { catalog = media.catalog() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    LaunchedEffect(fields, kind, account?.id, account?.server) { delay(350); media.savePreferences(kind, fields, accountIdentity) }
    fun set(key: String, value: String) { fields = JsonObject(fields + (key to value.j())); media.savePreferences(kind, fields, accountIdentity) }
    fun pick(field: String) {
        fileField = field; pickerTicket = currentTicket
        launcher.launch(arrayOf(when (field) { "mask" -> "image/png"; "video" -> "video/*"; "audio" -> "audio/*"; else -> "image/*" }))
    }
    val models = if (kind == OwuMediaKind.VIDEO) catalog?.videos.orEmpty() else catalog?.images.orEmpty().filter { it.raw.flag(kind.capability) }
    val selected = models.firstOrNull { it.id == fields.string("model") }
    val features = catalog?.config?.obj("features")
    val allowed = when (kind) {
        OwuMediaKind.IMAGE -> features?.flag("enable_image_generation") == true && models.isNotEmpty()
        OwuMediaKind.EDIT -> models.isNotEmpty()
        OwuMediaKind.VIDEO -> features?.flag("enable_video_generation") == true && models.isNotEmpty()
    }
    fun generate() {
        error = null
        try {
            val target = checkNotNull(owner) { "请先打开一个聊天并发送消息；生成结果会保存到该聊天" }
            require(prompt.isNotBlank()) { "请输入生成或编辑要求" }
            require(selected != null) { "请选择可用模型" }
            val body = buildJsonObject {
                put("prompt", prompt.trim()); put("model", selected.id)
                fields.string("size").trim().takeIf(String::isNotBlank)?.let { put("size", it) }
                if (kind == OwuMediaKind.VIDEO) {
                    fields.string("seconds").takeIf(String::isNotBlank)?.let { value ->
                        val seconds = requireNotNull(value.toIntOrNull()) { "视频时长需要正整数秒" }; require(seconds > 0); put("seconds", seconds)
                    }
                } else {
                    val count = fields.string("n").ifBlank { "1" }.toIntOrNull()
                    require(count != null && count in 1..10) { "图片数量需要在 1 到 10 之间" }; put("n", count)
                    fields.string("negative_prompt").takeIf(String::isNotBlank)?.let { put("negative_prompt", it) }
                    if (kind == OwuMediaKind.IMAGE) fields.string("steps").takeIf(String::isNotBlank)?.let { value ->
                        val steps = requireNotNull(value.toIntOrNull()) { "步数需要正整数" }; require(steps > 0); put("steps", steps)
                    }
                    if (kind == OwuMediaKind.EDIT) fields.string("background").takeIf(String::isNotBlank)?.let { put("background", it) }
                }
            }
            media.generate(target, kind, body, references, accountIdentity)
        } catch (failure: Exception) { error = failure.message }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OwuMediaKind.entries.forEach { value -> FilterChip(selected = kind == value, onClick = { kind = value }, enabled = !busy, label = { Text(value.label()) }) }
    }
    if (account == null) OwuStatusCard("请先登录 OpenWebUI", true)
    if (owner == null || viewModel.openWebUi.remoteChat(owner) == null) OwuStatusCard("请先在聊天中发送消息；生成结果会保存到该聊天")
    error?.let { OwuStatusCard(it, true) { reload++ } }
    if (catalog == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    catalog?.let { data ->
        (if (kind == OwuMediaKind.VIDEO) data.videoError else data.imageError)?.let { OwuStatusCard(it, true) { reload++ } }
        if (!allowed) OwuStatusCard("当前账户没有可用的${kind.label()}模型；请检查服务端开关、模型能力和账户权限")
        OwuValueRow("模型", selected?.name ?: "请选择", enabled = !busy) { choosing = "model" }
        OutlinedTextField(prompt, { prompt = it }, label = { Text(if (kind == OwuMediaKind.EDIT) "编辑要求" else "生成描述") }, minLines = 3, maxLines = 6, shape = RoundedCornerShape(24.dp), enabled = !busy, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { choosing = "options" }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("参数")
            }
            if (kind != OwuMediaKind.IMAGE) OutlinedButton(onClick = { choosing = "references" }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.AttachFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(if (references.values.all { it.isEmpty() }) "参考文件" else "文件 · ${references.values.sumOf { it.size }}")
            }
        }
        val summary = listOf(fields.string("size"), if (kind == OwuMediaKind.VIDEO) fields.string("seconds").takeIf(String::isNotBlank)?.let { "$it 秒" }.orEmpty() else fields.string("n").takeIf(String::isNotBlank)?.let { "$it 张" }.orEmpty()).filter(String::isNotBlank)
        if (summary.isNotEmpty()) Text(summary.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = ::generate, enabled = allowed && selected != null && !busy && (state.files.isEmpty() || state.phase == OwuMediaPhase.SUCCEEDED) && owner != null && viewModel.openWebUi.remoteChat(owner) != null && prompt.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(kind.label())
        }
    }
    lastResult?.takeIf { it.identity == media.identity() && it.startedAt != state.startedAt && it.files.isNotEmpty() }?.let { previous ->
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("已有生成结果", style = MaterialTheme.typography.titleMedium)
                Text("${previous.kind.label()} · ${previous.files.size} 个文件", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { preview = previous.files }, modifier = Modifier.fillMaxWidth()) { Text("查看已有结果") }
            }
        }
    }
    var elapsed by remember(state.startedAt) { mutableLongStateOf(0) }
    LaunchedEffect(state.startedAt, busy) {
        while (busy && state.startedAt > 0) { elapsed = (System.currentTimeMillis() - state.startedAt).coerceAtLeast(0) / 1000; delay(1000) }
    }
    if (state.identity == media.identity() && state.phase != OwuMediaPhase.IDLE) {
        val title = when (state.phase) {
            OwuMediaPhase.GENERATING -> "正在${state.kind.label()}，等待服务端返回（${elapsed} 秒）"
            OwuMediaPhase.SAVING -> "媒体已生成，正在保存到聊天"
            OwuMediaPhase.SUCCEEDED -> if (viewModel.openWebUi.messageSync.isTemporary(state.owner)) "已生成并加入临时聊天" else "已生成并保存到聊天"
            OwuMediaPhase.FAILED -> if (state.files.isEmpty()) "生成失败" else "媒体已生成，保存失败"
            OwuMediaPhase.TIMED_OUT -> "等待超时"
            OwuMediaPhase.CANCELLED -> "本机等待已停止"
            else -> ""
        }
        if (state.owner != owner) Text("结果保存到发起生成时的聊天", style = MaterialTheme.typography.bodyMedium)
        Text(if (busy) "当前任务" else "最近结果", style = MaterialTheme.typography.titleMedium)
        OwuStatusCard(title + state.error?.let { "\n$it" }.orEmpty(), state.phase in setOf(OwuMediaPhase.FAILED, OwuMediaPhase.TIMED_OUT))
        if (!busy && state.files.isNotEmpty()) OutlinedButton(onClick = { preview = state.files }, modifier = Modifier.fillMaxWidth()) { Text("查看 ${state.files.size} 个生成结果") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.phase == OwuMediaPhase.GENERATING) TextButton(onClick = media::cancelWait) { Text("停止本机等待") }
        if (!busy && state.files.isNotEmpty() && state.phase != OwuMediaPhase.SUCCEEDED) TextButton(onClick = { runCatching { media.retrySave() }.onFailure { error = it.message } }) { Text("重试保存已有结果") }
    }
    preview?.let { OwuMediaResultPreview(viewModel, it) { preview = null } }
    if (choosing in setOf("options", "references")) {
        val page = choosing
        val optionScroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { choosing = null }, contentAtTop = { optionScroll.value == 0 }, header = {
            OwuSheetHeader(if (page == "options") "${kind.label()}参数" else if (kind == OwuMediaKind.EDIT) "原图与蒙版" else "参考媒体", { choosing = null })
        }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(optionScroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (page == "options") {
                    MediaTextField("尺寸（留空使用默认值）", fields.string("size"), !busy) { set("size", it) }
                    if (kind == OwuMediaKind.VIDEO) MediaTextField("时长（秒，留空使用默认值）", fields.string("seconds"), !busy) { set("seconds", it) }
                    else {
                        MediaTextField("图片数量", fields.string("n").ifBlank { "1" }, !busy) { set("n", it) }
                        if (kind == OwuMediaKind.IMAGE) MediaTextField("步数（可选）", fields.string("steps"), !busy) { set("steps", it) }
                        MediaTextField("负面提示词（可选）", fields.string("negative_prompt"), !busy) { set("negative_prompt", it) }
                        if (kind == OwuMediaKind.EDIT) {
                            Text("背景", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("" to "默认", "auto" to "自动", "transparent" to "透明", "opaque" to "不透明").forEach { (value, label) ->
                                    FilterChip(selected = fields.string("background") == value, onClick = { set("background", value) }, enabled = !busy, label = { Text(label) })
                                }
                            }
                        }
                    }
                    TextButton(onClick = { fields = JsonObject(fields.filterKeys { it == "model" }); media.savePreferences(kind, fields, accountIdentity) }, enabled = !busy) { Text("恢复默认参数") }
                } else {
                    val referenceFields = if (kind == OwuMediaKind.EDIT) listOf("image", "mask") else listOf("image", "video", "audio")
                    referenceFields.forEach { field ->
                        val label = when (field) { "mask" -> "蒙版 PNG"; "video" -> "参考视频"; "audio" -> "参考音频"; else -> if (kind == OwuMediaKind.EDIT) "原图" else "起始帧 / 参考图片" }
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { pick(field) }, enabled = !busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(label, style = MaterialTheme.typography.titleSmall)
                                        Text(references[field]?.takeIf { it.isNotEmpty() }?.let { "已选择 ${it.size} 个文件 · 点击替换" } ?: "选择文件", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                if (!references[field].isNullOrEmpty()) IconButton(onClick = { references = references - field }, enabled = !busy) { Icon(Icons.Rounded.Close, "清除$label") }
                            }
                        }
                    }
                    Text(if (kind == OwuMediaKind.EDIT) "蒙版须与首张原图同尺寸；透明区域用于编辑。" else "OpenAI / OpenRouter 仅使用首张图片。多图、视频和音频参考需要 ComfyUI 工作流映射对应输入。", style = MaterialTheme.typography.bodyMedium)
                }
            }
        })
    }
    choosing?.takeUnless { it in setOf("options", "references") }?.let { what ->
        val choices = when (what) {
            "kind" -> OwuMediaKind.entries.map { it.name to it.label() }
            "background" -> listOf("" to "默认", "auto" to "自动", "transparent" to "透明", "opaque" to "不透明")
            else -> models.map { it.id to listOf(it.name, it.raw.string("connection_name")).filter(String::isNotBlank).distinct().joinToString(" · ") }
        }
        OwuChoiceSheet(if (what == "kind") "操作" else if (what == "model") "模型" else "背景", choices,
            setOf(if (what == "kind") kind.name else fields.string(what)), onSelect = { if (what == "kind") kind = OwuMediaKind.valueOf(it) else set(what, it) }, dismiss = { choosing = null })
    }
}

private fun OwuMediaKind.label(): String = when (this) { OwuMediaKind.IMAGE -> "生成图片"; OwuMediaKind.EDIT -> "编辑图片"; OwuMediaKind.VIDEO -> "生成视频" }

@Composable
private fun MediaTextField(label: String, value: String, enabled: Boolean, changed: (String) -> Unit) {
    OutlinedTextField(value, changed, label = { Text(label) }, singleLine = true, enabled = enabled, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
}
