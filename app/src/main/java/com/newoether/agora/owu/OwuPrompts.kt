package com.newoether.agora.owu

import com.newoether.agora.data.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.sync.withLock

private fun promptEntry(raw: JsonObject, localId: String): SystemPromptEntry {
    val template = raw.obj("data")["agora_template"]
    val saved = template?.let { runCatching { wireJson.decodeFromJsonElement<SystemPromptEntry>(it) }.getOrNull() }
    // An edit from the OWU website must not leave an older structured system prompt active.
    return if (saved != null && saved.content == raw.string("content")) saved.copy(id = localId, title = raw.string("name"))
        else SystemPromptEntry(id = localId, title = raw.string("name"), content = raw.string("content"))
}

internal suspend fun OwuApi.prompts(): List<JsonObject> {
    val rows = linkedMapOf<String, JsonObject>()
    var page = 1
    while (true) {
        val value = json("api/v1/prompts/list?page=$page")
        val next = OwuApi.choices(value).map { it.raw }.filter { it.string("id") !in rows }
        if (next.isEmpty()) break
        next.forEach { rows[it.string("id")] = it }
        if (value is JsonArray) break
        page++
    }
    return rows.values.toList()
}

internal suspend fun OpenWebUiBridge.refreshPrompts() = promptWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    val incoming = client.prompts()
    check(client === api) { "OpenWebUI 连接已切换" }
    settings.awaitInitialLoad()
    val current = settings.systemPrompts.value
    val records = incoming.associate { raw ->
        val templateId = raw.obj("data").obj("agora_template").string("id")
        val existing = promptRecords.entries.firstOrNull { it.value.string("id") == raw.string("id") }?.key
            ?: current.firstOrNull { it.id == "owu-prompt-${raw.string("command")}" }?.id
        val localId = existing ?: templateId.takeIf { it.isNotBlank() } ?: "owu-prompt-${raw.string("id")}"
        localId to raw
    }
    val previousRemote = promptRecords.keys.toSet()
    promptRecords.clear(); promptRecords.putAll(records)
    val updated = current.filterNot { it.id in previousRemote || it.id.startsWith("owu-prompt-") || it.id.startsWith("owu-knowledge-") || it.id in records }
        .plus(records.map { (id, raw) -> promptEntry(raw, id) })
    if (updated != current) settings.replaceSystemPromptsAndAwait(updated)
    mutableLibraryError.value = null
}

internal fun OpenWebUiBridge.promptWritable(entry: SystemPromptEntry): Boolean {
    if (entry.id == "owu-follow-server") return false
    val raw = promptRecords[entry.id] ?: return true
    val user = account.value ?: return false
    return user.role == "admin" || raw.flag("write_access") || raw.string("user_id") == user.id
}

internal suspend fun OpenWebUiBridge.savePrompt(entry: SystemPromptEntry, title: String,
    system: List<PromptTemplateItem>, user: List<PromptTemplateItem>, assistant: List<PromptTemplateItem>,
    command: String? = null, tags: List<String>? = null, grants: JsonArray? = null, variables: JsonObject? = null) = promptWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    check(promptWritable(entry)) { "此提示词没有编辑权限" }
    val original = promptRecords[entry.id]
    val slash = (command ?: original?.string("command").orEmpty()).trim().removePrefix("/")
    require(slash.isNotBlank() && slash.none(Char::isWhitespace) && '/' !in slash) { "命令名不能为空或包含空格、斜杠" }
    val template = entry.copy(title = title, content = "", systemItems = system, userItems = user, assistantItems = assistant)
    // Store structure alongside the ordinary OWU prompt. The service consumes only its content.
    val content = PredefinedVariables.compile(system, runtimeValues = emptyMap(), exampleValues = emptyMap())
    val storedTemplate = template.copy(content = content)
    val body = JsonObject(buildMap {
        original?.let { putAll(it) }
        put("command", slash.j())
        put("name", title.j()); put("content", content.j())
        put("data", JsonObject(original?.obj("data").orEmpty() + ("agora_template" to wireJson.encodeToJsonElement(storedTemplate)) +
            ("agora_variables" to (variables ?: original?.obj("data")?.obj("agora_variables") ?: JsonObject(emptyMap())))))
        original?.get("meta")?.let { put("meta", it) }
        put("tags", tags?.let { JsonArray(it.map(String::j)) } ?: original?.get("tags") ?: JsonArray(emptyList()))
        put("access_grants", grants ?: original?.get("access_grants") ?: JsonArray(emptyList()))
    })
    val path = original?.let { "id/${owuResourceId(it.string("id"))}/update" } ?: "create"
    val result = client.json("api/v1/prompts/$path", body)
    check(result is JsonObject && result.string("id").isNotBlank()) { "OpenWebUI 未确认提示词保存成功" }
    check(client === api) { "OpenWebUI 连接已切换" }
    promptRecords[entry.id] = JsonObject(original.orEmpty() + result)
    settings.replaceSystemPromptsAndAwait(settings.systemPrompts.value.filterNot { it.id == entry.id } + storedTemplate)
}

internal suspend fun OpenWebUiBridge.deletePrompt(entry: SystemPromptEntry) = promptWrites.withLock {
    check(promptWritable(entry)) { "此提示词没有删除权限" }
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    promptRecords[entry.id]?.let { raw ->
        check(client.json("api/v1/prompts/id/${owuResourceId(raw.string("id"))}/delete", method = "DELETE") == JsonPrimitive(true)) { "OpenWebUI 未确认提示词删除成功" }
    }
    check(client === api) { "OpenWebUI 连接已切换" }
    promptRecords.remove(entry.id)
    settings.replaceSystemPromptsAndAwait(settings.systemPrompts.value.filterNot { it.id == entry.id })
}

internal suspend fun OpenWebUiBridge.importPrompts(value: JsonElement, confirmedCommands: MutableSet<String> = mutableSetOf()): Int = promptWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    val rows = when (value) {
        is JsonArray -> value
        is JsonObject -> (value["prompts"] as? JsonArray) ?: JsonArray(listOf(value))
        else -> error("提示词文件格式无效")
    }
    var count = 0
    for (item in rows) {
        val raw = item as? JsonObject ?: error("提示词记录格式无效（已导入 $count 条）")
        require(raw.string("command").isNotBlank() && raw.string("name").isNotBlank()) { "提示词缺少命令名或名称（已导入 $count 条）" }
        if (raw.string("command") in confirmedCommands) continue
        check(client === api) { "OpenWebUI 连接已切换" }
        try {
            val result = client.json("api/v1/prompts/create", raw)
            check(result is JsonObject && result.string("id").isNotBlank()) { "OpenWebUI 未确认导入结果" }
            check(client === api) { "OpenWebUI 连接已切换" }
            confirmedCommands += raw.string("command")
            count++
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { throw IllegalStateException("${raw.string("command")}: ${failure.message}（已导入 $count 条）", failure) }
    }
    check(client === api) { "OpenWebUI 连接已切换" }
    count
}
