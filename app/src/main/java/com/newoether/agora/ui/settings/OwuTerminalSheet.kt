package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

@Composable
internal fun OwuTerminalSheet(target: OwuMachineTarget, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("创建终端会话…") }
    var connected by remember { mutableStateOf(false) }
    var socket by remember { mutableStateOf<WebSocket?>(null) }
    var reconnect by remember { mutableIntStateOf(0) }
    var closing by remember { mutableStateOf(false) }
    val terminal = remember(target) { OwuTerminalView(context) }
    DisposableEffect(target) { onDispose { socket?.cancel(); terminal.send = null } }
    LaunchedEffect(target, reconnect) {
        connected = false
        try {
            target.checkCurrent()
            val id = session ?: target.json("api/terminals", JsonObject(emptyMap())).jsonObject.string("id").also { require(it.isNotBlank()); session = it }
            status = "连接终端…"
            val ws = target.api.socket("api/v1/machines/${owuSegment(target.machine)}/api/terminals/${owuSegment(id)}", object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildJsonObject { put("type", "auth"); put("token", target.api.token); target.chat?.let { put("chat_id", it) }; put("resume", false); put("flow_control", false) }.toString())
                    webSocket.send(buildJsonObject { put("type", "resize"); put("cols", terminal.cols); put("rows", terminal.rows) }.toString())
                    scope.launch { status = "正在认证终端…" }
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { scope.launch { connected = true; status = "终端已连接" }; terminal.post { terminal.feed(bytes.toByteArray()) } }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val data = runCatching { wireJson.parseToJsonElement(text).jsonObject }.getOrNull()
                    if (data?.string("type") != "error") scope.launch { connected = true; status = "终端已连接" }
                    if (data == null) terminal.post { terminal.feed(text.toByteArray()) }
                    else if (data.string("type") == "process") scope.launch { status = data.string("name").ifBlank { "终端已连接" } }
                    else if (data.string("type") == "error") scope.launch { status = data.string("message"); connected = false }
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { scope.launch { connected = false; status = "连接关闭（$code）${reason}" } }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { scope.launch { connected = false; status = t.message ?: "终端连接中断" } }
            })
            socket = ws
            terminal.send = { bytes -> runCatching { target.checkCurrent(); ws.send(bytes.encodeUtf8()) } }
            terminal.resize = { cols, rows -> ws.send(buildJsonObject { put("type", "resize"); put("cols", cols); put("rows", rows) }.toString()) }
            try { while (true) { delay(25000); target.checkCurrent(); ws.send("{\"type\":\"ping\"}") } }
            finally { ws.cancel(); terminal.send = null }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { status = failure.message ?: "终端连接失败"; connected = false }
    }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { true }, header = { OwuSheetHeader("交互终端", dismiss) }, content = {
        Column(Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(status, style = MaterialTheme.typography.bodyMedium)
            AndroidView(factory = { terminal }, modifier = Modifier.fillMaxWidth().height(360.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("Esc" to "\u001b", "Tab" to "\t", "Ctrl+C" to "\u0003", "↑" to "\u001b[A", "↓" to "\u001b[B", "←" to "\u001b[D", "→" to "\u001b[C").forEach { (label, input) -> TextButton(enabled = connected, onClick = { terminal.send?.invoke(input) }, contentPadding = PaddingValues(4.dp), modifier = Modifier.widthIn(min = 36.dp)) { Text(label) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ terminal.showKeyboard() }, enabled = connected) { Text("键盘") }
                if (!connected) OutlinedButton({ socket?.cancel(); reconnect++ }) { Text("重新连接") }
                TextButton(enabled = session != null && !closing, onClick = { closing = true; scope.launch { try { target.json("api/terminals/${owuSegment(session!!)}", method = "DELETE"); socket?.cancel(); dismiss() }
                    catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { status = failure.message.orEmpty() } finally { closing = false } } }) { Text("结束会话") }
            }
            Text("关闭弹层仅断开显示；“结束会话”会关闭远端终端。连接中断时命令结果可能未知，请先查看结果。", style = MaterialTheme.typography.bodySmall)
        }
    })
}
