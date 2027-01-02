package com.newoether.agora.owu

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** v2 authenticated reverse relay for an explicitly selected Open Terminal. URLs/keys stay on device. */
internal class OwuTether(private val bridge: OpenWebUiBridge, private val api: OwuApi, private val scope: CoroutineScope,
    private val cache: File, private val connectionId: String, private val name: String, address: String, private val key: String) {
    val status = MutableStateFlow("未连接")
    private val base = address.toHttpUrl().also { require(it.scheme in setOf("http", "https")) }
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(300, TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).build()
    private val streams = ConcurrentHashMap<String, Relay>()
    private val completed = ConcurrentHashMap.newKeySet<String>()
    private val completedOrder = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private var socket: WebSocket? = null
    private var open = false
    private val window = 256 * 1024
    private data class Packet(val header: JsonObject, val bytes: ByteArray)
    fun connect() {
        check(bridge.api === api) { "OpenWebUI 账户已切换" }
        require(name.trim().isNotBlank()) { "请输入设备名称" }
        status.value = "连接与认证中…"
        socket = api.socket("api/v1/tether/connect", object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(buildJsonObject {
                    put("type", "hello"); put("version", 2); put("token", api.token); put("connection_id", connectionId); put("name", name.trim())
                    put("window", window); put("max_concurrent_streams", 4); put("services", JsonArray(listOf("native_terminal".j())))
                    put("connections", JsonArray(listOf(jsonObject("service" to "native_terminal".j(), "type" to "terminal".j(), "name" to name.trim().j()))))
                }.toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                try { val data = wireJson.parseToJsonElement(text).jsonObject
                    require(data.string("type") == "ready") { "Tether 握手响应无效" }; open = true; status.value = "已认证并连接 · $name"
                    scope.launch { runCatching { bridge.refreshMachines() } }
                } catch (failure: Exception) { close(); status.value = failure.message.orEmpty() }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                try { require(bridge.api === api && open) { "账户连接已切换" }
                    val packet = decode(bytes.toByteArray()); val id = packet.header.string("stream")
                    if (id in completed || !streams.containsKey(id) && packet.header.string("type") in setOf("cancel", "close", "window")) return
                    val relay = streams[id] ?: run {
                        require(packet.header.string("type") in setOf("http-open", "ws-open") && packet.header.string("service") == "native_terminal") { "不支持的 Tether 服务" }
                        require(streams.size < 4) { "Tether 并发连接已满" }
                        Relay(id).also { streams[id] = it; it.start() }
                    }
                    if (!relay.incoming.trySend(packet).isSuccess) relay.fail("Tether 输入超过缓冲限制")
                } catch (failure: Exception) { close(); status.value = failure.message ?: "Tether 协议错误" }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { stopStreams(); status.value = "连接关闭（$code）$reason" }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { stopStreams(); status.value = t.message ?: "Tether 连接中断，操作结果可能未知" }
        })
    }
    private fun stopStreams() { open = false; streams.values.toList().forEach { it.stop() }; streams.clear() }
    fun close() { stopStreams(); socket?.cancel(); socket = null; status.value = "已断开，进行中操作的结果可能未知" }
    private fun decode(raw: ByteArray): Packet {
        require(raw.size in 4..(65536 + 4100)); val length = ByteBuffer.wrap(raw, 0, 4).int
        require(length in 1..4096 && length <= raw.size - 4)
        val header = wireJson.parseToJsonElement(String(raw, 4, length, Charsets.UTF_8)).jsonObject
        require(header.string("stream").length == 36); require((header["sequence"] as? JsonPrimitive)?.intOrNull?.let { it >= 0 } == true)
        return Packet(header, raw.copyOfRange(4 + length, raw.size))
    }
    private inner class Relay(val id: String) {
        val incoming = Channel<Packet>(16)
        private val credit = MutableStateFlow(window)
        private val lock = Mutex()
        private var sequence = 0; private var expected = 0
        private var job: Job? = null; private var call: Call? = null; private var localSocket: WebSocket? = null
        private var upload: File? = null; private var uploadBytes = 0L
        private val wsParts = ByteArrayOutputStream()
        private var wsKind = ""
        private val output = Channel<Packet>(16)
        private var stopped = false
        fun start() { job = scope.launch(Dispatchers.IO) {
            try { coroutineScope {
                var hello: JsonObject? = null
                var httpStarted = false
                launch { for (packet in output) send(packet.header.string("type"), packet.bytes, packet.header - "type") }
                for (packet in incoming) {
                    val header = packet.header; val type = header.string("type")
                    require(header["sequence"]?.jsonPrimitive?.intOrNull == expected++) { "Tether 丢失数据帧" }
                    when (type) {
                        "http-open", "ws-open" -> {
                            require(hello == null); hello = header
                            if (type == "http-open") upload = File.createTempFile("owu-tether-", ".body", cache)
                            else openWebSocket(header)
                        }
                        "window" -> { val count = header["bytes"]?.jsonPrimitive?.intOrNull ?: 0; lock.withLock { require(count > 0 && credit.value + count <= window); credit.value += count } }
                        "data" -> {
                            require(hello != null)
                            if (hello.string("type") == "http-open") {
                                require(!httpStarted); uploadBytes += packet.bytes.size; require(uploadBytes <= 256L * 1024 * 1024) { "Tether 上传超过 256 MiB" }; upload!!.appendBytes(packet.bytes)
                            } else {
                                require(wsParts.size() + packet.bytes.size <= 16 * 1024 * 1024) { "Tether WebSocket 消息过大" }
                                val kind = header.string("kind"); if (wsParts.size() == 0) wsKind = kind else require(wsKind == kind)
                                wsParts.write(packet.bytes)
                                if (header.flag("final")) { val bytes = wsParts.toByteArray(); wsParts.reset(); require(if (wsKind == "text") localSocket?.send(bytes.toString(Charsets.UTF_8)) == true else localSocket?.send(bytes.toByteString()) == true) { "服务端连接尚未就绪或已中断" } }
                            }
                            if (packet.bytes.isNotEmpty()) send("window", fields = mapOf("bytes" to JsonPrimitive(packet.bytes.size)))
                        }
                        "end" -> if (hello?.string("type") == "http-open") { require(!httpStarted); httpStarted = true; val fixed = checkNotNull(hello); launch { http(fixed) } } else { localSocket?.close(1000, ""); break }
                        "cancel", "close", "error" -> break
                        else -> error("未知 Tether 帧")
                    }
                }
            } } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { runCatching { send("error", fields = mapOf("message" to (failure.message ?: "Relay failed").take(500).j())) } }
            finally { stop() }
        } }
        fun fail(message: String) { scope.launch { runCatching { send("error", fields = mapOf("message" to message.j())) }; stop() } }
        fun stop() { if (stopped) return; stopped = true; incoming.close(); output.close(); call?.cancel(); localSocket?.cancel(); upload?.delete(); streams.remove(id); completed.add(id); completedOrder.add(id); while (completedOrder.size > 1024) completedOrder.poll()?.let(completed::remove); job?.cancel() }
        private suspend fun send(type: String, bytes: ByteArray = byteArrayOf(), fields: Map<String, JsonElement> = emptyMap()) {
            require(bytes.size <= 65536)
            while (true) { withTimeout(300000) { credit.first { it >= bytes.size } }; val sent = lock.withLock {
                if (credit.value < bytes.size) false else {
                    require(!stopped && bridge.api === api && open)
                    credit.value -= bytes.size
                    val header = JsonObject(fields + mapOf("type" to type.j(), "stream" to id.j(), "sequence" to JsonPrimitive(sequence++))).toString().toByteArray()
                    require(header.size <= 4096)
                    val raw = ByteBuffer.allocate(4 + header.size + bytes.size).putInt(header.size).put(header).put(bytes).array()
                    require(socket?.send(raw.toByteString()) == true) { "Tether 发送失败" }; true
                }
            }; if (sent) return }
        }
        private fun localRequest(header: JsonObject, websocket: Boolean): Request.Builder {
            val path = header.string("path"); require(path.startsWith('/') && !path.startsWith("//") && '\\' !in path) { "无效服务路径" }
            val url = base.newBuilder().encodedPath(base.encodedPath.trimEnd('/') + path).encodedQuery(header.string("query").ifBlank { null }).build()
            require(url.host == base.host && url.port == base.port && url.encodedPath.startsWith(base.encodedPath.trimEnd('/') + "/"))
            val request = Request.Builder().url(if (websocket) url.toString().replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") else url.toString())
            header.obj("headers").forEach { (name, value) -> if (name.lowercase() !in setOf("host", "authorization", "cookie", "connection", "content-length", "transfer-encoding", "upgrade", "sec-websocket-key", "sec-websocket-version", "sec-websocket-extensions")) request.header(name, value.jsonPrimitive.content) }
            if (key.isNotBlank()) request.header("Authorization", "Bearer $key")
            return request
        }
        private suspend fun http(header: JsonObject) {
            val method = header.string("method").uppercase(); require(method in setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"))
            val body = if (method in setOf("GET", "HEAD")) null else upload!!.asRequestBody(header.obj("headers").entries.firstOrNull { it.key.equals("content-type", true) }?.value?.jsonPrimitive?.content?.toMediaTypeOrNull())
            val request = localRequest(header, false).method(method, body).build()
            val localCall = http.newCall(request); call = localCall
            
            try { localCall.execute().use { response ->
                val headers = buildJsonObject { response.headers.forEach { (name, value) -> if (name.lowercase() !in setOf("set-cookie", "connection", "transfer-encoding")) put(name, value) } }
                send("http-response", fields = mapOf("status" to JsonPrimitive(response.code), "headers" to headers))
                response.body.byteStream().use { input -> val buffer = ByteArray(65536); while (true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if (count < 0) break; send("data", buffer.copyOf(count)) } }
                send("end"); incoming.close(); output.close()
            } } catch (failure: Exception) { fail(failure.message ?: "服务请求中断，结果可能未知") }
        }
        private fun openWebSocket(header: JsonObject) {
            localSocket = http.newWebSocket(localRequest(header, true).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { emit("ws-ready") }
                private fun message(bytes: ByteArray, kind: String) {
                    if (bytes.size > 16 * 1024 * 1024) { fail("服务 WebSocket 消息过大"); return }
                    for (offset in 0 until maxOf(1, bytes.size) step 65536) emit("data", bytes.copyOfRange(offset, minOf(offset + 65536, bytes.size)), mapOf("kind" to kind.j(), "final" to JsonPrimitive(offset + 65536 >= bytes.size)))
                }
                override fun onMessage(webSocket: WebSocket, text: String) { message(text.toByteArray(), "text") }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { message(bytes.toByteArray(), "binary") }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { emit("end", fields = mapOf("code" to JsonPrimitive(code))) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { fail(t.message ?: "服务 WebSocket 中断") }
            })
        }
        private fun emit(type: String, bytes: ByteArray = byteArrayOf(), fields: Map<String, JsonElement> = emptyMap()) { if (!output.trySend(Packet(JsonObject(fields + ("type" to type.j())), bytes)).isSuccess) fail("Tether 输出超过缓冲限制") }
    }
}
