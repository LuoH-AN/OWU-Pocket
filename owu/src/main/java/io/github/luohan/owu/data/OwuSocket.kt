package io.github.luohan.owu.data

import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import org.json.JSONObject
import okhttp3.HttpUrl.Companion.toHttpUrl

class OwuSocket {
    val connected = MutableStateFlow(false)
    val events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 256)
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
        created.on(Socket.EVENT_CONNECT_ERROR) { connected.value = false }
        created.on("events") { args ->
            args.firstOrNull()?.let { item ->
                runCatching { wireJson.parseToJsonElement(item.toString()).jsonObject }.getOrNull()?.let { events.tryEmit(it) }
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
    fun close() { socket?.off(); socket?.disconnect(); socket = null; connected.value = false; activeChat = null }
}
