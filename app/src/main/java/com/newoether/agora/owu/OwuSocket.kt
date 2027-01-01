package com.newoether.agora.owu

import io.socket.client.IO
import com.newoether.agora.api.HttpClient
import io.socket.client.Socket
import io.socket.client.Ack
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import org.json.JSONObject
import okhttp3.HttpUrl.Companion.toHttpUrl

data class OwuSession(val endpoint: OwuEndpoint, val token: String, val user: JsonObject)
data class OwuInteraction(val id: String, val kind: String, val payload: JsonObject, val respond: (JsonElement) -> Unit)

class OwuSocket {
    val connected = MutableStateFlow(false)
    val events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 256)
    val interactions = MutableSharedFlow<OwuInteraction>(extraBufferCapacity = 16)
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
                    else events.tryEmit(envelope)
                }
            }
        }
        created.connect()
    }

    suspend fun sessionId(): String? = withTimeoutOrNull(7000) { connected.first { it }; socket?.id() }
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
