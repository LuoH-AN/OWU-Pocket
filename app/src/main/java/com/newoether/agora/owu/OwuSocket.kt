package com.newoether.agora.owu

import io.socket.client.IO
import com.newoether.agora.api.HttpClient
import io.socket.client.Socket
import io.socket.client.Ack
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import org.json.JSONObject
import okhttp3.HttpUrl.Companion.toHttpUrl

data class OwuSession(val endpoint: OwuEndpoint, val token: String, val user: JsonObject)
data class OwuInteraction(val id: String, val kind: String, val payload: JsonObject, val respond: (JsonElement) -> Unit)

class OwuSocket {
    val connected = MutableStateFlow(false)
    val events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 256)
    val interactions = MutableSharedFlow<OwuInteraction>(extraBufferCapacity = 16)
    internal val collaborationEvents = MutableSharedFlow<JsonObject>(extraBufferCapacity = 256)
    internal val documents = MutableSharedFlow<JsonObject>(extraBufferCapacity = 128)
    private var socket: Socket? = null
    private var activeChat: String? = null

    fun connect(session: OwuSession) {
        close()
        val options = IO.Options().apply {
            path = session.endpoint.socketPath
            auth = mapOf("token" to session.token)
            extraHeaders = mapOf("Authorization" to listOf("Bearer ${session.token}"))
            reconnection = true
            reconnectionDelay = 1000
            reconnectionDelayMax = 10000
            timeout = 10000
            callFactory = HttpClient.client
            webSocketFactory = HttpClient.client
        }
        val origin = session.endpoint.root.toHttpUrl().newBuilder().encodedPath("/").build().toString()
        val created = IO.socket(origin, options)
        socket = created
        created.on(Socket.EVENT_CONNECT) {
            connected.value = true
            activeChat?.let { join(it) }
            events.tryEmit(jsonObject("data" to jsonObject("type" to "client:reconnected".j())))
        }
        created.on(Socket.EVENT_DISCONNECT) { connected.value = false }
        created.on(Socket.EVENT_CONNECT_ERROR) { args ->
            connected.value = false
            OwuDiagnostics.record("SOCKET ERROR", args.joinToString(), listOf(session.token))
        }
        created.on("events:channel") { args ->
            args.firstOrNull()?.let { runCatching { wireJson.parseToJsonElement(it.toString()).jsonObject }
                .getOrNull()?.let(collaborationEvents::tryEmit) }
        }
        listOf("ydoc:document:state", "ydoc:document:update", "error").forEach { name ->
            created.on(name) { args -> args.firstOrNull()?.let { raw ->
                runCatching { wireJson.parseToJsonElement(raw.toString()).jsonObject }.getOrNull()?.let { value ->
                    documents.tryEmit(JsonObject(value + ("event" to name.j())))
                }
            } }
        }
        created.on("events") { args ->
            args.firstOrNull()?.let { item ->
                runCatching { wireJson.parseToJsonElement(item.toString()).jsonObject }
                    .onFailure { OwuDiagnostics.error("SOCKET JSON ERROR", it, listOf(session.token)) }
                    .getOrNull()?.let { envelope ->
                    val ack = args.lastOrNull() as? Ack
                    val event = envelope.obj("data")
                    if (ack != null && event.string("type") in setOf("request:user_input", "confirmation", "input")) {
                        val payload = JsonObject(event.obj("data") + ("chat_id" to envelope.string("chat_id").j()))
                        interactions.tryEmit(OwuInteraction(payload.string("interaction_id"), event.string("type"), payload) { answer ->
                            val value: Any = when (answer) {
                                is JsonPrimitive -> answer.booleanOrNull ?: answer.content
                                else -> JSONObject(answer.toString())
                            }
                            ack.call(value)
                        })
                    } else if (ack != null) ack.call(JSONObject().put("error", "This interaction requires the OWU web client"))
                    else { events.tryEmit(envelope); collaborationEvents.tryEmit(envelope) }
                }
            }
        }
        created.connect()
    }

    suspend fun sessionId(): String? = withTimeoutOrNull(7000) { connected.first { it }; socket?.id() }
    internal fun emit(name: String, data: JsonObject) { socket?.emit(name, JSONObject(data.toString())) }
    internal suspend fun request(name: String, data: JsonObject): JsonElement {
        val connection = checkNotNull(socket) { "实时连接不可用，请重试" }
        check(connected.value) { "实时连接已断开，请等待重连" }
        return checkNotNull(withTimeoutOrNull(15000) {
            suspendCancellableCoroutine<JsonElement> { continuation ->
                connection.emit(name, JSONObject(data.toString()), Ack { args ->
                    if (continuation.isActive) continuation.resumeWith(runCatching {
                        check(connection === socket && connected.value) { "实时连接已切换" }
                        wireJson.parseToJsonElement(args.firstOrNull()?.toString() ?: "null")
                    })
                })
            }
        }) { "服务端未确认保存，结果未知；请重新读取后再操作" }
    }
    fun join(chatId: String) {
        if (activeChat != null && activeChat != chatId) emitRoom(activeChat!!, "leave")
        activeChat = chatId
        emitRoom(chatId, "join")
    }
    private fun emitRoom(chatId: String, type: String) {
        socket?.emit("events:chat", JSONObject().put("chat_id", chatId).put("data", JSONObject().put("type", type)))
    }
    fun markRead(chatId: String) { emitRoom(chatId, "last_read_at") }
    fun close() { socket?.off(); socket?.disconnect(); socket = null; connected.value = false; activeChat = null }
}
