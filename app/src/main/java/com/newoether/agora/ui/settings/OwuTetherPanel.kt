package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.newoether.agora.owu.*
import kotlinx.coroutines.delay

@Composable
internal fun OwuTetherPanel(bridge: OpenWebUiBridge, api: OwuApi) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = remember { java.util.UUID.randomUUID().toString() }
    var connection by remember { mutableStateOf<OwuTether?>(null) }
    var editing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val status = connection?.status?.collectAsState()?.value ?: "未连接"
    DisposableEffect(api) { onDispose { connection?.close(); connection = null } }
    LaunchedEffect(connection) { while (connection != null) { delay(2000); if (bridge.api !== api) { connection?.close(); connection = null; error = "账户会话已变化，请重新连接 Tether" } } }
    OwuStatusCard(status)
    error?.let { OwuStatusCard(it, true) }
    Text("将手机可访问的已有 Open Terminal 通过 Tether 接入当前账户。此页保持打开期间提供转发；地址与连接密钥不会上传到 OpenWebUI 配置。", style = MaterialTheme.typography.bodyMedium)
    Row {
        if (connection == null) Button({ editing = true }) { Text("连接设备") }
        else OutlinedButton({ connection?.close(); connection = null }) { Text("断开设备") }
    }
    if (editing) OwuMachineAction("连接 Tether", linkedMapOf("name" to android.os.Build.MODEL, "url" to "http://127.0.0.1:8000", "key" to ""),
        mapOf("name" to "设备名称", "url" to "已有 Open Terminal 地址", "key" to "Open Terminal 密钥"), secrets = setOf("key"),
        warning = "需要支持 Tether 的可续期原生登录会话和账户权限；只有服务端握手返回 ready 后才显示已认证。", submit = { fields ->
            val relay = OwuTether(bridge, api, scope, context.cacheDir, id, fields.getValue("name"), fields.getValue("url"), fields.getValue("key"))
            connection?.close(); connection = relay; relay.connect(); null
        }, dismiss = { editing = false })
}
