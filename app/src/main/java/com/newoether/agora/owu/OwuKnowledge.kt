package com.newoether.agora.owu

import kotlinx.serialization.json.*

internal fun OwuChoice.knowledgeWritable(account: OwuAccount?): Boolean = account != null &&
    (account.role == "admin" || raw.flag("write_access") || raw.string("user_id") == account.id)

internal suspend fun OwuApi.knowledgeDetail(id: String): OwuChoice {
    val raw = json("api/v1/knowledge/${owuResourceId(id)}").jsonObject
    return OwuChoice(raw.string("id"), raw.string("name"), raw)
}

internal suspend fun OwuApi.saveKnowledge(original: OwuChoice?, name: String, description: String): OwuChoice {
    require(name.isNotBlank())
    val form = JsonObject(buildMap {
        put("name", name.trim().j()); put("description", description.j())
        original?.raw?.get("access_grants")?.let { put("access_grants", it) }
        original?.raw?.get("meta")?.let { put("meta", it) }
        original?.raw?.get("data")?.let { put("data", it) }
    })
    val route = original?.let { "${owuResourceId(it.id)}/update" } ?: "create"
    val raw = json("api/v1/knowledge/$route", form).jsonObject
    check(raw.string("id").isNotBlank()) { "OpenWebUI 未确认保存结果" }
    return OwuChoice(raw.string("id"), raw.string("name"), raw)
}

internal suspend fun OwuApi.deleteKnowledge(id: String) {
    check(json("api/v1/knowledge/${owuResourceId(id)}/delete", method = "DELETE") == JsonPrimitive(true)) {
        "OpenWebUI 未确认删除结果"
    }
}

internal suspend fun OwuApi.changeKnowledgeFile(id: String, fileId: String, add: Boolean): OwuChoice {
    val result = json("api/v1/knowledge/${owuResourceId(id)}/file/${if (add) "add" else "remove"}",
        jsonObject("file_id" to owuResourceId(fileId).j()))
    check(result is JsonObject && result.string("id") == id) { "OpenWebUI 未确认文件操作结果" }
    return knowledgeDetail(id)
}

internal suspend fun OwuApi.knowledgeFiles(id: String, directory: String?, query: String, page: Int): JsonObject =
    json(queryPath("api/v1/knowledge/${owuResourceId(id)}/files", "directory_id" to directory.orEmpty(), "query" to query, "page" to page.toString())).jsonObject

internal suspend fun OwuApi.knowledgeDirectory(id: String, directory: String?, name: String, parent: String?): JsonObject {
    require(name.isNotBlank()) { "请输入目录名称" }
    val path = directory?.let { "dirs/${owuResourceId(it)}/update" } ?: "dirs/create"
    val result = json("api/v1/knowledge/${owuResourceId(id)}/$path", jsonObject("name" to name.trim().j(), "parent_id" to (parent?.j() ?: JsonNull))).jsonObject
    check(result.string("id").isNotBlank()) { "OpenWebUI 未确认目录保存结果" }
    return result
}

internal suspend fun OwuApi.deleteKnowledgeDirectory(id: String, directory: String) {
    check(json("api/v1/knowledge/${owuResourceId(id)}/dirs/${owuResourceId(directory)}/delete?move_files=true", method = "DELETE").jsonObject.flag("status")) { "OpenWebUI 未确认目录删除结果" }
}

internal suspend fun OwuApi.addKnowledgeFiles(id: String, files: List<String>, directory: String?): JsonObject {
    val result = json("api/v1/knowledge/${owuResourceId(id)}/files/batch/add", JsonArray(files.map {
        jsonObject("file_id" to owuResourceId(it).j(), "directory_id" to (directory?.j() ?: JsonNull))
    }))
    check(result is JsonObject && result.string("id") == id) { "OpenWebUI 未确认批量添加结果" }
    return result
}

internal suspend fun OwuApi.moveKnowledgeFile(id: String, file: String, directory: String?) {
    check(json("api/v1/knowledge/${owuResourceId(id)}/file/move", jsonObject("file_id" to owuResourceId(file).j(), "directory_id" to (directory?.j() ?: JsonNull))).jsonObject.flag("status")) { "OpenWebUI 未确认移动结果" }
}

internal suspend fun OwuApi.reindexKnowledgeFile(id: String, file: String) {
    val result = json("api/v1/knowledge/${owuResourceId(id)}/file/update", jsonObject("file_id" to owuResourceId(file).j()))
    check(result is JsonObject && result.string("id") == id) { "OpenWebUI 未确认索引结果" }
}
