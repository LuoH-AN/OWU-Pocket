package com.newoether.agora.owu

import okio.buffer
import okio.source
import java.io.File
import java.io.FilterOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class OwuUsageDetail(val chatId: String, val title: String, val messageId: String, val timestamp: Long,
    val model: String, val text: String, val calls: List<String>)
@Serializable
data class OwuUsageDetailResult(val rows: List<OwuUsageDetail>, val total: Int)

/** The personal API exposes aggregates, not an event ledger. Drill into exported source history. */
suspend fun OwuApi.usageDetails(cache: File, key: String, tool: Boolean, start: Long, end: Long,
    userId: String): OwuUsageDetailResult = withContext(Dispatchers.IO) {
    val spool = File.createTempFile("owu-usage-", ".ndjson", cache)
    try {
        spool.outputStream().use { destination ->
            val limited = object : FilterOutputStream(destination) {
                var bytes = 0L
                override fun write(data: ByteArray, offset: Int, length: Int) {
                    bytes += length
                    require(bytes <= 256L * 1024 * 1024) { "聊天历史超过 256 MiB，请使用全量导出查看明细" }
                    out.write(data, offset, length)
                }
                override fun write(value: Int) { bytes++; require(bytes <= 256L * 1024 * 1024); out.write(value) }
            }
            exportChats(limited)
        }
        val rows = mutableListOf<OwuUsageDetail>()
        var total = 0
        spool.source().buffer().use { source -> while (!source.exhausted()) {
            val line = source.readUtf8LineStrict(limit = 16L * 1024 * 1024)
            if (line.isBlank()) continue
            require(line.length <= 16 * 1024 * 1024) { "单会话过大，请使用全量导出查看明细" }
            val chat = OwuChat.parse(wireJson.parseToJsonElement(line).jsonObject)
            chat.messages.values.forEach messageLoop@ { message ->
                val author = message.string("user_id").ifBlank { message.obj("user").string("id") }
                val timestamp = (message["timestamp"] as? JsonPrimitive)?.doubleOrNull?.toLong()
                    ?: (message["created_at"] as? JsonPrimitive)?.longOrNull ?: return@messageLoop
                val seconds = if (timestamp > 100000000000L) timestamp / 1000 else timestamp
                if (seconds !in start..end || author.isNotBlank() && author != userId) return@messageLoop
                val model = message.string("model").ifBlank { message.string("selectedModelId") }
                val names = owuToolNames(message["output"]) + owuToolNames(message["tool_calls"]) + owuToolNames(message["tools"]) + owuToolNames(message["meta"])
                if (if (tool) key !in names else model != key) return@messageLoop
                total++
                if (rows.size < 2000) rows += OwuUsageDetail(chat.id, chat.title, message.string("id"), seconds, model,
                    messageAnswer(message).take(4000), names)
            }
        } }
        OwuUsageDetailResult(rows.sortedByDescending { it.timestamp }, total)
    } finally { spool.delete() }
}

private fun owuToolNames(value: JsonElement?): List<String> = buildList {
    fun visit(node: JsonElement?, depth: Int) {
        if (depth > 64) return
        when (node) {
            is JsonArray -> node.forEach { visit(it, depth + 1) }
            is JsonObject -> {
                val type = node.string("type")
                if ("tool" in type || type in setOf("function_call", "function_call_output")) {
                    node.string("name").ifBlank { node.string("tool_name") }.trim().takeIf { it.isNotEmpty() && it.length <= 128 }?.let(::add)
                    node.obj("function").string("name").trim().takeIf { it.isNotEmpty() && it.length <= 128 }?.let(::add)
                }
                listOf("tool_calls", "tools", "output", "meta").forEach { visit(node[it], depth + 1) }
            }
            else -> Unit
        }
    }
    visit(value, 0)
}
