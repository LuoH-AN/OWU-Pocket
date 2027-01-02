package com.newoether.agora.owu

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

/** Yjs is only a codec. Canvas rendering, selection and editing remain native Compose. */
@SuppressLint("SetJavaScriptEnabled")
internal class OwuCanvasDocument(context: Context, private val owner: OwuCollaboration, val id: String) {
    val data = MutableStateFlow(JsonObject(emptyMap()))
    val ready = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val loaded = CompletableDeferred<Unit>()
    private val writes = Mutex()
    private val browser = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        webViewClient = object : WebViewClient() { override fun onPageFinished(view: WebView, url: String) { loaded.complete(Unit) } }
        val codec = context.assets.open("owu-canvas-protocol.js").bufferedReader().use { it.readText() }
        loadDataWithBaseURL("https://owu-canvas.invalid/", "<!doctype html><script>$codec</script>", "text/html", "UTF-8", null)
    }
    private val document get() = "canvas:$id"
    private suspend fun evaluate(code: String): JsonElement {
        withTimeout(10000) { loaded.await() }
        owner.current()
        val raw = suspendCancellableCoroutine<String> { continuation -> browser.evaluateJavascript(
            "(()=>{try{return JSON.stringify({value:$code})}catch(e){return JSON.stringify({error:String(e.message||e)})}})()"
        ) { if (continuation.isActive) continuation.resumeWith(Result.success(it)) } }
        val result = wireJson.parseToJsonElement(wireJson.parseToJsonElement(raw).jsonPrimitive.content).jsonObject
        check(result.string("error").isBlank()) { result.string("error") }
        owner.current(); return result["value"] ?: JsonNull
    }
    suspend fun join() = writes.withLock {
        owner.current(); ready.value = false; error.value = null
        evaluate("OwuCanvas.reset()")
        owner.socket.emit("ydoc:document:join", jsonObject("document_id" to document.j(), "user_color" to "#4c8dff".j()))
    }
    suspend fun receive(event: JsonObject) = writes.withLock {
        if (event.string("document_id") != document) return@withLock
        val update = event["state"] ?: event["update"] ?: return@withLock
        data.value = evaluate("OwuCanvas.apply($update)").jsonObject
        if (event["state"] != null) ready.value = true
    }
    suspend fun edit(map: String, element: String, value: JsonObject?, expected: JsonObject?) = writes.withLock {
        owner.current(); check(ready.value && owner.socket.connected.value) { "画布正在连接，请稍后重试" }
        error.value = null
        val edit = evaluate("OwuCanvas.edit(${map.j()},${element.j()},${value ?: JsonNull},${expected ?: JsonNull})").jsonObject
        try {
            val answer = owner.socket.request("ydoc:document:update", jsonObject("document_id" to document.j(),
                "update" to edit["update"], "data" to edit["data"], "flush" to JsonPrimitive(true)))
            owner.current()
            check((answer as? JsonObject)?.flag("ok") == true) { (answer as? JsonObject)?.string("error")?.takeIf(String::isNotBlank) ?: "服务端未保存画布，请重新读取" }
            val saved = owner.detail(OwuWorkspaceKind.CANVASES, id).obj("data")
            check(canvasJsonEquals(saved.obj(map)[element] ?: JsonNull, value ?: JsonNull)) { "此元素未保存或已被其他成员修改，请重新读取" }
            data.value = edit.obj("data")
        } catch (failure: Exception) {
            ready.value = false; error.value = failure.message
            owner.socket.emit("ydoc:document:state", jsonObject("document_id" to document.j()))
            throw failure
        }
    }
    fun close() {
        if (owner.bridge.api === owner.api) owner.socket.emit("ydoc:document:leave", jsonObject("document_id" to document.j()))
        browser.stopLoading(); browser.destroy(); ready.value = false
    }
}

private fun canvasJsonEquals(a: JsonElement, b: JsonElement): Boolean = when {
    a is JsonObject && b is JsonObject -> a.keys == b.keys && a.all { (key, value) -> canvasJsonEquals(value, b.getValue(key)) }
    a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { canvasJsonEquals(a[it], b[it]) }
    a is JsonPrimitive && b is JsonPrimitive && !a.isString && !b.isString && a.doubleOrNull != null && b.doubleOrNull != null -> a.doubleOrNull == b.doubleOrNull
    else -> a == b
}
