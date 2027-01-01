package com.newoether.agora.owu

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.URLDecoder

@Serializable
data class OwuExecutionSettings(val machineId: String = "", val directory: String = "", val toolIds: List<String>? = null) {
    fun patch(): JsonObject = JsonObject(buildMap {
        put("machine_id", machineId.j())
        put("working_directory", (directory.takeIf { machineId.isNotBlank() } ?: "").j())
        toolIds?.let { put("tool_ids", JsonArray(it.map(String::j))) }
    })

    companion object {
        fun fromChat(stored: JsonObject, defaults: JsonObject) = OwuExecutionSettings(
            stored.string("machine_id"), stored.string("working_directory"),
            ((stored["tool_ids"] as? JsonArray) ?: defaults.array("tool_ids")).map { it.jsonPrimitive.content },
        )
    }
}

/** OWU's model response includes ordinary models and only the selected machine's agents. */
internal fun OwuChoice.availableForMachine(machine: String): Boolean {
    val agent = raw.obj("agent")
    if (!id.startsWith("agent:") && agent.isEmpty()) return true
    val owner = agent.string("machine_id").ifBlank {
        runCatching { URLDecoder.decode(id.split(':').getOrNull(1).orEmpty(), "UTF-8") }.getOrDefault("")
    }
    return machine.isNotBlank() && owner == machine
}
