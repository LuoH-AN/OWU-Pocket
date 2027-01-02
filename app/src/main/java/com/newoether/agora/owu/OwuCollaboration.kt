package com.newoether.agora.owu

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

internal enum class OwuWorkspaceKind(val route: String, val label: String) {
    CHANNELS("channels", "频道"), TEAMS("teams", "团队"), NOTES("notes", "笔记"),
    CANVASES("canvases", "画布"), ARTIFACTS("artifacts", "Artifact"), APPS("apps", "应用")
}

internal fun JsonElement.workspaceRows(): List<JsonObject> = when (this) {
    is JsonArray -> mapNotNull { it as? JsonObject }
    is JsonObject -> listOf("items", "users").firstNotNullOfOrNull { this[it] as? JsonArray }?.mapNotNull { it as? JsonObject }.orEmpty()
    else -> emptyList()
}
internal fun JsonObject.workspaceTitle(): String = string("title").ifBlank { string("name") }.ifBlank {
    array("users").mapNotNull { (it as? JsonObject)?.string("name")?.takeIf(String::isNotBlank) }.joinToString("、")
}.ifBlank { string("id") }
internal fun JsonObject.number(key: String, fallback: Double = 0.0): Double = (get(key) as? JsonPrimitive)?.doubleOrNull ?: fallback

/** All callbacks, pickers and edits keep their original account and resource. */
internal class OwuCollaboration(val bridge: OpenWebUiBridge, val api: OwuApi) {
    val socket get() = bridge.socket
    fun current() { check(bridge.api === api) { "OpenWebUI 连接已切换，请重新打开工作区" } }
    fun route(kind: OwuWorkspaceKind, id: String? = null, suffix: String = ""): String =
        "api/v1/${kind.route}" + (id?.let { "/" + (if (kind == OwuWorkspaceKind.TEAMS) "id/" else "") + owuSegment(it) } ?: "") + suffix
    suspend fun request(path: String, body: JsonElement? = null, method: String = if (body == null) "GET" else "POST"): JsonElement {
        current(); val value = try { api.json(path, body, method) } catch (failure: java.io.IOException) {
            if (method != "GET" && failure !is OwuHttpException) throw java.io.IOException("操作结果尚未确认，请刷新查看后再重试", failure)
            throw failure
        }; current()
        if (method != "GET") check(value != JsonNull && value != JsonPrimitive(false)) { "服务端未确认操作，请重新读取结果" }
        return value
    }
    suspend fun list(kind: OwuWorkspaceKind, query: String, page: Int, view: String = ""): JsonElement {
        val path = when (kind) {
            OwuWorkspaceKind.CHANNELS -> route(kind) + "/"
            OwuWorkspaceKind.TEAMS -> route(kind) + if (view == "joinable") "/joinable" else "/?archived=${view == "archived"}"
            OwuWorkspaceKind.APPS -> route(kind)
            else -> api.query(route(kind) + "/search", "query" to query, "page" to "$page", "permission" to "read")
        }
        return request(path)
    }
    suspend fun detail(kind: OwuWorkspaceKind, id: String): JsonObject = request(route(kind, id)).jsonObject
    suspend fun update(kind: OwuWorkspaceKind, id: String, body: JsonObject): JsonObject =
        request(route(kind, id, if (kind == OwuWorkspaceKind.APPS) "" else "/update"), body,
            if (kind == OwuWorkspaceKind.APPS) "PATCH" else "POST").jsonObject
    suspend fun create(kind: OwuWorkspaceKind, body: JsonObject): JsonObject = request(route(kind) +
        (if (kind == OwuWorkspaceKind.APPS) "" else "/create"), body).jsonObject
    suspend fun delete(kind: OwuWorkspaceKind, id: String) {
        request(route(kind, id, if (kind == OwuWorkspaceKind.APPS) "" else "/delete"), method = "DELETE")
    }
    suspend fun grants(kind: OwuWorkspaceKind, id: String, grants: JsonArray) {
        if (kind == OwuWorkspaceKind.APPS) update(kind, id, jsonObject("access_grants" to grants))
        else request(route(kind, id, "/access/update"), jsonObject("access_grants" to grants))
    }
    suspend fun messages(channel: String, thread: String?, skip: Int, pinned: Boolean = false): List<JsonObject> {
        val suffix = if (pinned) "/messages/pinned?page=${skip / 20 + 1}" else
            "/messages" + (thread?.let { "/${owuSegment(it)}/thread" } ?: "") + "?skip=$skip&limit=50"
        return request(route(OwuWorkspaceKind.CHANNELS, channel, suffix)).workspaceRows()
    }
    suspend fun message(channel: String, id: String): JsonObject = request(route(OwuWorkspaceKind.CHANNELS, channel, "/messages/${owuSegment(id)}")).jsonObject
    suspend fun send(channel: String, content: String, parent: String?, reply: String?, files: JsonArray): JsonObject {
        require(content.isNotBlank() || files.isNotEmpty()) { "请输入消息或添加文件" }
        return request(route(OwuWorkspaceKind.CHANNELS, channel, "/messages/post"), jsonObject("content" to content.j(),
            "parent_id" to parent?.j(), "reply_to_id" to reply?.j(), "data" to jsonObject("files" to files))).jsonObject
    }
    suspend fun reaction(channel: String, message: String, name: String, remove: Boolean) {
        request(route(OwuWorkspaceKind.CHANNELS, channel, "/messages/${owuSegment(message)}/reactions/${if (remove) "remove" else "add"}"), jsonObject("name" to name.j()))
    }
    suspend fun page(note: JsonObject, action: String, pageId: String?, title: String? = null, parent: String? = null,
        order: List<String>? = null, newId: String? = null): JsonObject = request(route(OwuWorkspaceKind.NOTES, note.string("id"), "/pages/update"),
        jsonObject("action" to action.j(), "page_id" to pageId?.j(), "title" to title?.j(), "parent_id" to parent?.j(),
            "new_id" to (if (action in setOf("create", "duplicate")) (newId ?: java.util.UUID.randomUUID().toString()).j() else JsonNull),
            "order" to order?.let { JsonArray(it.map(String::j)) }, "revision" to (note.obj("data")["pages_revision"] ?: JsonPrimitive(0)))).jsonObject
    suspend fun savePage(note: JsonObject, page: JsonObject, content: String): JsonObject = update(OwuWorkspaceKind.NOTES, note.string("id"),
        jsonObject("page_id" to page.string("id").j(), "page_revision" to (page["revision"] ?: JsonPrimitive(0)),
            "data" to jsonObject("content" to jsonObject("md" to content.j(), "html" to "".j(), "json" to JsonNull))))
    suspend fun artifactView(id: String, version: String? = null): JsonObject {
        val origin = api.endpoint.root.toHttpUrl().newBuilder().encodedPath("/").build().toString().trimEnd('/')
        return request(route(OwuWorkspaceKind.ARTIFACTS, id, "/view"), jsonObject("origin" to origin.j(), "version_id" to version?.j())).jsonObject
    }
    suspend fun artifactBytes(artifact: JsonObject, path: String, limit: Int): ByteArray {
        current(); val view = artifactView(artifact.string("id"), artifact.string("version_id"))
        val base = api.endpoint.root + view.string("path")
        val uri = base.toHttpUrl().newBuilder().apply { path.split('/').forEach { addPathSegment(it) } }.build()
        var bytes = api.bytes(uri.toString().removePrefix(api.endpoint.root + "/"), limit + 128 * 1024)
        val file = artifact.obj("data").array("files").workspaceRows().firstOrNull { it.string("path") == path }
        if (file?.string("content_type") == "text/html" && bytes.isNotEmpty()) {
            val html = bytes.decodeToString()
            val injected = Regex("<script>// Added to the top of every HTML file of an artifact:[\\s\\S]*?</script>").find(html)
            if (injected != null) bytes = html.removeRange(injected.range).encodeToByteArray()
        }
        require(bytes.size <= limit) { "文件过大，请下载后编辑" }
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(file?.string("hash").isNullOrBlank() || file!!.string("hash") == hash) { "无法取得未修改的源文件，请刷新版本后重试" }
        current(); return bytes
    }
    suspend fun artifactFile(artifact: JsonObject, path: String): String = artifactBytes(artifact, path, 2 * 1024 * 1024).decodeToString()
    suspend fun saveArtifact(artifact: JsonObject, operations: JsonArray, title: String? = null, message: String = "Native edit"): JsonObject =
        update(OwuWorkspaceKind.ARTIFACTS, artifact.string("id"), jsonObject("expected_version_id" to artifact.string("version_id").j(),
            "operations" to operations, "title" to title?.j(), "commit_message" to message.j()))
    fun watch(kind: OwuWorkspaceKind, id: String, join: Boolean) {
        if (bridge.api !== api) return
        when (kind) {
            OwuWorkspaceKind.NOTES -> socket.emit("note:${if (join) "join" else "leave"}", jsonObject("note_id" to id.j(), "auth" to jsonObject("token" to api.token.j())))
            OwuWorkspaceKind.ARTIFACTS -> socket.emit("artifact:${if (join) "join" else "leave"}", jsonObject("artifact_id" to id.j()))
            else -> Unit
        }
    }
    fun readChannel(id: String) { current(); socket.emit("events:channel", jsonObject("channel_id" to id.j(), "data" to jsonObject("type" to "last_read_at".j()))) }
}
