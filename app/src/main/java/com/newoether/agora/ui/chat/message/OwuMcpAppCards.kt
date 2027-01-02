package com.newoether.agora.ui.chat.message

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal val LocalOwuAppCards = staticCompositionLocalOf<@Composable (String) -> Unit> { {} }

@Composable
internal fun OwuMcpAppCards(viewModel: ChatViewModel, local: String, message: String) {
    val revision by viewModel.openWebUi.messageSync.revision.collectAsState()
    val snapshots by viewModel.openWebUi.messageSync.snapshots.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    val embeds = remember(local, message, revision, snapshots, account) { viewModel.openWebUi.mcpApps(local, message) }
    var active by remember(local, message, account) { mutableStateOf<JsonObject?>(null) }
    embeds.forEach { embed -> OutlinedCard(onClick = { active = embed }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.padding(16.dp)) { Text(embed.string("tool_name"), Modifier.weight(1f)); Text(stringResource(R.string.owu_open_app)) }
    } }
    active?.let { embed -> OwuMcpAppBrowser(embed, viewModel, local) { active = null } }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OwuMcpAppBrowser(embed: JsonObject, viewModel: ChatViewModel, local: String, dismiss: () -> Unit) {
    var resource by remember(embed) { mutableStateOf<JsonObject?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val client = remember { viewModel.openWebUi.api }
    var browser by remember { mutableStateOf<WebView?>(null) }
    val androidContext = LocalContext.current
    var proposal by remember { mutableStateOf<Triple<String, Boolean, CompletableDeferred<Boolean>>?>(null) }
    LaunchedEffect(embed) { try {
        val loaded = checkNotNull(client).mcpAppRpc(embed, "ui/resource", JsonObject(emptyMap())).jsonObject
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; resource = loaded
    } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { failure = error.message } }
    fun receive(text: String) { scope.launch {
        var id: JsonElement? = null
        try {
            require(text.length <= 1024 * 1024) { "App 请求过大" }
            val request = wireJson.parseToJsonElement(text).jsonObject; id = request["id"]
            check(client != null && client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            val method = request.string("method"); val params = request.obj("params")
            val result: JsonElement = when (method) {
                "ui/initialize" -> jsonObject("protocolVersion" to (params["protocolVersion"] ?: "2026-01-26".j()),
                    "hostInfo" to jsonObject("name" to "OpenWebUI Android".j(), "version" to "1".j()),
                    "hostCapabilities" to jsonObject("serverTools" to jsonObject("listChanged" to JsonPrimitive(false)), "serverResources" to JsonObject(emptyMap()), "openLinks" to JsonObject(emptyMap()), "message" to JsonObject(emptyMap()), "updateModelContext" to JsonObject(emptyMap())),
                    "hostContext" to jsonObject("theme" to "light".j(), "locale" to java.util.Locale.getDefault().toLanguageTag().j(), "displayMode" to "inline".j()))
                "tools/call", "resources/read", "resources/list" -> client.mcpAppRpc(embed, method, params)
                "tools/list" -> jsonObject("tools" to JsonArray(listOfNotNull(resource?.get("tool"))))
                "ping" -> JsonObject(emptyMap())
                "ui/update-model-context" -> {
                    viewModel.openWebUi.appContexts.compute(local) { _, old -> old.orEmpty() + (embed.string("binding") to params) }; JsonObject(emptyMap())
                }
                "ui/message", "ui/open-link" -> {
                    check(proposal == null) { "Another App request is pending" }
                    val link = method == "ui/open-link"
                    val text = if (link) params.string("url") else params.array("content").mapNotNull { (it as? JsonObject)?.string("text")?.takeIf(String::isNotBlank) }.joinToString("\n")
                    require(text.isNotBlank()) { "App request is empty" }
                    if (link) require(Uri.parse(text).scheme in listOf("https", "http")) { "Unsupported link" }
                    val decision = CompletableDeferred<Boolean>(); proposal = Triple(text, link, decision)
                    check(decision.await()) { "App request cancelled" }; jsonObject("isError" to JsonPrimitive(false))
                }
                "ui/notifications/initialized" -> {
                    val notifications = listOf(jsonObject("jsonrpc" to "2.0".j(), "method" to "ui/notifications/tool-input".j(), "params" to jsonObject("arguments" to embed["arguments"])),
                        jsonObject("jsonrpc" to "2.0".j(), "method" to "ui/notifications/tool-result".j(), "params" to embed.obj("result")))
                    notifications.forEach { browser?.evaluateJavascript("deliver(${it.toString().replace("<", "\\u003c")})", null) }
                    return@launch
                }
                "ui/notifications/size-changed", "notifications/message", "ui/notifications/cancelled" -> return@launch
                else -> error("Unsupported App method: $method")
            }
            if (id != null) browser?.evaluateJavascript("deliver(${jsonObject("jsonrpc" to "2.0".j(), "id" to id, "result" to result).toString().replace("<", "\\u003c")})", null)
        } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) {
            failure = error.message
            if (id != null) browser?.evaluateJavascript("deliver(${jsonObject("jsonrpc" to "2.0".j(), "id" to id, "error" to jsonObject("code" to JsonPrimitive(-32603), "message" to error.message.orEmpty().j())).toString().replace("<", "\\u003c")})", null)
        }
    } }
    val bridge = remember { object { @JavascriptInterface fun request(value: String) { receive(value) } } }
    DisposableEffect(Unit) { onDispose { browser?.removeJavascriptInterface("OwuHost"); browser?.stopLoading(); browser?.destroy(); browser = null } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { browser?.scrollY == null || browser?.scrollY == 0 }, header = { Text(embed.string("tool_name"), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge) }, content = {
        Column(Modifier.fillMaxWidth()) {
            if (resource == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            resource?.let { data ->
                val document = remember(data) { appDocument(data) }
                AndroidView(factory = { androidContext -> WebView(androidContext).apply {
                    settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
                    settings.domStorageEnabled = false; settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.setSupportMultipleWindows(false)
                    webViewClient = object : WebViewClient() { override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true }
                    addJavascriptInterface(bridge, "OwuHost"); browser = this
                    loadDataWithBaseURL("https://owu-app.invalid/", document, "text/html", "UTF-8", null)
                } }, modifier = Modifier.fillMaxWidth().height(480.dp))
            }
            failure?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        }
    })
    proposal?.let { (text, link, decision) -> AlertDialog(onDismissRequest = { decision.complete(false); proposal = null }, title = { Text(stringResource(if (link) R.string.owu_app_open_link else R.string.owu_app_message)) }, text = { Text(text, maxLines = 12) },
        confirmButton = { TextButton(onClick = { scope.launch {
            try {
                check(client === viewModel.openWebUi.api && viewModel.currentConversationId.value == local) { "聊天或连接已切换" }
                if (link) androidContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text)))
                else {
                    val composer = viewModel.conversationComposer
                    composer.load(local)
                    try { val current = composer.state(local).value.text; check(composer.persistIngressText(local, if (current.isBlank()) text else "$current\n$text")) { "输入框暂不可用" } }
                    finally { composer.release(local) }
                }
                decision.complete(true)
            } catch (error: Exception) { failure = error.message; decision.complete(false) }
            proposal = null
        } }) { Text(stringResource(if (link) R.string.owu_app_open_link else R.string.owu_app_fill_input)) } }, dismissButton = { TextButton(onClick = { decision.complete(false); proposal = null }) { Text(stringResource(R.string.cancel)) } }) }
}

private fun appDocument(data: JsonObject): String {
    fun escaped(value: String) = value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
    val policies = listOf(data.string("csp"), data.string("additional_csp")).filter(String::isNotBlank)
    val html = policies.joinToString("") { "<meta http-equiv=\"Content-Security-Policy\" content=\"${escaped(it)}\">" } + data.string("html")
    val encoded = html.j().toString().replace("<", "\\u003c")
    return """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,iframe{margin:0;border:0;width:100%;height:100%;overflow:hidden}</style></head><body><iframe id="app" sandbox="allow-scripts allow-forms"></iframe><script>
const app=document.getElementById('app');function deliver(value){app.contentWindow.postMessage(value,'*')}
addEventListener('message',event=>{if(event.source===app.contentWindow&&event.data&&event.data.jsonrpc==='2.0')OwuHost.request(JSON.stringify(event.data))});app.srcdoc=$encoded;
</script></body></html>"""
}
