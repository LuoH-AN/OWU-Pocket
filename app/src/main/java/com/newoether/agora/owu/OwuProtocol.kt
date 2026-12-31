package com.newoether.agora.owu

import com.newoether.agora.model.ChatMessage
import com.newoether.agora.model.MessageSegment
import com.newoether.agora.model.MessageStatus
import com.newoether.agora.model.Participant
import com.newoether.agora.model.ToolExecutionStates
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

val wireJson = Json { ignoreUnknownKeys = true }
fun JsonObject.string(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
fun JsonObject.obj(key: String): JsonObject = get(key) as? JsonObject ?: JsonObject(emptyMap())
fun JsonObject.array(key: String): JsonArray = get(key) as? JsonArray ?: JsonArray(emptyList())
fun JsonObject.flag(key: String): Boolean = (get(key) as? JsonPrimitive)?.booleanOrNull == true
fun jsonObject(vararg pairs: Pair<String, JsonElement>): JsonObject = JsonObject(mapOf(*pairs))
fun String.j(): JsonPrimitive = JsonPrimitive(this)

data class OwuEndpoint(val root: String) {
    val socketPath: String get() = root.toHttpUrl().encodedPath.trimEnd('/') + "/ws/socket.io/"
    fun url(path: String): String = root + "/" + path.trimStart('/')
    companion object {
        const val LOCAL = "http://127.0.0.1:8080"
        fun parse(input: String): OwuEndpoint {
            val url = input.trim().trimEnd('/').toHttpUrl()
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
                "请填写 OWU 服务地址，不要包含账号、查询参数或页面锚点"
            }
            var path = url.encodedPath.trimEnd('/')
            for (suffix in listOf("/api/v1", "/api")) if (path.endsWith(suffix)) {
                path = path.removeSuffix(suffix)
                break
            }
            return OwuEndpoint(url.newBuilder().encodedPath(path.ifEmpty { "/" }).build().toString().trimEnd('/'))
        }
    }
}

data class OwuChoice(val id: String, val name: String, val raw: JsonObject = JsonObject(emptyMap()))
data class OwuChat(val id: String, val title: String, val raw: JsonObject, val messages: Map<String, JsonObject>, val currentId: String?) {
    val writable: Boolean get() = raw["write_access"]?.let { (it as? JsonPrimitive)?.booleanOrNull } != false
    val active: Boolean get() = raw.array("run_ids").isNotEmpty()
    val machineId: String get() = raw.obj("chat").string("machine_id")
    val modelId: String get() = (raw.obj("chat").array("models").firstOrNull() as? JsonPrimitive)?.content.orEmpty()
    fun branch(leaf: String? = currentId): List<JsonObject> {
        val result = mutableListOf<JsonObject>()
        val seen = mutableSetOf<String>()
        var cursor = leaf ?: messages.values.lastOrNull()?.string("id")
        while (!cursor.isNullOrBlank() && seen.add(cursor)) {
            val message = messages[cursor] ?: break
            result.add(message)
            cursor = message.string("parentId").ifBlank { null }
        }
        return result.asReversed()
    }
    fun withMessage(message: JsonObject): OwuChat = copy(messages = messages + (message.string("id") to message), currentId = message.string("id"))
    companion object {
        fun parse(raw: JsonObject): OwuChat {
            val chat = raw.obj("chat")
            val history = chat.obj("history")
            val messages = history.obj("messages").mapNotNull { (id, value) ->
                (value as? JsonObject)?.let { id to JsonObject(it + ("id" to id.j())) }
            }.toMap().ifEmpty {
                chat.array("messages").mapNotNull { it as? JsonObject }.filter { it.string("id").isNotEmpty() }
                    .associateBy { it.string("id") }
            }
            return OwuChat(raw.string("id"), raw.string("title").ifBlank { chat.string("title") }, raw, messages,
                history.string("currentId").ifBlank { raw.string("current_message_id") }.ifBlank { null })
        }
    }
}

fun contentText(value: JsonElement?): String = when (value) {
    is JsonPrimitive -> value.contentOrNull.orEmpty()
    is JsonArray -> value.mapNotNull { it as? JsonObject }.joinToString("") { part ->
        val text = part["text"]
        if (text is JsonObject) text.string("value") else (text as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
    else -> ""
}

fun messageAnswer(raw: JsonObject): String {
    val output = raw.array("output").mapNotNull { it as? JsonObject }.filter { it.string("type") == "message" }
    val text = if (output.isNotEmpty()) output.joinToString("\n") { contentText(it["content"]) } else contentText(raw["content"])
    return if (raw.string("role") == "user") plainOwuUserText(text) else text
}

/** Display old automatically wrapped messages without changing the server's transcript. */
fun plainOwuUserText(text: String): String = Regex(
    "\\A<agora_user_message\\s+sent_date=\"[^\"]*\"\\s+sent_time=\"[^\"]*\">\\r?\\n([\\s\\S]*)\\r?\\n</agora_user_message>\\z"
).matchEntire(text)?.groupValues?.get(1) ?: text

fun messageThought(raw: JsonObject): String = raw.string("reasoning_content").ifBlank {
    raw.array("output").mapNotNull { it as? JsonObject }.filter { it.string("type") == "reasoning" }
        .joinToString("\n") { contentText(it["summary"]).ifBlank { contentText(it["content"]) } }
}

fun pendingCalls(raw: JsonObject): List<JsonObject> {
    val output = raw.array("output").mapNotNull { it as? JsonObject }
    val completed = output.filter { it.string("type") == "function_call_output" }.map { it.string("call_id") }.toSet()
    return output.filter { it.string("type") == "function_call" &&
        it.string("call_id").ifBlank { it.string("id") } !in completed &&
        it.string("status") in setOf("pending", "queued", "requires_approval") && !it.flag("approved") }
}

/** Project the OWU transcript into Agora's shared presentation contract. Raw OWU records stay intact. */
fun agoraMessage(raw: JsonObject): ChatMessage {
    val thought = messageThought(raw)
    val segments = buildList {
        if (thought.isNotBlank()) add(MessageSegment("thought", thought))
        val output = raw.array("output").mapNotNull { it as? JsonObject }
        output.filter { it.string("type") == "function_call" }.forEach { call ->
            val id = call.string("call_id").ifBlank { call.string("id") }
            val result = output.lastOrNull { it.string("type") == "function_call_output" && it.string("call_id") == id }
            val state = when {
                call.string("status") in setOf("failed", "rejected", "error") || result?.string("status") in setOf("failed", "rejected", "error") -> ToolExecutionStates.FAILED
                call.string("status") in setOf("cancelled", "canceled", "stopped") -> ToolExecutionStates.STOPPED
                result != null || call.string("status") in setOf("completed", "success", "succeeded") -> ToolExecutionStates.SUCCEEDED
                raw.flag("done") -> ToolExecutionStates.STOPPED
                else -> ToolExecutionStates.RUNNING
            }
            add(MessageSegment("tool", content = call.string("name"), toolName = call.string("name"),
                toolArgs = contentText(call["arguments"]).ifBlank { call["arguments"]?.toString().orEmpty() }, toolCallId = id,
                toolResult = result?.let { contentText(it["output"]).ifBlank { it["output"]?.toString().orEmpty() } },
                toolState = state, toolDisplayName = call.string("name"), remoteToolSource = "open_web_ui"))
        }
    }
    return ChatMessage(id = raw.string("id"), parentId = raw.string("parentId").ifBlank { null }, text = messageAnswer(raw),
        participant = if (raw.string("role") == "user") Participant.USER else Participant.MODEL,
        status = if (raw.obj("error").isNotEmpty()) MessageStatus.ERROR else if (raw["done"] == JsonPrimitive(false)) MessageStatus.SENDING else MessageStatus.SUCCESS,
        thoughts = thought.ifBlank { null }, segments = segments, modelName = raw.string("modelName").ifBlank { raw.string("model") })
}

data class OwuStreamDelta(val content: String = "", val thought: String = "", val snapshot: JsonObject? = null, val done: Boolean = false, val error: String? = null)

fun parseStreamDelta(raw: JsonObject): OwuStreamDelta {
    val error = raw["error"]?.let { if (it is JsonObject) it.string("message").ifBlank { it.string("content") } else contentText(it) }
    val choice = raw.array("choices").firstOrNull() as? JsonObject
    val delta = choice?.obj("delta") ?: JsonObject(emptyMap())
    return OwuStreamDelta(contentText(delta["content"]), delta.string("reasoning_content").ifBlank { delta.string("reasoning") },
        snapshot = raw.takeIf { it.containsKey("output") || it.containsKey("content") || it.containsKey("done") },
        done = raw.flag("done") || (choice?.string("finish_reason")?.isNotBlank() == true), error = error?.takeIf { it.isNotBlank() })
}
