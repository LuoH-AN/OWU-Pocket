package com.newoether.agora.owu

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.URLDecoder

@Serializable
data class OwuExecutionSettings(val machineId: String = "", val directory: String = "", val toolIds: List<String>? = null, val knowledgeIds: List<String>? = null, val filterIds: List<String>? = null, val skillIds: List<String>? = null) {
    fun patch(existingFiles: JsonArray = JsonArray(emptyList())): JsonObject = JsonObject(buildMap {
        put("machine_id", machineId.j())
        put("working_directory", (directory.takeIf { machineId.isNotBlank() } ?: "").j())
        toolIds?.let { put("tool_ids", JsonArray(it.map(String::j))) }
        filterIds?.let { put("filter_ids", JsonArray(it.map(String::j))) }
        skillIds?.let { put("skill_ids", JsonArray(it.map(String::j))) }
        knowledgeIds?.let { selected ->
            val files = existingFiles.filterNot { (it as? JsonObject)?.string("type") == "collection" }
            val collections = existingFiles.mapNotNull { it as? JsonObject }.filter { it.string("type") == "collection" }.associateBy { it.string("id") }
            put("files", JsonArray(files + selected.distinct().map { id -> collections[id] ?: jsonObject("type" to "collection".j(), "id" to id.j()) }))
        }
    })

    companion object {
        fun fromChat(stored: JsonObject, defaults: JsonObject) = OwuExecutionSettings(
            stored.string("machine_id"), stored.string("working_directory"),
            ((stored["tool_ids"] as? JsonArray) ?: defaults.array("tool_ids")).map { it.jsonPrimitive.content },
            stored.array("files").mapNotNull { (it as? JsonObject)?.takeIf { file -> file.string("type") == "collection" }?.string("id") }.takeIf { stored["files"] is JsonArray },
            ((stored["filter_ids"] as? JsonArray) ?: (defaults["filter_ids"] as? JsonArray))?.map { it.jsonPrimitive.content },
            ((stored["skill_ids"] as? JsonArray) ?: (defaults["skill_ids"] as? JsonArray))?.map { it.jsonPrimitive.content },
        )
    }
}

/** OWU's model response includes ordinary models and only the selected machine's agents. */
internal fun OwuChoice.availableForMachine(machine: String): Boolean {
    val agent = raw.obj("agent")
    val metadata = listOf(agent, raw, raw.obj("info").obj("meta"), raw.obj("meta"))
    val explicitOwner = metadata.firstNotNullOfOrNull { item ->
        item.string("machine_id").ifBlank { item.string("terminal_id") }.takeIf(String::isNotBlank)
    }.orEmpty()
    val attached = id.startsWith("agent:") || agent.isNotEmpty() || explicitOwner.isNotBlank() ||
        raw.string("owned_by") in setOf("machine", "terminal")
    if (!attached) return true
    val owner = explicitOwner.ifBlank {
        if (id.startsWith("agent:")) runCatching { URLDecoder.decode(id.split(':').getOrNull(1).orEmpty(), "UTF-8") }.getOrDefault("") else ""
    }
    return machine.isNotBlank() && owner == machine
}

/** Agent source comes from explicit OWU metadata, never guessed from an ordinary model ID. */
internal fun OwuChoice.displayName(): String {
    val provider = raw.obj("agent").string("provider")
    if (provider.isBlank()) return name
    val source = when (provider.lowercase()) {
        "codex" -> "Codex"
        "telegram" -> "Telegram"
        "claude-code" -> "Claude Code"
        else -> provider
    }
    return if (name.contains(source, ignoreCase = true)) name else "$name · $source"
}
