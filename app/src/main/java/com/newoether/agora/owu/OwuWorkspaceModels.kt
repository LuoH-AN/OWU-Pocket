package com.newoether.agora.owu

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

internal fun OwuApi.queryPath(route: String, vararg values: Pair<String, String?>): String =
    endpoint.url(route).toHttpUrl().newBuilder().apply {
        values.forEach { (key, value) -> value?.let { addQueryParameter(key, it) } }
    }.build().toString().removePrefix(endpoint.root + "/")

internal suspend fun OwuApi.workspaceModels(): List<OwuChoice> {
    val rows = linkedMapOf<String, OwuChoice>()
    var page = 1
    while (true) {
        val value = json("api/v1/models/list?page=${page++}")
        val next = OwuApi.choices(value).filter { it.id !in rows }
        if (next.isEmpty()) break
        next.forEach { rows[it.id] = it }
        if (value is JsonArray) break
    }
    return rows.values.toList()
}

internal fun OwuChoice.modelWritable(account: OwuAccount?) = account != null &&
    (account.role == "admin" || raw.flag("write_access") || raw.string("user_id") == account.id)

internal suspend fun OwuApi.workspaceModel(id: String): OwuChoice {
    val raw = json(queryPath("api/v1/models/model", "id" to id)).jsonObject
    check(raw.string("id") == id) { "OpenWebUI 未返回模型记录" }
    return OwuChoice(id, raw.string("name"), raw)
}

internal suspend fun OwuApi.saveWorkspaceModel(original: OwuChoice?, form: JsonObject): OwuChoice {
    val id = form.string("id")
    require(id.isNotBlank() && id.length <= 256 && id.none(Char::isWhitespace) && !id.startsWith("agent:")) { "模型 ID 不能包含空格或使用 agent: 前缀" }
    require(form.string("name").isNotBlank()) { "请输入模型名称" }
    val raw = json("api/v1/models/${if (original == null) "create" else "model/update"}", form).jsonObject
    check(raw.string("id") == id) { "OpenWebUI 未确认模型保存结果" }
    return OwuChoice(id, raw.string("name"), JsonObject(original?.raw.orEmpty() + raw))
}

internal suspend fun OwuApi.deleteWorkspaceModel(id: String) {
    check(json("api/v1/models/model/delete", jsonObject("id" to id.j())) == JsonPrimitive(true)) { "OpenWebUI 未确认模型删除结果" }
}
