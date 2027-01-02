package com.newoether.agora.owu

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MultipartBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import okio.source

internal fun owuSegment(value: String): String = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
internal fun OwuApi.query(route: String, vararg values: Pair<String, String>): String = endpoint.url(route).toHttpUrl()
    .newBuilder().apply { values.forEach { (key, value) -> addQueryParameter(key, value) } }.build().toString().removePrefix(endpoint.root + "/")

/** Capture once: a file/terminal operation never follows a later account, machine or chat selection. */
internal class OwuMachineTarget(val bridge: OpenWebUiBridge, val api: OwuApi, val machine: String, val chat: String?) {
    init { require(machine.isNotBlank()) }
    fun checkCurrent() { check(bridge.api === api) { "OpenWebUI 连接已切换，请重新打开机器" } }
    fun route(path: String): String = "api/v1/machines/${owuSegment(machine)}/" +
        (chat?.let { "chats/${owuSegment(it)}/" } ?: "") + path
    suspend fun json(path: String, body: JsonElement? = null, method: String = if (body == null) "GET" else "POST"): JsonElement {
        checkCurrent(); val result = api.json(route(path), body, method); checkCurrent(); return result
    }
    suspend fun files(path: String): JsonObject {
        checkCurrent(); val result = api.json(api.query(route("files/list"), "directory" to path)).jsonObject
        checkCurrent(); return result
    }
    suspend fun read(path: String): String {
        checkCurrent(); val result = api.json(api.query(route("files/read"), "path" to path)).jsonObject
        checkCurrent(); return checkNotNull((result["content"] as? JsonPrimitive)?.contentOrNull) { "文件不是可编辑文本，请下载查看" }
    }
    suspend fun delete(path: String) { checkCurrent(); api.json(api.query(route("files/delete"), "path" to path), method = "DELETE"); checkCurrent() }
    suspend fun download(path: String, output: java.io.OutputStream) {
        checkCurrent(); api.transfer(api.query(route("files/view"), "path" to path)) { response -> response.body.byteStream().use { it.copyTo(output) } }; checkCurrent()
    }
    suspend fun archive(paths: List<String>, output: java.io.OutputStream) {
        checkCurrent(); require(paths.isNotEmpty())
        val body = jsonObject("paths" to JsonArray(paths.map(String::j))).toString().toRequestBody("application/json".toMediaType())
        api.transfer(route("files/archive"), body) { response -> response.body.byteStream().use { it.copyTo(output) } }; checkCurrent()
    }
    suspend fun upload(directory: String, file: File, name: String, mime: String) {
        checkCurrent()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name,
            object : okhttp3.RequestBody() {
                override fun contentType() = mime.toMediaType()
                override fun contentLength() = file.length()
                override fun writeTo(sink: okio.BufferedSink) { file.inputStream().use { sink.writeAll(it.source()) } }
            }).build()
        api.transfer(api.query(route("files/upload"), "directory" to directory), body) { response ->
            val text = response.body.string(); val result = runCatching { wireJson.parseToJsonElement(text) }.getOrNull()
            check((result as? JsonObject)?.get("error") == null) { owuErrorText((result as? JsonObject)?.get("error")) }
        }; checkCurrent()
    }
}

internal class OwuMachineAdmin(val bridge: OpenWebUiBridge, val api: OwuApi) {
    fun checkCurrent() { check(bridge.api === api) { "OpenWebUI 连接已切换" } }
    suspend fun request(path: String, body: JsonElement? = null, method: String = if (body == null) "GET" else "POST"): JsonElement {
        checkCurrent(); val result = api.json(path, body, method); checkCurrent(); return result
    }
    suspend fun connections(): List<JsonObject> = request("api/v1/configs/machines").jsonObject.array("MACHINE_CONNECTIONS").mapNotNull { it as? JsonObject }
    suspend fun saveConnection(connection: JsonObject) {
        // Read at mutation time and keep every unrelated connection and all server-owned managed fields.
        val current = connections()
        val id = connection.string("id")
        val rows = if (current.any { it.string("id") == id }) current.map { if (it.string("id") == id) JsonObject(it + connection) else it } else current + connection
        request("api/v1/configs/machines", jsonObject("MACHINE_CONNECTIONS" to JsonArray(rows)))
        bridge.refreshMachines()
    }
    suspend fun runtimes(): List<JsonObject> = (request("api/v1/runtimes/") as JsonArray).mapNotNull { it as? JsonObject }
}
