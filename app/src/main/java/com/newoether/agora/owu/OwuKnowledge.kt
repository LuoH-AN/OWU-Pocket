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
    json("api/v1/knowledge/${owuResourceId(id)}/file/${if (add) "add" else "remove"}",
        jsonObject("file_id" to fileId.j()))
    return knowledgeDetail(id)
}
