package io.github.luohan.owu.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.luohan.owu.OwuState
import io.github.luohan.owu.OwuViewModel
import io.github.luohan.owu.data.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwuScreen(state: OwuState, vm: OwuViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it, duration = SnackbarDuration.Long); vm.dismissError() } }
    if (state.user == null) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding -> LoginScreen(state, vm, Modifier.padding(padding)) }
        return
    }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var modelPicker by remember { mutableStateOf(false) }
    var machinePicker by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::upload) }
    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet(Modifier.widthIn(max = 330.dp)) {
            Text("OWU Pocket", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(24.dp))
            FilledTonalButton(onClick = { vm.newChat(); scope.launch { drawer.close() } }, enabled = !state.sending,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Icon(Icons.Default.Add, null); Text("新对话", Modifier.padding(start = 8.dp)) }
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.weight(1f)) {
                items(state.chats, key = { it.id }) { chat ->
                    NavigationDrawerItem(label = { Text(chat.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        icon = { Icon(if (chat.raw.flag("pinned")) Icons.Default.PushPin else Icons.Default.ChatBubbleOutline, null) },
                        selected = chat.id == state.chat?.id,
                        onClick = { vm.openChat(chat.id); scope.launch { drawer.close() } }, modifier = Modifier.padding(horizontal = 12.dp))
                }
                if (state.moreChats) item { TextButton(onClick = { vm.moreChats() }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text("加载更多") } }
            }
            HorizontalDivider()
            ListItem(headlineContent = { Text(state.user.string("name").ifBlank { "OWU 用户" }) },
                supportingContent = { Text("${state.chats.size} 个对话 · ${if (state.connected) "已连接" else "正在连接"}") },
                trailingContent = { IconButton(onClick = { settings = true }) { Icon(Icons.Default.Settings, "设置") } })
        }
    }) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
            TopAppBar(title = {
                Column {
                    Text(state.chat?.title?.takeUnless { it == "New Chat" } ?: "新对话", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(if (state.connected) "Open WebUI · 已连接" else "Open WebUI · 正在连接", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "对话列表") } }, actions = {
                IconButton(onClick = { vm.newChat() }, enabled = !state.sending) { Icon(Icons.Default.Add, "新对话") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "更多") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("刷新") }, onClick = { menu = false; vm.refresh() })
                        DropdownMenuItem(text = { Text("设置") }, onClick = { menu = false; settings = true })
                        if (state.chat != null) {
                            DropdownMenuItem(text = { Text("重命名") }, enabled = !state.sending, onClick = { menu = false; rename = true })
                            DropdownMenuItem(text = { Text(if (state.chat.raw.flag("pinned")) "取消置顶" else "置顶") }, onClick = { menu = false; vm.pin() })
                            DropdownMenuItem(text = { Text("归档") }, enabled = !state.sending, onClick = { menu = false; vm.archive() })
                            DropdownMenuItem(text = { Text("在浏览器打开") }, onClick = {
                                menu = false
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.root + "/c/" + state.chat.id)))
                            })
                        }
                    }
                }
            })
        }, bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { modelPicker = true }, enabled = !state.sending, modifier = Modifier.weight(1f)) {
                            Text(state.models.firstOrNull { it.id == state.model }?.name ?: "选择模型", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Default.ArrowDropDown, null)
                        }
                        if (state.machines.isNotEmpty()) IconButton(onClick = { machinePicker = true }, enabled = !state.sending) { Icon(Icons.Default.Computer, "选择机器") }
                        IconButton(onClick = { options = true; vm.options() }, enabled = !state.sending) { Icon(Icons.Default.Tune, "聊天选项") }
                    }
                    if (state.attachments.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.attachments.take(3).forEach { file -> InputChip(selected = false, onClick = { vm.removeAttachment(file.string("id")) },
                            label = { Text(file.string("name").take(16)) }, trailingIcon = { Icon(Icons.Default.Close, "移除附件", Modifier.size(14.dp)) }) }
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !state.busy && !state.sending) { Icon(Icons.Default.AttachFile, "添加附件") }
                        OutlinedTextField(value = state.draft, onValueChange = vm::draft, placeholder = { Text("发送消息给 OWU") },
                            modifier = Modifier.weight(1f).testTag("composer"), maxLines = 6, shape = MaterialTheme.shapes.extraLarge,
                            enabled = state.chat?.writable != false)
                        if (state.sending) IconButton(onClick = { vm.stop() }) { Icon(Icons.Default.StopCircle, "停止回复", tint = MaterialTheme.colorScheme.error) }
                        else FilledIconButton(onClick = { vm.send() }, enabled = state.draft.isNotBlank() && !state.busy && state.model.isNotBlank() && state.chat?.writable != false,
                            modifier = Modifier.testTag("send")) { Icon(Icons.AutoMirrored.Filled.Send, "发送") }
                    }
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val list = rememberLazyListState()
                val messages = state.chat?.branch().orEmpty().filter { it.string("role") != "system" }
                LaunchedEffect(messages.size, messages.lastOrNull()?.let(::messageAnswer)?.length) {
                    if (messages.isNotEmpty() && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= messages.size - 3) list.animateScrollToItem(messages.lastIndex)
                }
                if (messages.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Icon(Icons.Default.Forum, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(16.dp)); Text("从这里继续", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(8.dp)); Text("选择模型开始聊天，或打开 OWU 中已有的对话。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    items(messages, key = { it.string("id") }) { message ->
                        OwuMessageCard(message, state, vm)
                    }
                }
                if (state.status.isNotBlank()) Text(state.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
        }
    }
    if (modelPicker) ChoiceDialog("选择模型", state.models, state.model, { modelPicker = false }) { vm.selectModel(it); modelPicker = false }
    if (machinePicker) ChoiceDialog("选择机器", listOf(OwuChoice("", "仅使用 OWU 模型")) + state.machines, state.machine, { machinePicker = false }) { vm.selectMachine(it); machinePicker = false }
    if (settings) SettingsSheet(state, vm) { settings = false }
    if (options) OptionsSheet(state, vm) { options = false }
    if (rename) TextEntryDialog("重命名对话", state.chat?.title.orEmpty(), "保存", { rename = false }) { vm.rename(it); rename = false }
    state.interaction?.let { interaction ->
        when (interaction.kind) {
            "request:user_input" -> OwuQuestionDialog(interaction.payload,
                { vm.answerInteraction(jsonObject("status" to "cancelled".j(), "answers" to JsonObject(emptyMap()))) }) {
                vm.answerInteraction(jsonObject("status" to "answered".j(), "answers" to it))
            }
            "confirmation" -> AlertDialog(onDismissRequest = { vm.answerInteraction(JsonPrimitive(false)) }, title = { Text("允许 OWU 执行？") },
                text = { Text(interaction.payload.obj("tool_call").string("name").ifBlank { interaction.payload.string("message") }) },
                confirmButton = { TextButton(onClick = { vm.answerInteraction(JsonPrimitive(true)) }) { Text("允许") } },
                dismissButton = { TextButton(onClick = { vm.answerInteraction(JsonPrimitive(false)) }) { Text("拒绝") } })
            "input" -> TextEntryDialog("OWU 需要输入", "", "提交", { vm.answerInteraction(JsonPrimitive("")) }) { vm.answerInteraction(it.j()) }
        }
    }
}

@Composable
private fun LoginScreen(state: OwuState, vm: OwuViewModel, modifier: Modifier) {
    var root by rememberSaveable { mutableStateOf(state.root) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var keyMode by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Spacer(Modifier.height(36.dp)); Icon(Icons.Default.Forum, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary) }
        item { Text("OWU Pocket", style = MaterialTheme.typography.headlineLarge); Text("你的 Open WebUI，随身继续。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { OutlinedTextField(root, { root = it }, label = { Text("OWU 服务地址") }, supportingText = { Text("本机默认：http://127.0.0.1:8080") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("server")) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!keyMode, { keyMode = false }, label = { Text("账号登录") }); FilterChip(keyMode, { keyMode = true }, label = { Text("API Key") })
        } }
        if (!keyMode) {
            item { OutlinedTextField(email, { email = it }, label = { Text("邮箱") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("email")) }
            item { OutlinedTextField(password, { password = it }, label = { Text("密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("password")) }
        } else item { OutlinedTextField(token, { token = it }, label = { Text("OWU 用户 API Key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()) }
        item { Button(onClick = { vm.login(root, email, password, if (keyMode) token else ""); password = ""; token = "" },
            enabled = !state.busy && root.isNotBlank() && (if (keyMode) token.isNotBlank() else email.isNotBlank() && password.isNotBlank()),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("login")) { if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("连接 Open WebUI") } }
        item { Text("连接已有 OWU 服务，聊天保存在 OWU 中。请保持手机上的 Termux OWU 运行。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun ChoiceDialog(title: String, choices: List<OwuChoice>, selected: String, dismiss: () -> Unit, select: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column {
            OutlinedTextField(query, { query = it }, placeholder = { Text("搜索") }, singleLine = true)
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(choices.filter { it.name.contains(query, true) || it.id.contains(query, true) }, key = { it.id }) { choice ->
                    TextButton(onClick = { select(choice.id) }, modifier = Modifier.fillMaxWidth()) {
                        if (choice.id == selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                        Text(choice.name, Modifier.weight(1f).padding(8.dp))
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}

@Composable
fun TextEntryDialog(title: String, initial: String, confirm: String, dismiss: () -> Unit, submit: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 10)
    }, confirmButton = { TextButton(onClick = { submit(text) }, enabled = text.isNotBlank()) { Text(confirm) } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(state: OwuState, vm: OwuViewModel, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("连接与账号", style = MaterialTheme.typography.headlineSmall)
            Text(state.user?.string("name").orEmpty()); Text(state.root, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Open WebUI ${state.version} · OWU Pocket 1.0.0", style = MaterialTheme.typography.bodySmall)
            Text("基于 Agora 的原生界面与消息展示组件。聊天和工具由 OWU 服务处理。", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { vm.refresh(); dismiss() }, modifier = Modifier.fillMaxWidth()) { Text("重新同步") }
            TextButton(onClick = { vm.logout(); dismiss() }, modifier = Modifier.fillMaxWidth()) { Text("退出登录 / 更换服务") }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionsSheet(state: OwuState, vm: OwuViewModel, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(24.dp)) {
            item { Text("聊天选项", style = MaterialTheme.typography.headlineSmall) }
            item { ListItem(headlineContent = { Text("OWU 联网搜索") }, trailingContent = { Switch(state.webSearch, vm::webSearch) }) }
            item { Text("工具", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp)) }
            if (state.tools.isEmpty()) item { Text(if (state.busy) "正在加载…" else "当前账号没有可用工具", style = MaterialTheme.typography.bodySmall) }
            items(state.tools, key = { "tool:" + it.id }) { tool -> ListItem(headlineContent = { Text(tool.name) }, trailingContent = { Checkbox(tool.id in state.selectedTools, { vm.toggleTool(tool.id) }) }) }
            item { Text("知识库", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp)) }
            if (state.knowledge.isEmpty()) item { Text(if (state.busy) "正在加载…" else "当前账号没有可用知识库", style = MaterialTheme.typography.bodySmall) }
            items(state.knowledge, key = { "knowledge:" + it.id }) { knowledge -> ListItem(headlineContent = { Text(knowledge.name) }, trailingContent = { Checkbox(knowledge.id in state.selectedKnowledge, { vm.toggleKnowledge(knowledge.id) }) }) }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}
