package com.newoether.agora.owu

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class OwuHttpException(val status: Int, message: String, val detail: String = "") : IOException(message) {
    val requiresHumanSession: Boolean get() = status == 403 && detail == "A human session is required."
}

class OwuApi(val endpoint: OwuEndpoint, val token: String, private val client: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES).retryOnConnectionFailure(false).build()) {
    private fun request(path: String, body: JsonElement? = null, method: String = if (body == null) "GET" else "POST"): Request {
        val builder = Request.Builder().url(endpoint.url(path)).header("Accept", "application/json")
            .header("User-Agent", "OpenWebUI-Android")
        if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
        val requestBody = body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType())
        return builder.method(method, requestBody).build()
    }

    private fun httpError(status: Int, detail: JsonElement?, route: String): OwuHttpException {
        val serverDetail = owuErrorText(detail)
        val message = when (status) {
            401 -> "登录已失效，请重新登录 OpenWebUI"
            403 -> when (serverDetail) {
                "A human session is required." -> "此 OpenWebUI 接口需要网页登录授权，API Key 不能代替登录（$route）"
                "Use of API key is not enabled in the environment." -> "OpenWebUI 服务端未允许此账号使用 API Key（$route）"
                "Access prohibited", "" -> "OpenWebUI 拒绝访问 $route；请检查账号权限或 API Key 的接口范围" + serverDetail.takeIf(String::isNotBlank)?.let { "（$it）" }.orEmpty()
                else -> serverDetail
            }
            else -> serverDetail.ifBlank { "OpenWebUI 请求失败：HTTP $status（$route），详见请求日志" }
        }
        return OwuHttpException(status, message, serverDetail)
    }
    private fun responseError(text: String): JsonElement? {
        val body = runCatching { wireJson.parseToJsonElement(text).jsonObject }.getOrNull()
        return body?.get("detail") ?: body?.get("error") ?: body?.get("message")
    }
    private fun requireSuccess(response: Response) {
        if (response.isSuccessful) return
        throw httpError(response.code, responseError(response.body.string().take(4096)), response.request.url.encodedPath)
    }

    suspend fun json(path: String, body: JsonElement? = null, method: String = if (body == null) "GET" else "POST"): JsonElement {
        try { return jsonOnce(path, body, method) }
        catch (failure: IOException) {
            val interrupted = failure is java.io.EOFException || failure is java.net.SocketException ||
                failure.message?.contains("unexpected end of stream", ignoreCase = true) == true
            if (method != "GET" || !interrupted || failure is java.io.InterruptedIOException) throw failure
            kotlinx.coroutines.delay(500)
            return jsonOnce(path, body, method)
        }
    }

    private suspend fun jsonOnce(path: String, body: JsonElement? = null, method: String = if (body == null) "GET" else "POST"): JsonElement = withContext(Dispatchers.IO) {
        val id = OwuDiagnostics.requestId()
        val started = System.nanoTime()
        val secrets = listOf(token) + listOf("password", "new_password", "private_key", "passphrase", "key", "api_key").mapNotNull { (body as? JsonObject)?.string(it)?.takeIf(String::isNotBlank) }
        val confidential = listOf("channels", "teams", "notes", "canvases", "artifacts", "apps").any { path.startsWith("api/v1/$it") } || path.startsWith("api/v1/auths") || path.startsWith("api/v1/users/user") || "/valves" in path || path.startsWith("api/v1/configs/connectors") || "/mcp/app/rpc" in path || path.startsWith("api/v1/machines") || path.startsWith("api/v1/configs/machines") || path.startsWith("api/v1/runtimes")
        OwuDiagnostics.record("REQUEST $id", "$method ${endpoint.url(path)}\n${if (confidential) "[private parameters]" else body ?: ""}", secrets)
        try {
            client.newCall(request(path, body, method)).execute().use { response ->
                val source = response.body.source()
                require(!source.request(16L * 1024 * 1024 + 1)) { "OpenWebUI 返回的数据过大，请缩小请求范围" }
                val text = source.readUtf8().removePrefix("\uFEFF").trim()
                OwuDiagnostics.record("RESPONSE $id", "HTTP ${response.code} ${response.header("Content-Type")} ${(System.nanoTime() - started) / 1_000_000}ms\n${if (confidential) "[private parameters]" else text}", secrets)
                if (!response.isSuccessful) {
                    throw httpError(response.code, responseError(text), response.request.url.encodedPath)
                }
                if (text.isEmpty()) return@use JsonNull
                try {
                    val parsed = wireJson.parseToJsonElement(text)
                    if (parsed is JsonPrimitive && parsed.isString && parsed.content.trim().firstOrNull() in listOf('{', '['))
                        wireJson.parseToJsonElement(parsed.content) else parsed
                } catch (error: Exception) {
                    throw IOException("OpenWebUI 返回了无法解析的 JSON（HTTP ${response.code}，$path）。请打开设置 → 请求与错误日志，复制报告。", error)
                }
            }
        } catch (error: Exception) {
            OwuDiagnostics.error("ERROR $id $method $path", error, secrets)
            throw error
        }
    }

    suspend fun exportChats(output: java.io.OutputStream) = download("api/v1/chats/all", output)

    suspend fun download(path: String, output: java.io.OutputStream) = withContext(Dispatchers.IO) {
        client.newCall(request(path)).execute().use { response ->
            requireSuccess(response)
            response.body.byteStream().use { input -> input.copyTo(output) }
        }
    }

    suspend fun login(email: String, password: String): JsonObject = json("api/v1/auths/signin", jsonObject("email" to email.j(), "password" to password.j())).jsonObject
    fun withToken(value: String): OwuApi = OwuApi(endpoint, value, client)
    internal fun socket(path: String, listener: WebSocketListener): WebSocket = client.newWebSocket(
        request(path).newBuilder().url(endpoint.url(path).replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")).build(), listener)

    /** Account-owned transfers and live logs cancel their HTTP call when the native view closes. */
    internal suspend fun transfer(path: String, body: RequestBody? = null, method: String = if (body == null) "GET" else "POST",
        consume: (Response) -> Unit) = kotlinx.coroutines.coroutineScope {
        val call = client.newCall(request(path).newBuilder().method(method, body).build())
        val cancellation = launch { try { kotlinx.coroutines.awaitCancellation() } finally { call.cancel() } }
        try { withContext(Dispatchers.IO) { call.execute().use { requireSuccess(it); consume(it) } } }
        finally { cancellation.cancel() }
    }

    internal fun lines(path: String): Flow<String> = callbackFlow {
        val job = launch(Dispatchers.IO) {
            try { transfer(path) { response ->
                val source = response.body.source()
                while (!source.exhausted()) {
                    val line = source.readUtf8LineStrict(1024 * 1024)
                    if (!trySend(line).isSuccess) throw IOException("日志读取过慢，请重新打开")
                }
            }; close() } catch (failure: Exception) { close(failure) }
        }
        awaitClose { job.cancel() }
    }
    suspend fun user(): JsonObject = json("api/v1/auths/").jsonObject
    suspend fun version(): String = json("api/version").jsonObject.string("version")
    suspend fun models(machineId: String = "", chatId: String? = null, cwd: String = ""): List<OwuChoice> {
        val url = endpoint.url("api/models").toHttpUrl().newBuilder()
        if (machineId.isNotBlank()) {
            url.addQueryParameter("machine_id", machineId)
            chatId?.let { url.addQueryParameter("chat_id", it) }
            cwd.takeIf(String::isNotBlank)?.let { url.addQueryParameter("cwd", it) }
        }
        val path = url.build().toString().removePrefix(endpoint.root + "/")
        return choices(json(path))
    }
    suspend fun chats(page: Int = 1, includeFolders: Boolean = true): List<OwuChoice> = choices(json("api/v1/chats/?page=$page&include_pinned=true&include_folders=$includeFolders"), title = true)
    suspend fun pinnedChats(): List<OwuChoice> = choices(json("api/v1/chats/pinned"), title = true)
    suspend fun allChats(includeFolders: Boolean = true): List<OwuChoice> {
        val rows = linkedMapOf<String, OwuChoice>()
        var page = 1
        while (true) {
            val next = chats(page++, includeFolders)
            if (next.isEmpty() || next.all { it.id in rows }) break
            next.forEach { rows[it.id] = it }
        }
        return rows.values.toList()
    }
    suspend fun folderChats(id: String, shared: Boolean = false, page: Int = 1): List<OwuChoice> {
        require(page > 0)
        val route = if (shared) "api/v1/folders/${resourceId(id)}/shared/chats" else "api/v1/chats/folder/${resourceId(id)}/list"
        return choices(json("$route?page=$page&sort_by=updated_at"), title = true)
    }

    private fun machineFilesRoute(id: String, chatId: String?, path: String): String =
        "api/v1/machines/${java.net.URLEncoder.encode(id, "UTF-8").replace("+", "%20")}/" +
            (chatId?.let { "chats/${resourceId(it)}/" } ?: "") + "files/$path"

    suspend fun machineDirectory(id: String, chatId: String? = null): OwuMachineDirectory =
        OwuMachineDirectory.parse(json(machineFilesRoute(id, chatId, "cwd")).jsonObject)

    suspend fun setMachineDirectory(id: String, directory: String, chatId: String): OwuMachineDirectory =
        OwuMachineDirectory.parse(json(machineFilesRoute(id, chatId, "cwd"), jsonObject("path" to directory.j())).jsonObject)

    suspend fun machineDirectories(id: String, directory: String, chatId: String? = null): OwuDirectoryListing {
        val url = endpoint.url(machineFilesRoute(id, chatId, "list")).toHttpUrl().newBuilder()
            .addQueryParameter("directory", directory).build()
        return OwuDirectoryListing.parse(directory, json(url.toString().removePrefix(endpoint.root + "/")).jsonObject)
    }
    suspend fun folders(): List<OwuFolder> {
        val value = json("api/v1/folders/")
        check(value is JsonArray || value is JsonObject && listOf("data", "items", "folders").any { value[it] is JsonArray }) {
            "OpenWebUI 未返回分组列表，请查看请求与错误日志"
        }
        return choices(value).map { OwuFolder.parse(it.raw) }
    }
    suspend fun createFolder(name: String, parentId: String?): OwuFolder = OwuFolder.parse(json("api/v1/folders/",
        jsonObject("name" to name.j(), "parent_id" to (parentId?.j() ?: JsonNull))).jsonObject)
    suspend fun renameFolder(id: String, name: String) {
        json("api/v1/folders/${resourceId(id)}/update", jsonObject("name" to name.j()))
    }
    suspend fun expandFolder(id: String, expanded: Boolean) {
        json("api/v1/folders/${resourceId(id)}/update/expanded", jsonObject("is_expanded" to JsonPrimitive(expanded)))
    }
    suspend fun deleteFolder(id: String) {
        check(json("api/v1/folders/${resourceId(id)}?delete_contents=false", method = "DELETE") != JsonPrimitive(false)) {
            "OpenWebUI 未删除此分组"
        }
    }
    suspend fun moveChat(id: String, folderId: String?): OwuChat = OwuChat.parse(json("api/v1/chats/${resourceId(id)}/folder",
        jsonObject("folder_id" to (folderId?.j() ?: JsonNull))).jsonObject)
    private fun resourceId(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid OWU identifier" }
        return id
    }
    suspend fun chat(id: String): OwuChat = OwuChat.parse(json("api/v1/chats/$id").jsonObject)
    suspend fun createChat(model: String, machine: String): OwuChat = OwuChat.parse(json("api/v1/chats/new", jsonObject("chat" to jsonObject(
        "title" to "New Chat".j(), "models" to JsonArray(listOf(model.j())), "machine_id" to machine.j(),
        "history" to jsonObject("currentId" to JsonNull, "messages" to JsonObject(emptyMap())), "files" to JsonArray(emptyList())))).jsonObject)
    suspend fun updateChat(id: String, patch: JsonObject): OwuChat = OwuChat.parse(json("api/v1/chats/$id", jsonObject("chat" to patch)).jsonObject)
    /** OWU stores the actual summary on the selected branch's checkpoint message. */
    suspend fun compactSummary(id: String, model: String): String {
        val result = json("api/v1/chats/$id/compact", jsonObject("model" to model.j())).jsonObject
        check(result.flag("compacted")) {
            when (result.string("reason")) {
                "disabled" -> "请先在 OpenWebUI 服务端启用上下文压缩"
                "empty", "too_short" -> "OpenWebUI 当前分支没有足够的历史可供压缩"
                else -> "OpenWebUI 未完成上下文压缩"
            }
        }
        val summary = chat(id).branch().asReversed().firstNotNullOfOrNull { message ->
            message.string("contextSummary").ifBlank { message.string("context_summary") }.takeIf(String::isNotBlank)
        }
        return checkNotNull(summary) { "OpenWebUI 未返回压缩后的上下文摘要" }
    }
    suspend fun cancel(id: String) { json("api/v1/chats/$id/runs/cancel", JsonObject(emptyMap())) }
    suspend fun pin(id: String) { json("api/v1/chats/$id/pin", JsonObject(emptyMap())) }
    suspend fun archive(id: String) { json("api/v1/chats/$id/archive", JsonObject(emptyMap())) }
    suspend fun resolve(id: String, messageId: String, callId: String, action: String, answers: JsonElement? = null): JsonObject = json(
        "api/v1/chats/$id/messages/$messageId/resolve", JsonObject(buildMap {
            put("call_id", callId.j()); put("action", action.j()); if (answers != null) put("answers", answers)
        })).jsonObject
    suspend fun machines(): List<OwuChoice> = choices(json("api/v1/machines/"))
    suspend fun tools(): List<OwuChoice> = choices(json("api/v1/tools/"))
    suspend fun knowledge(page: Int = 1): List<OwuChoice> = choices(json("api/v1/knowledge/?page=$page"))
    suspend fun signOut() { json("api/v1/auths/signout", JsonObject(emptyMap())) }
    suspend fun file(id: String): ByteArray = withContext(Dispatchers.IO) {
        require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid OWU file identifier" }
        client.newCall(request("api/v1/files/$id/content")).execute().use { response ->
            requireSuccess(response)
            val source = response.body.source()
            require(!source.request(32L * 1024 * 1024 + 1)) { "OpenWebUI 附件超过 32 MiB" }
            source.readByteArray()
        }
    }

    suspend fun upload(name: String, mime: String, bytes: ByteArray, process: Boolean = true): JsonObject = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", name, bytes.toRequestBody(mime.toMediaType())).build()
        val request = request("api/v1/files/?process_in_background=false&process=$process").newBuilder().post(body).build()
        client.newCall(request).execute().use { response -> requireSuccess(response); wireJson.parseToJsonElement(response.body.string()).jsonObject }
    }

    internal suspend fun multipart(path: String, files: List<Triple<String, String, ByteArray>>,
        fields: Map<String, String> = emptyMap(), fileField: String = "files"): JsonElement = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            files.forEach { (name, mime, bytes) -> addFormDataPart(fileField, name, bytes.toRequestBody(mime.toMediaType())) }
            fields.forEach { (key, value) -> addFormDataPart(key, value) }
        }.build()
        client.newCall(request(path).newBuilder().post(body).build()).execute().use { response ->
            requireSuccess(response)
            wireJson.parseToJsonElement(response.body.string())
        }
    }

    internal suspend fun bytes(path: String, limit: Int): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(request(path)).execute().use { response ->
            requireSuccess(response)
            val source = response.body.source()
            require(!source.request(limit.toLong() + 1)) { "OpenWebUI 文件过大" }
            source.readByteArray()
        }
    }

    /** Long media requests cancel their local HTTP call with the owning coroutine. */
    internal suspend fun mediaRequest(path: String, body: RequestBody, limit: Int = 16 * 1024 * 1024): Pair<ByteArray, String> =
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val mediaClient = client.newBuilder().readTimeout(15, TimeUnit.MINUTES).callTimeout(16, TimeUnit.MINUTES).build()
            val call = mediaClient.newCall(request(path).newBuilder().post(body).build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use {
                        requireSuccess(it)
                        val source = it.body.source()
                        require(!source.request(limit.toLong() + 1)) { "OpenWebUI 媒体响应过大" }
                        source.readByteArray() to it.header("Content-Type").orEmpty()
                    } }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            })
        }

    internal suspend fun mediaJson(path: String, body: JsonObject): JsonElement = wireJson.parseToJsonElement(
        mediaRequest(path, body.toString().toRequestBody("application/json".toMediaType())).first.decodeToString())

    /** Stream videos into the existing native media cache without retaining the file in RAM. */
    internal suspend fun fileTo(id: String, target: java.io.File, limit: Long) = kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
        require(id.matches(Regex("[A-Za-z0-9._-]+")))
        val call = client.newCall(request("api/v1/files/$id/content"))
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use {
                    requireSuccess(it)
                    val length = it.body.contentLength()
                    require(length <= limit) { "OpenWebUI 附件过大" }
                    it.body.byteStream().use { input -> target.outputStream().use { output ->
                        var total = 0L; val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (!continuation.isActive) throw kotlinx.coroutines.CancellationException()
                            val count = input.read(buffer); if (count < 0) break
                            total += count; require(total <= limit) { "OpenWebUI 附件过大" }
                            output.write(buffer, 0, count)
                        }
                    } }
                } }
                if (continuation.isActive) continuation.resumeWith(result)
            }
        })
    }

    /** The current OWU returns run_ids with Socket.IO; compatible versions can return SSE. */
    fun completion(body: JsonObject): Flow<JsonObject> = callbackFlow {
        OwuDiagnostics.record("CHAT REQUEST", body.toString(), listOf(token))
        val call = client.newCall(request("api/chat/completions", body))
        val reader = launch(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    requireSuccess(response)
                    if (!response.header("Content-Type").orEmpty().contains("event-stream")) {
                        send(wireJson.parseToJsonElement(response.body.string()).jsonObject)
                    } else {
                        val source = response.body.source()
                        val data = StringBuilder()
                        suspend fun dispatch(): Boolean {
                            val payload = data.toString().trim(); data.setLength(0)
                            if (payload == "[DONE]") { send(jsonObject("done" to JsonPrimitive(true))); return true }
                            if (payload.isNotEmpty()) send(wireJson.parseToJsonElement(payload).jsonObject)
                            return false
                        }
                        while (!source.exhausted()) {
                            val line = try { source.readUtf8LineStrict(limit = 1024 * 1024) }
                            catch (error: java.io.EOFException) {
                                if (source.buffer.size > 1024 * 1024) throw error
                                source.readUtf8()
                            }
                            if (line.isEmpty()) { if (dispatch()) break }
                            else if (line.startsWith("data:")) {
                                if (data.isNotEmpty()) data.append('\n')
                                data.append(line.removePrefix("data:").trimStart())
                                require(data.length <= 1024 * 1024) { "OpenWebUI 流事件过大" }
                            }
                        }
                        if (data.isNotEmpty()) dispatch()
                    }
                }
                close()
            } catch (error: Exception) { OwuDiagnostics.error("CHAT ERROR", error, listOf(token)); close(error) }
        }
        awaitClose { call.cancel(); reader.cancel() }
    }

    companion object {
        fun choices(value: JsonElement, title: Boolean = false): List<OwuChoice> {
            val array = when (value) {
                is JsonArray -> value
                is JsonObject -> (value["data"] ?: value["items"] ?: value["tools"] ?: value["folders"] ?: value["chats"]) as? JsonArray ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            return array.mapNotNull { it as? JsonObject }.mapNotNull { item ->
                val id = item.string("id"); if (id.isBlank()) null else OwuChoice(id,
                    item.string(if (title) "title" else "name").ifBlank { id }, item)
            }
        }
    }
}
