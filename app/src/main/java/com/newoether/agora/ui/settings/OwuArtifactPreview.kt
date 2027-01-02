package com.newoether.agora.ui.settings

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

/** The server's signed page runs inside its required two frames, with no account token in the browser. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OwuArtifactPreview(owner: OwuCollaboration, artifact: JsonObject, path: String, dismiss: () -> Unit) {
    var view by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var decision by remember { mutableStateOf<Pair<JsonObject, CompletableDeferred<Boolean>>?>(null) }
    val scope = rememberCoroutineScope()
    val tools = artifact.obj("data").array("tools").workspaceRows()
    val id = artifact.string("id")
    val theme = if (MaterialTheme.colorScheme.surface.luminanceForArtifact() < .5f) "dark" else "light"
    LaunchedEffect(retry) { error = null; view = null; try { view = owner.artifactView(id, artifact.string("version_id")) }
        catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } }
    fun deliver(response: JsonObject) { browser?.evaluateJavascript("deliver(${response.toString().replace("<", "\\u003c")})", null) }
    fun receive(raw: String) { scope.launch {
        var requestId: JsonElement? = null
        try {
            require(raw.length <= 1024 * 1024) { "作品请求过大" }
            owner.current(); val request = wireJson.parseToJsonElement(raw).jsonObject; requestId = request["id"]
            val result: JsonElement = when (request.string("type")) {
                "set" -> {
                    check(artifact.flag("write_access")) { "作品只读" }
                    val key = request.string("key"); require(key.isNotBlank()) { "状态名称为空" }
                    owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/state/update"), jsonObject("changes" to jsonObject(key to request["value"])))
                    JsonNull
                }
                "call" -> {
                    val name = request.string("name"); val tool = checkNotNull((view?.array("tools")?.workspaceRows() ?: tools).firstOrNull { it.string("name") == name }) { "作品未获准使用此工具" }
                    check(decision == null) { "请先处理上一个工具请求" }
                    if (!tool.flag("read_only")) {
                        val answer = CompletableDeferred<Boolean>(); decision = request to answer
                        check(answer.await()) { "已取消工具调用" }; owner.current()
                    }
                    owner.request(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/call"), jsonObject("name" to name.j(), "arguments" to request.obj("arguments"))).jsonObject["result"] ?: JsonNull
                }
                "preview" -> {
                    check(artifact.flag("write_access")) { "作品只读" }
                    val data = request.string("image").substringAfter("base64,", "")
                    require(data.length <= 4 * 1024 * 1024) { "预览图片过大" }
                    if (data.isNotBlank()) {
                        val bytes = android.util.Base64.decode(data, android.util.Base64.DEFAULT)
                        owner.current(); owner.api.multipart(owner.route(OwuWorkspaceKind.ARTIFACTS, id, "/preview"), listOf(Triple("preview.png", "image/png", bytes)), mapOf("version_id" to artifact.string("version_id")), "file"); owner.current()
                    }
                    return@launch
                }
                "open" -> return@launch
                else -> error("作品请求不受支持")
            }
            owner.current(); if (requestId != null) deliver(jsonObject("type" to "result".j(), "id" to requestId, "value" to result))
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            error = failure.message
            if (requestId != null) deliver(jsonObject("type" to "result".j(), "id" to requestId, "error" to failure.message.orEmpty().j()))
        }
    } }
    val bridge = remember { object { @JavascriptInterface fun request(text: String) { receive(text) } } }
    LaunchedEffect(owner, id) { owner.socket.collaborationEvents.collect { envelope ->
        val event = envelope.obj("data")
        if (event.obj("data").string("id") == id) when (event.string("type")) {
            "artifact:state:updated" -> deliver(jsonObject("type" to "change".j(), "changes" to event.obj("data")["changes"]))
            "artifact:access:updated" -> { browser?.stopLoading(); browser?.loadUrl("about:blank"); error = "作品权限已改变，请关闭后重新打开" }
        }
    } }
    DisposableEffect(Unit) { onDispose { decision?.second?.complete(false); browser?.removeJavascriptInterface("OwuArtifactHost"); browser?.stopLoading(); browser?.destroy(); browser = null } }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { browser?.scrollY == null || browser?.scrollY == 0 }, header = { OwuSheetHeader(artifact.workspaceTitle(), dismiss) }, content = {
        Column(Modifier.fillMaxWidth()) {
            error?.let { OwuStatusCard(it, true) { retry++ } }
            if (view == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            view?.let { result -> key(result, retry) {
                val signedBase = owner.api.endpoint.root + result.string("path")
                val url = signedBase.toHttpUrl().newBuilder().apply { path.split('/').forEach { addPathSegment(it) } }.addQueryParameter("theme", theme).addQueryParameter("language", java.util.Locale.getDefault().toLanguageTag()).build().toString()
                val document = artifactHost(url, result.obj("state"), artifact.flag("write_access"))
                AndroidView(onReset = null, onRelease = { released -> released.removeJavascriptInterface("OwuArtifactHost"); released.stopLoading(); released.destroy(); if (browser === released) browser = null }, factory = { context -> WebView(context).apply {
                    settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
                    settings.domStorageEnabled = false; settings.databaseEnabled = false; settings.setGeolocationEnabled(false)
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE; settings.mediaPlaybackRequiresUserGesture = true
                    settings.setSupportMultipleWindows(false); settings.javaScriptCanOpenWindowsAutomatically = false
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame || !request.url.toString().startsWith(signedBase)
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val target = request.url.toString()
                            val sameServer = runCatching { target.toHttpUrl().host == owner.api.endpoint.root.toHttpUrl().host }.getOrDefault(false)
                            if (owner.bridge.api !== owner.api || (result.flag("closed") || sameServer) && target.startsWith("http") && !target.startsWith(signedBase))
                                return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                            return null
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) { if (request.url.toString().startsWith(signedBase)) error = "作品页面加载失败，请重试" }
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) { if (request.url.toString().startsWith(signedBase)) error = "作品页面请求失败：HTTP ${response.statusCode}" }
                    }
                    addJavascriptInterface(bridge, "OwuArtifactHost"); browser = this
                    loadDataWithBaseURL(owner.api.endpoint.root + "/__owu_artifact_host/", document, "text/html", "UTF-8", null)
                } }, modifier = Modifier.fillMaxWidth().height(520.dp))
            } }
        }
    })
    decision?.let { (request, answer) -> AlertDialog(onDismissRequest = { answer.complete(false); decision = null },
        title = { Text("运行作品工具") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(request.string("name")); Text(request.obj("arguments").toString(), maxLines = 12) } },
        confirmButton = { TextButton(onClick = { answer.complete(true); decision = null }) { Text("运行") } }, dismissButton = { TextButton(onClick = { answer.complete(false); decision = null }) { Text("取消") } }) }
}
private fun androidx.compose.ui.graphics.Color.luminanceForArtifact(): Float = red * .2126f + green * .7152f + blue * .0722f
private fun artifactHost(url: String, state: JsonObject, writable: Boolean): String {
    val target = url.j().toString().replace("<", "\\u003c")
    return """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,iframe{border:0;margin:0;width:100%;height:100%}</style></head><body><iframe id="wrapper"></iframe><script>
let port;const wrapper=document.getElementById('wrapper');let child;function deliver(data){port?.postMessage(data)}
wrapper.addEventListener('load',()=>{child=wrapper.contentDocument.getElementById('artifact');child.src=$target});
addEventListener('message',event=>{if(event.source!==child?.contentWindow||event.data?.type!=='artifact:connect')return;
const channel=new MessageChannel();port=channel.port1;port.onmessage=async event=>{const data=event.data;
if(data.type==='preview'&&data.image){const reader=new FileReader();reader.onload=()=>OwuArtifactHost.request(JSON.stringify({type:'preview',image:reader.result}));reader.readAsDataURL(data.image)}
else if(['set','call','open'].includes(data.type))OwuArtifactHost.request(JSON.stringify(data))};
event.source.postMessage({type:'artifact:connected',state:${state.toString().replace("<", "\\u003c")}},'*',[channel.port2]);
if($writable)port.postMessage({type:'preview',width:640,height:400});});
wrapper.srcdoc='<style>html,body,iframe{margin:0;border:0;width:100%;height:100%}</style><iframe id="artifact" sandbox="allow-scripts allow-forms allow-modals" style="border:0;width:100%;height:100%"></iframe>';
</script></body></html>"""
}
