package com.newoether.agora.owu

import android.util.Base64
import kotlinx.serialization.json.*
import java.net.URLEncoder

internal fun owuPathSegment(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
internal fun OwuResource.route(suffix: String = "") = "api/v1/${kind.route}/id/${owuResourceId(id)}" + if (suffix.isBlank()) "" else "/$suffix"

internal suspend fun OwuApi.resourceWithFiles(item: OwuResource): OwuResource {
    val detail = resource(item)
    if (item.kind != OwuResourceKind.SKILLS) return OwuResource(item.kind, JsonObject(item.raw + detail.raw))
    val index = json(detail.route("files")).jsonObject
    val version = index.string("version_id")
    check(version.isNotBlank() && version == detail.raw.string("version_id")) { "技能版本已变化，请重新打开" }
    var total = 0
    val files = index.array("files").map { value ->
        val row = value.jsonObject
        val bytes = bytes(queryPath(detail.route("files/content"), "path" to row.string("path"), "version_id" to version), 10 * 1024 * 1024)
        total += bytes.size; require(total <= 50 * 1024 * 1024) { "技能不能超过 50 MiB" }
        jsonObject("path" to row["path"], "content" to (if (row.string("encoding") == "base64") Base64.encodeToString(bytes, Base64.NO_WRAP) else bytes.toString(Charsets.UTF_8)).j(),
            "encoding" to (row["encoding"] ?: JsonNull))
    }
    return OwuResource(item.kind, JsonObject(item.raw + detail.raw + ("files" to JsonArray(files))))
}

internal suspend fun OwuApi.saveAdvancedResource(kind: OwuResourceKind, original: OwuResource?, form: JsonObject): OwuResource {
    require(form.string("name").isNotBlank()) { "请输入名称" }
    if (original == null) {
        owuResourceId(form.string("id"))
        if (kind != OwuResourceKind.SKILLS) require(form.string("id").matches(Regex("[a-z_][a-z0-9_]*"))) { "ID 需以小写字母或下划线开头，只能包含小写字母、数字和下划线" }
    }
    val body = JsonObject(form + if (kind == OwuResourceKind.SKILLS && original != null)
        mapOf("expected_version_id" to original.raw.string("version_id").j()) else emptyMap())
    // Code update routes deliberately exclude grants; use their dedicated access route.
    if (kind != OwuResourceKind.FUNCTIONS && original != null && form["access_grants"] != original.raw["access_grants"]) {
        val access = json(original.route("access/update"), jsonObject("access_grants" to form["access_grants"]))
        check(access is JsonObject && access.string("id") == original.id) { "OpenWebUI 未确认权限保存" }
    }
    val result = json(original?.route("update") ?: "api/v1/${kind.route}/create", body)
    check(result is JsonObject && result.string("id") == form.string("id")) { "OpenWebUI 未确认资源保存" }
    return OwuResource(kind, JsonObject(original?.raw.orEmpty() + form + result))
}

internal suspend fun OwuApi.resourceValves(item: OwuResource, user: Boolean, schema: Boolean = false): JsonElement =
    json(item.route("valves" + if (user) "/user" else "") + if (schema) "/spec" else "")

internal suspend fun OwuApi.saveResourceValves(item: OwuResource, user: Boolean, value: JsonObject): JsonObject {
    val result = json(item.route("valves" + if (user) "/user/update" else "/update"), value)
    check(result is JsonObject) { "OpenWebUI 未确认参数保存" }
    return result
}

internal suspend fun OwuApi.resourceHistory(item: OwuResource, page: Int): JsonArray = json(item.route("history") + "?page=$page").jsonArray
internal suspend fun OwuApi.resourceDiff(item: OwuResource, from: String, to: String, path: String? = null): JsonObject =
    json(queryPath(item.route("history/diff") + if (path != null) "/file" else "", "from_id" to from, "to_id" to to, "path" to path)).jsonObject
internal suspend fun OwuApi.promoteResource(item: OwuResource, version: String): OwuResource {
    val body = jsonObject("version_id" to version.j(), "expected_version_id" to item.raw["version_id"])
    val result = json(item.route("update/version"), body)
    check(result is JsonObject && result.string("id") == item.id && result.string("version_id") == version) { "OpenWebUI 未确认版本切换" }
    return OwuResource(item.kind, JsonObject(item.raw + result))
}

internal suspend fun OwuApi.loadResourceUrl(kind: OwuResourceKind, url: String): JsonElement =
    json("api/v1/${kind.route}/load/url", jsonObject("url" to url.j()))

internal suspend fun OwuApi.connectorConfig(): JsonArray = json("api/v1/configs/connectors").jsonObject.array("TOOL_SERVER_CONNECTIONS")
internal suspend fun OwuApi.saveConnectors(connections: JsonArray): JsonArray {
    val result = json("api/v1/configs/connectors", jsonObject("TOOL_SERVER_CONNECTIONS" to connections)).jsonObject
    check(result["TOOL_SERVER_CONNECTIONS"] is JsonArray) { "OpenWebUI 未确认连接保存" }
    return result.array("TOOL_SERVER_CONNECTIONS")
}
internal suspend fun OwuApi.mcpAppRpc(embed: JsonObject, method: String, params: JsonObject): JsonElement =
    json("api/v1/tools/id/${owuPathSegment("server:mcp:" + embed.string("server_id"))}/mcp/app/rpc",
        jsonObject("tool_name" to embed["tool_name"], "binding" to embed["binding"], "method" to method.j(), "params" to params))
