package com.newoether.agora.owu

import android.net.Uri
import com.newoether.agora.data.*
import com.newoether.agora.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File

/** Existing Memory, Skills and Prompt screens receive OWU records rather than a second UI. */
private val mirrored = java.util.concurrent.ConcurrentHashMap<String, String>()
internal suspend fun syncLibraries(client: OwuApi, settings: SettingsRepository, memory: MemoryManager, skills: SkillManager, context: android.content.Context, names: Map<String, String>) {
    val memories = runCatching { client.json("api/v1/memories/") as? JsonArray }.getOrNull().orEmpty().mapNotNull { it as? JsonObject }
    memories.forEach { remote ->
        val name = names["memory:${remote.string("id")}"] ?: "owu-${remote.string("id")}"
        if (name == "__deleted__") { client.json("api/v1/memories/${remote.string("id")}", method = "DELETE"); return@forEach }
        val content = remote.string("content")
        val local = runCatching { memory.readFile(name) }.getOrNull()
        val previous = mirrored[client.endpoint.root + name]
        when {
            local == null -> memory.createFile(name, content, remote.string("path").ifBlank { "Open Web UI" })
            previous != null && local != previous && content == previous -> client.json("api/v1/memories/${remote.string("id")}/update", jsonObject("content" to local.j()))
            local != content && (previous == null || local == previous) -> memory.editFile(name, content = content)
        }
        mirrored[client.endpoint.root + name] = if (local != null && previous != null && local != previous && content == previous) local else content
    }
    val remoteSkills = runCatching { client.json("api/v1/skills/") as? JsonArray }.getOrNull().orEmpty().mapNotNull { it as? JsonObject }
    remoteSkills.forEach { remote ->
        val name = names["skill:${remote.string("id")}"] ?: "owu-${remote.string("id")}"
        if (name == "__deleted__") { client.json("api/v1/skills/id/${remote.string("id")}/delete", method = "DELETE"); return@forEach }
        val full = if (remote["content"] !is JsonPrimitive) runCatching { client.json("api/v1/skills/id/${remote.string("id")}").jsonObject }.getOrDefault(remote) else remote
        val content = full.string("content")
        val local = runCatching { skills.readFile(name) }.getOrNull()
        val previous = mirrored[client.endpoint.root + name]
        when {
            local == null -> skills.createFile(name, content, remote.string("name"))
            previous != null && local != previous && content == previous -> client.json("api/v1/skills/id/${remote.string("id")}/update", JsonObject(full + ("content" to local.j())))
            local != content && (previous == null || local == previous) -> skills.editFile(name, content = content)
        }
        mirrored[client.endpoint.root + name] = if (local != null && previous != null && local != previous && content == previous) local else content
    }
    val prompts = runCatching { client.json("api/v1/prompts/") as? JsonArray }.getOrNull().orEmpty().mapNotNull { it as? JsonObject }
    val current = settings.systemPrompts.value.toMutableList()
    var changed = false
    for (prompt in prompts) {
        val id = "owu-prompt-${prompt.string("command")}"; val content = prompt.string("content")
        val index = current.indexOfFirst { it.id == id }
        val local = current.getOrNull(index)
        val localContent = local?.content?.takeIf(String::isNotBlank) ?: local?.systemItems?.joinToString("\n") { it.value }
        val key = client.endpoint.root + id; val previous = mirrored[key]
        if (local != null && previous != null && localContent != previous && content == previous) {
            client.json("api/v1/prompts/id/${prompt.string("id")}/update", JsonObject(prompt + mapOf("name" to local.title.j(), "content" to localContent.orEmpty().j())))
            mirrored[key] = localContent.orEmpty()
        } else if (local == null || (localContent != content && (previous == null || localContent == previous))) {
            val incoming = SystemPromptEntry(id = id, title = prompt.string("name"), content = content)
            if (index < 0) current += incoming else current[index] = incoming
            changed = true; mirrored[key] = content
        } else mirrored[key] = content
    }
    val knowledge = mutableListOf<OwuChoice>()
    for (page in 1..20) { val rows = runCatching { client.knowledge(page) }.getOrDefault(emptyList()); if (rows.isEmpty()) break; knowledge += rows }
    knowledge.distinctBy { it.id }.forEach { item ->
        val id = "owu-knowledge-${item.id}"
        if (current.none { it.id == id }) {
            current += SystemPromptEntry(id = id, title = "知识库 · ${item.name}", content = item.raw.string("description"))
            changed = true
        }
    }
    if (changed) SettingsManager(context).saveSystemPrompts(current)
}

internal suspend fun OpenWebUiBridge.uploadImage(client: OwuApi, path: String): JsonObject? = withContext(Dispatchers.IO) {
    val uri = Uri.parse(path)
    val file = if (uri.scheme == "file") File(uri.path.orEmpty()) else File(path)
    if (!file.isFile) return@withContext null
    require(file.length() <= 32 * 1024 * 1024) { "OWU 单个附件最大 32 MiB" }
    val mime = when (file.extension.lowercase()) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
    val uploaded = client.upload(file.name, mime, file.readBytes())
    JsonObject(uploaded + mapOf("type" to "image".j(), "name" to file.name.j(), "file" to uploaded,
        "url" to client.endpoint.url("api/v1/files/${uploaded.string("id")}/content").j()))
}
