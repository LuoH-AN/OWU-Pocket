package com.newoether.agora.owu

import kotlinx.serialization.json.*

internal fun OpenWebUiBridge.mcpApps(local: String, message: String): List<JsonObject> {
    val chat = messageSync.snapshots.value[local] ?: remoteChats[local] ?: return emptyList()
    val raw = chat.messages[remoteMessage(local, message)] ?: return emptyList()
    val found = mutableListOf<JsonObject>()
    fun visit(value: JsonElement, depth: Int) {
        if (depth > 12) return
        when (value) {
            is JsonObject -> if (value.string("type") == "mcp_app") {
                if (value.string("server_id").isNotBlank() && value.string("binding").matches(Regex("[a-f0-9]{64}"))) found += value
            } else value.values.forEach { visit(it, depth + 1) }
            is JsonArray -> value.forEach { visit(it, depth + 1) }
            else -> Unit
        }
    }
    visit(raw, 0)
    return found.distinctBy { it.string("binding") + it.obj("arguments").toString() + it.obj("result").toString() }
}
