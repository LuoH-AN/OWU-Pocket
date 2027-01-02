package com.newoether.agora.owu

import kotlinx.serialization.json.*

data class OwuMemory(val id: String, val content: String, val type: String, val path: String, val folderId: String?) {
    companion object {
        fun parse(raw: JsonObject) = OwuMemory(raw.string("id"), raw.string("content"), raw.string("type").ifBlank { "context" },
            raw.string("path"), raw.string("folder_id").takeIf(String::isNotBlank))
    }
}

/** Search/path routes have no folder parameter in 0.14.3; scope folder browsing to its verified list. */
internal suspend fun OwuApi.searchMemories(query: String, path: String?, folder: String?, semantic: Boolean,
    scoped: List<OwuMemory>): List<OwuMemory> {
    if (semantic) {
        val result = json("api/v1/memories/query", jsonObject("content" to query.j(), "k" to JsonPrimitive(50), "folder_id" to (folder?.j() ?: JsonNull))).jsonObject
        val ids = (result.array("ids").firstOrNull() as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        return ids.mapNotNull { id -> scoped.firstOrNull { it.id == id } }.filter { path == null || it.path == path || it.path.startsWith("$path/") }
    }
    if (folder != null) return scoped.filter { (path == null || it.path == path || it.path.startsWith("$path/")) && (it.content.contains(query, true) || it.path.contains(query, true)) }
    val value = if (path != null && query.isBlank()) json("api/v1/memories/path", jsonObject("path" to path.j(), "include_children" to JsonPrimitive(true), "limit" to JsonPrimitive(500))).jsonObject.array("memories")
        else json("api/v1/memories/search", jsonObject("query" to query.j(), "path" to (path?.j() ?: JsonNull), "limit" to JsonPrimitive(500)))
    return OwuApi.choices(value).map { OwuMemory.parse(it.raw) }.filter { it.folderId == null }
}

internal suspend fun OwuApi.memoryPaths(): List<String> = json("api/v1/memories/paths", jsonObject("limit" to JsonPrimitive(500))).jsonObject.array("paths")
    .mapNotNull { (it as? JsonObject)?.string("path")?.takeIf(String::isNotBlank) }.distinct().sorted()
