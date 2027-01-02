package com.newoether.agora.owu

import com.newoether.agora.model.CitationPolicy
import com.newoether.agora.model.CitationRecord
import com.newoether.agora.model.toMessageSegment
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
fun jsonObject(vararg pairs: Pair<String, JsonElement?>): JsonObject = JsonObject(pairs.associate { (key, value) -> key to (value ?: JsonNull) })
fun String.j(): JsonPrimitive = JsonPrimitive(this)

data class OwuEndpoint(val root: String) {
    val socketPath: String get() = root.toHttpUrl().encodedPath.trimEnd('/') + "/ws/socket.io/"
    fun url(path: String): String = root + "/" + path.trimStart('/')
    companion object {
        const val LOCAL = "http://127.0.0.1:8080"
        fun parse(input: String): OwuEndpoint {
            val url = input.trim().trimEnd('/').toHttpUrl()
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
                "请填写 OpenWebUI 服务地址，不要包含账号、查询参数或页面锚点"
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

/** One projection for remote history and live snapshots, preserving OWU output order. */
fun owuSegments(raw: JsonObject): List<MessageSegment> {
    val output = raw.array("output").mapNotNull { it as? JsonObject }
    val finished = raw.flag("done")
    val results = output.filter { it.string("type") == "function_call_output" }.associateBy { it.string("call_id") }
    val segments = buildList {
        output.forEachIndexed { index, item ->
            val itemId = item.string("id").ifBlank { "output:$index" }
            when (item.string("type")) {
                "reasoning" -> {
                    val text = contentText(item["summary"]).ifBlank { contentText(item["content"]) }
                    if (text.isNotBlank()) add(MessageSegment("thought", text, providerItemId = itemId,
                        durationMs = item["duration"]?.jsonPrimitive?.doubleOrNull?.times(1000)?.toLong()))
                }
                "message" -> {
                    val text = contentText(item["content"])
                    if (text.isNotEmpty()) add(MessageSegment("answer", text, providerItemId = itemId))
                }
                "function_call" -> {
                    val id = item.string("call_id").ifBlank { itemId }
                    val result = results[id]
                    val state = when {
                        item.string("status") in setOf("failed", "rejected", "error") || result?.string("status") in setOf("failed", "rejected", "error") -> ToolExecutionStates.FAILED
                        item.string("status") in setOf("cancelled", "canceled", "stopped") -> ToolExecutionStates.STOPPED
                        result != null || item.string("status") in setOf("completed", "success", "succeeded") -> ToolExecutionStates.SUCCEEDED
                        finished -> ToolExecutionStates.STOPPED
                        else -> ToolExecutionStates.RUNNING
                    }
                    add(MessageSegment("tool", item.string("name"), toolName = item.string("name"),
                        toolArgs = contentText(item["arguments"]).ifBlank { item["arguments"]?.toString().orEmpty() },
                        toolCallId = id, toolResult = result?.get("output")?.let { output ->
                            if (output is JsonPrimitive && output.isString) output.content else output.toString()
                        }, toolStructuredResult = result?.get("output")?.takeUnless { it is JsonPrimitive && it.isString }?.toString(),
                        toolState = state, toolDisplayName = item.string("name"), remoteToolSource = "open_web_ui", providerItemId = itemId))
                }
            }
        }
        if (none { it.type == "thought" }) raw.string("reasoning_content").takeIf(String::isNotBlank)?.let {
            add(0, MessageSegment("thought", it, providerItemId = "legacy:thought"))
        }
        if (none { it.type == "answer" }) contentText(raw["content"]).takeIf(String::isNotBlank)?.let {
            add(MessageSegment("answer", if (raw.string("role") == "user") plainOwuUserText(it) else it, providerItemId = "legacy:answer"))
        }
        addAll(owuCitations(raw).map { it.toMessageSegment() })
    }
    if (finished && output.any { it.string("status") in setOf("in_progress", "running", "queued", "pending") }) {
        OwuDiagnostics.conflict(raw.string("id"), output.map { it.string("type") + ":" + it.string("status") })
    }
    return segments
}

fun agoraMessage(raw: JsonObject): ChatMessage {
    val segments = owuSegments(raw)
    return ChatMessage(id = raw.string("id"), parentId = raw.string("parentId").ifBlank { null },
        text = segments.filter { it.type == "answer" }.joinToString("\n") { it.content },
        participant = if (raw.string("role") == "user") Participant.USER else Participant.MODEL,
        status = if (owuErrorText(raw["error"]).isNotBlank()) MessageStatus.ERROR else if (raw["done"] == JsonPrimitive(false)) MessageStatus.SENDING else MessageStatus.SUCCESS,
        thoughts = segments.filter { it.type == "thought" }.joinToString("\n") { it.content }.ifBlank { null },
        segments = segments, modelName = raw.string("modelName").ifBlank { raw.string("model") })
}

fun mergeOwuSnapshot(previous: JsonObject, incoming: JsonObject): JsonObject {
    val merged = (previous + incoming).toMutableMap()
    val oldOutput = previous.array("output")
    val newOutput = incoming.array("output")
    if (!incoming.flag("done") && newOutput.isNotEmpty() && newOutput.size < oldOutput.size &&
        newOutput.indices.all { index -> (newOutput[index] as? JsonObject)?.string("id") == (oldOutput[index] as? JsonObject)?.string("id") }) {
        merged["output"] = oldOutput
    }
    if (previous.flag("done")) merged["done"] = JsonPrimitive(true)
    return JsonObject(merged)
}

data class OwuStreamDelta(val content: String = "", val thought: String = "", val snapshot: JsonObject? = null, val done: Boolean = false, val error: String? = null)

/** OWU emits upstream errors as message/content objects, sometimes JSON encoded again. */
internal fun owuErrorText(value: JsonElement?, depth: Int = 0): String {
    if (value == null || value == JsonNull || depth > 4) return ""
    if (value is JsonObject) {
        val message = owuErrorText(value["error"], depth + 1).ifBlank {
            owuErrorText(value["message"], depth + 1).ifBlank { owuErrorText(value["content"], depth + 1) }
        }
        val code = value.string("code")
        if (message.isBlank()) return code
        return if (message.isNotBlank() && code.isNotBlank() && !message.contains(code)) "$message [$code]" else message
    }
    val text = contentText(value)
    if (text.trimStart().startsWith('{')) {
        val decoded = runCatching { wireJson.parseToJsonElement(text) }.getOrNull()
        if (decoded is JsonObject) owuErrorText(decoded, depth + 1).takeIf(String::isNotBlank)?.let { return it }
    }
    return text
}

fun parseStreamDelta(raw: JsonObject): OwuStreamDelta {
    val error = raw["error"]?.let { owuErrorText(it) }
    val choice = raw.array("choices").firstOrNull() as? JsonObject
    val delta = choice?.obj("delta") ?: JsonObject(emptyMap())
    return OwuStreamDelta(contentText(delta["content"]), delta.string("reasoning_content").ifBlank { delta.string("reasoning") },
        snapshot = raw.takeIf { it.containsKey("output") || it.containsKey("content") || it.containsKey("done") },
        done = raw.flag("done") || (choice?.string("finish_reason")?.isNotBlank() == true), error = error?.takeIf { it.isNotBlank() })
}

/** One citation projection for live output, restored history and comparison panes. */
fun owuCitations(raw: JsonObject): List<CitationRecord> {
    val records = (raw.array("sources") + raw.array("citations")).mapNotNull { it as? JsonObject }.flatMap { source ->
        val info = source.obj("source")
        val metadata = source.array("metadata").mapNotNull { it as? JsonObject }.ifEmpty { listOf(source) }
        metadata.mapIndexedNotNull { index, item ->
            val url = item.string("url").ifBlank { info.string("url") }.ifBlank { item.string("source").takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty() }
            val file = item.string("file_id").ifBlank { info.string("id").takeIf { source.string("type") == "file" || info.string("type") == "file" }.orEmpty() }
            CitationPolicy.create("open_web_ui", if (file.isNotBlank()) "file" else "web",
                title = item.string("name").ifBlank { info.string("name") }.ifBlank { source.string("title") }, url = url,
                fileName = item.string("file_name").takeIf(String::isNotBlank),
                location = item.string("page").ifBlank { item.string("page_number") }.takeIf(String::isNotBlank),
                providerSourceId = file.ifBlank { source.string("id").ifBlank { info.string("id") } }.takeIf(String::isNotBlank),
                excerpt = contentText(source.array("document").getOrNull(index)).takeIf(String::isNotBlank))
        }
    }
    return CitationPolicy.deduplicate(records, messageAnswer(raw))
}
