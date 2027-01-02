package com.newoether.agora.owu

import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** Import forms keep the remote graph and all unknown metadata; Room remains a projection. */
data class OwuImportPreview(val title: String, val form: JsonObject?, val messages: Int = 0,
    val branches: Int = 0, val references: Int = 0, val error: String? = null)

suspend fun previewOwuChats(input: InputStream): List<OwuImportPreview> = withContext(Dispatchers.IO) {
    val bytes = input.use { stream ->
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = stream.read(buffer)
            if (size < 0) break
            require(result.size() + size <= 12 * 1024 * 1024) { "导入文件超过 12 MiB，请拆分后导入" }
            result.write(buffer, 0, size)
        }
        result.toByteArray()
    }
    val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
    require(text.isNotEmpty()) { "导入文件为空" }
    val whole = runCatching { wireJson.parseToJsonElement(text) }.getOrNull()
    val records: List<Pair<String, JsonElement?>> = when (whole) {
        is JsonArray -> whole.mapIndexed { i, value -> "${i + 1}" to value }
        is JsonObject -> if (whole["chats"] is JsonArray) whole.array("chats").mapIndexed { i, v -> "${i + 1}" to v } else listOf("1" to whole)
        else -> text.lineSequence().filter(String::isNotBlank).mapIndexed { i, line -> "${i + 1}" to runCatching { wireJson.parseToJsonElement(line) }.getOrNull() }.toList()
    }
    require(records.size <= 2000) { "一次最多预览 2000 个会话，请拆分后导入" }
    records.map { (position, value) ->
        try { previewOwuChat(value as? JsonObject ?: error("第 $position 项不是有效 JSON 会话")) }
        catch (failure: Exception) { OwuImportPreview((value as? JsonObject)?.string("title").orEmpty().ifBlank { "#$position" }, null, error = failure.message) }
    }
}

private fun previewOwuChat(record: JsonObject): OwuImportPreview {
    var body = (record["chat"] as? JsonObject) ?: record
    val history = body["history"] as? JsonObject
    val graph = if (history?.get("messages") is JsonObject) history.obj("messages") else {
        val rows = body["messages"] as? JsonArray ?: error("缺少 OpenWebUI history.messages 或 messages")
        val messages = linkedMapOf<String, JsonElement>()
        var parent: String? = null
        rows.forEach { value ->
            val message = value as? JsonObject ?: error("消息不是 JSON 对象")
            val id = message.string("id").ifBlank { UUID.randomUUID().toString() }
            require(id !in messages) { "重复的消息 ID：$id" }
            messages[id] = JsonObject(message + mapOf("id" to id.j(), "parentId" to (parent?.j() ?: JsonNull), "childrenIds" to JsonArray(emptyList())))
            parent?.let { previous -> messages[previous] = JsonObject(messages.getValue(previous).jsonObject + ("childrenIds" to JsonArray(listOf(id.j())))) }
            parent = id
        }
        body = JsonObject(body + ("history" to jsonObject("messages" to JsonObject(messages), "currentId" to (parent?.j() ?: JsonNull))))
        JsonObject(messages)
    }
    require(graph.size <= 20000) { "单会话消息过多，请拆分后导入" }
    val messages = graph.mapValues { (id, value) ->
        val message = value as? JsonObject ?: error("消息 $id 不是 JSON 对象")
        require(message.string("id").ifBlank { id } == id) { "消息 ID 与图索引不一致：$id" }
        require(message.string("role") in listOf("system", "user", "assistant", "tool", "function")) { "无法识别消息角色：$id" }
        message
    }
    messages.forEach { (id, message) ->
        val parent = message.string("parentId")
        require(parent.isEmpty() || parent in messages) { "消息 $id 的父消息缺失：$parent" }
        message.array("childrenIds").forEach { child ->
            val childId = child.jsonPrimitive.content
            require(childId in messages && messages.getValue(childId).string("parentId") == id) { "消息 $id 的子分支不完整：$childId" }
        }
    }
    val visited = mutableSetOf<String>()
    messages.keys.forEach { start ->
        val path = mutableSetOf<String>()
        var cursor = start
        while (cursor.isNotEmpty() && cursor !in visited) {
            require(path.add(cursor)) { "消息分支包含循环：$cursor" }
            cursor = messages.getValue(cursor).string("parentId")
        }
        visited.addAll(path)
    }
    val current = body.obj("history").string("currentId").ifBlank { record.string("current_message_id") }
    require(current.isEmpty() || current in messages) { "当前分支消息缺失：$current" }
    val title = record.string("title").ifBlank { body.string("title") }.ifBlank { "New Chat" }
    val normalizedGraph = JsonObject(messages.mapValues { (id, message) -> JsonObject(message + ("id" to id.j())) })
    val normalizedHistory = JsonObject(body.obj("history") + ("messages" to normalizedGraph))
    body = JsonObject(body + mapOf("title" to title.j(), "history" to normalizedHistory))
    if (history?.get("messages") !is JsonObject && body["messages"] is JsonArray)
        body = JsonObject(body + ("messages" to JsonArray(normalizedGraph.values.toList())))
    val fields = setOf("meta", "pinned", "archived", "created_at", "updated_at", "variables", "folder_id", "task_id", "current_message_id")
    val form = JsonObject(record.filterKeys { it in fields } + ("chat" to body))
    val branches = messages.values.groupingBy { it.string("parentId") }.eachCount().values.sumOf { (it - 1).coerceAtLeast(0) }
    val references = owuReferenceMetadata(body).size
    return OwuImportPreview(title, form, messages.size, branches, references)
}

suspend fun OwuApi.importChat(form: JsonObject): OwuChat {
    val response = json("api/v1/chats/import", jsonObject("chats" to JsonArray(listOf(form)))) as? JsonArray
        ?: error("OpenWebUI 未返回导入结果")
    require(response.size == 1) { "OpenWebUI 未确认导入会话" }
    return OwuChat.parse(response.single().jsonObject).also { require(it.id.isNotBlank()) { "OpenWebUI 未返回会话 ID" } }
}

/** Files and citations are reference metadata, never silently replaced by local attachment IDs. */
fun owuReferenceMetadata(value: JsonElement): Map<String, JsonElement> {
    val result = linkedMapOf<String, JsonElement>()
    fun visit(node: JsonElement, path: String, depth: Int) {
        if (depth > 64) return
        when (node) {
            is JsonObject -> node.forEach { (key, child) ->
                val next = "$path/$key"
                if (key in setOf("files", "sources", "citations", "source", "file", "attachments") && child != JsonNull && child.toString() !in listOf("[]", "{}")) result[next] = child
                else visit(child, next, depth + 1)
            }
            is JsonArray -> node.forEachIndexed { index, child -> visit(child, "$path/$index", depth + 1) }
            else -> Unit
        }
    }
    visit(value, "", 0)
    return result
}

fun owuChatMarkdown(chat: OwuChat, endpoint: OwuEndpoint): String = buildString {
    appendLine("# ${chat.title}")
    appendLine()
    appendLine("Chat ID: ${chat.id}")
    appendLine("Current message: ${chat.currentId.orEmpty()}")
    appendLine("Models: ${chat.raw.obj("chat").array("models").joinToString { it.jsonPrimitive.content }}")
    appendLine()
    fun appendMessage(message: JsonObject) {
        appendLine("## ${message.string("role")} · ${message.string("selectedModelId").ifBlank { message.string("model") }}")
        appendLine()
        appendLine("ID: ${message.string("id")} · Parent: ${message.string("parentId")}")
        appendLine()
        appendLine(messageAnswer(message))
        messageThought(message).takeIf(String::isNotBlank)?.let { appendLine(); appendLine("### Reasoning"); appendLine(it) }
        if (message["error"] != null) { appendLine(); appendLine("Error: ${message["error"]}") }
        owuReferenceMetadata(message).forEach { (path, value) -> appendLine(); appendLine("### $path"); appendLine("```json"); appendLine(value.toString()); appendLine("```") }
        message.array("output").filter { (it as? JsonObject)?.string("type") !in listOf("message", "reasoning") }.takeIf { it.isNotEmpty() }?.let {
            appendLine(); appendLine("### Tool / structured output"); appendLine("```json"); appendLine(JsonArray(it).toString()); appendLine("```")
        }
        appendLine()
    }
    val branch = chat.branch()
    branch.forEach(::appendMessage)
    val active = branch.map { it.string("id") }.toSet()
    val other = chat.messages.filterKeys { it !in active }
    if (other.isNotEmpty()) { appendLine("# Other history branches"); appendLine(); other.values.forEach(::appendMessage) }
    val files = chat.raw.obj("chat")["files"]
    if (files != null && files != JsonArray(emptyList())) { appendLine("# Chat attachments"); appendLine("```json"); appendLine(files.toString()); appendLine("```") }
    val references = owuReferenceMetadata(chat.raw)
    val ids = linkedSetOf<String>()
    fun fileIds(value: JsonElement) {
        when (value) {
            is JsonObject -> {
                value.string("file_id").takeIf(String::isNotBlank)?.let(ids::add)
                if (value.string("type") == "file" || value["filename"] != null) value.string("id").takeIf(String::isNotBlank)?.let(ids::add)
                value.values.forEach(::fileIds)
            }
            is JsonArray -> value.forEach(::fileIds)
            else -> Unit
        }
    }
    references.values.forEach(::fileIds)
    if (ids.isNotEmpty()) { appendLine("# Attachment links"); ids.forEach { appendLine("- ${endpoint.url("api/v1/files/$it/content")}") } }
    appendLine()
    appendLine("Attachments remain server references and may require authentication. JSON retains the complete source graph and metadata.")
}

suspend fun OwuApi.exportStats(output: OutputStream) = download("api/v1/chats/stats/export?stream=true", output)
