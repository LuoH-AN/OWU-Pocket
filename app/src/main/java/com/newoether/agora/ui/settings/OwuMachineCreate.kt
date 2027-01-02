package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuMachineCreate(admin: OwuMachineAdmin, local: Boolean, runtime: Boolean, dismiss: () -> Unit) {
    val id = remember { "m_" + java.util.UUID.randomUUID().toString().replace("-", "").take(8) }
    var stage by remember { mutableIntStateOf(if (local) 2 else 0) }
    var fields by remember { mutableStateOf(linkedMapOf("host" to "", "port" to "22", "username" to "", "name" to "", "version" to "latest", "start_dir" to "", "flags" to "", "password" to "", "private_key" to "", "passphrase" to "")) }
    var hostKey by remember { mutableStateOf<JsonObject?>(null) }
    var keypair by remember { mutableStateOf<JsonObject?>(null) }
    var offers by remember { mutableStateOf<JsonObject?>(null) }
    var type by remember { mutableStateOf("") }
    var runtimePort by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    fun target(): JsonObject = JsonObject(machineFields(fields.filterKeys { it in setOf("host", "port", "username") }, setOf("port")) + ("host_key" to checkNotNull(hostKey)["host_key"]!!))
    fun work(block: suspend () -> Unit) { busy = true; error = null; scope.launch { try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { busy = false } } }
    LaunchedEffect(local) {
        if (local && !runtime) try { val defaults = admin.request("api/v1/machines/local").jsonObject
            if (defaults.flag("added")) error = "这台计算机已添加" else fields = LinkedHashMap(fields + ("start_dir" to defaults.string("start_dir")))
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    }
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(if (runtime) "安装运行时" else if (local) "添加服务端本地机器" else "添加 SSH 机器", dismiss, !busy) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (local) OwuStatusCard("安装位置是 OpenWebUI 所在计算机。手机内独立 OpenWebUI 与迁移项目仍暂停。")
            val keys = when (stage) { 0 -> listOf("host", "port", "username"); 1 -> listOf("password", "private_key", "passphrase"); else -> if (runtime) listOf("name") else listOf("name", "version", "start_dir", "flags") }
            val labels = mapOf("host" to "SSH 主机", "port" to "SSH 端口", "username" to "SSH 用户名", "password" to "一次性登录密码", "private_key" to "已有私钥（可选）", "passphrase" to "私钥口令（可选）", "name" to "名称", "version" to "Open Terminal 版本", "start_dir" to "初始目录（可选）", "flags" to "启动参数（可选）")
            keys.forEach { key -> OutlinedTextField(fields[key].orEmpty(), { value -> fields = LinkedHashMap(fields + (key to value)) }, label = { Text(labels[key].orEmpty()) },
                singleLine = key != "private_key", enabled = !busy, modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (key in setOf("password", "passphrase")) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None) }
            if (stage == 1) {
                OwuStatusCard("确认主机指纹后继续：\n${hostKey?.string("fingerprint").orEmpty()}")
                OwuStatusCard("密码或已有私钥只用于一次性安装服务端生成的公钥，不保存到手机设置。")
            }
            if (runtime && stage == 2) {
                offers?.let { data -> Text(data.string("system")); data.array("runtimes").mapNotNull { it as? JsonObject }.forEach { offer ->
                    FilterChip(selected = type == offer.string("type"), onClick = { type = offer.string("type"); runtimePort = offer["port"]?.jsonPrimitive?.content.orEmpty() }, enabled = !busy && offer.flag("available"), label = { Text(offer.string("name").ifBlank { offer.string("type") }) }); if (!offer.flag("available")) Text(offer.string("reason"), style = MaterialTheme.typography.bodyMedium)
                } }
                if (offers != null) OutlinedTextField(runtimePort, { runtimePort = it }, label = { Text("运行时端口") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            }
            error?.let { OwuStatusCard(it, true) }
            result?.let { OwuStatusCard(it) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (result == null) Button(enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = { work {
                when (stage) {
                    0 -> { hostKey = admin.request("api/v1/machines/ssh/probe", machineFields(fields.filterKeys { it in setOf("host", "port", "username") }, setOf("port"))).jsonObject; stage = 1 }
                    1 -> { run {
                        val pair = keypair ?: admin.request("api/v1/machines/ssh/keypair", JsonObject(emptyMap())).jsonObject.also { keypair = it }
                        admin.request("api/v1/machines/ssh/authorize", JsonObject(target() + pair + machineFields(fields.filterKeys { it in setOf("password", "private_key", "passphrase") })))
                        fields = LinkedHashMap(fields + mapOf("password" to "", "private_key" to "", "passphrase" to ""))
                    }; stage = 2 }
                    else -> if (runtime && offers == null) {
                        offers = admin.request("api/v1/runtimes/probe", buildJsonObject { put("id", keypair?.string("id") ?: id); if (!local) put("ssh", target()) }).jsonObject
                        val first = offers?.array("runtimes")?.mapNotNull { it as? JsonObject }?.firstOrNull { it.flag("available") }
                        type = first?.string("type").orEmpty(); runtimePort = first?.get("port")?.jsonPrimitive?.content.orEmpty()
                    } else {
                        val body = if (runtime) buildJsonObject { put("id", keypair?.string("id") ?: id); if (!local) put("ssh", target()); require(type.isNotBlank()) { "没有可安装的运行时" }; put("type", type); put("name", fields["name"].orEmpty()); put("port", requireNotNull(runtimePort.toIntOrNull()) { "端口需要整数" }) }
                        else JsonObject(machineFields(fields.filterKeys { it in setOf("name", "version", "start_dir", "flags") }) + ("id" to (keypair?.string("id") ?: id).j()) + if (local) emptyMap() else target())
                        val route = if (runtime) "api/v1/runtimes/" else if (local) "api/v1/machines/local" else "api/v1/machines/ssh"
                        val response = admin.request(route, body).jsonObject
                        result = "服务端返回：${response.string("status")}。关闭后可在列表查看实际安装状态。"
                    }
                }
            } }) { Text(when { stage == 0 -> "探测主机指纹"; stage == 1 -> "确认指纹并继续"; runtime && offers == null -> "探测可用运行时"; else -> "开始安装" }) }
        }
    })
}
