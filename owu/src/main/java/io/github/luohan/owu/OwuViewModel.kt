package io.github.luohan.owu

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.luohan.owu.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import java.util.UUID

data class OwuState(
    val root: String = OwuEndpoint.LOCAL,
    val user: JsonObject? = null,
    val version: String = "",
    val models: List<OwuChoice> = emptyList(),
    val model: String = "",
    val chats: List<OwuChoice> = emptyList(),
    val chat: OwuChat? = null,
    val machines: List<OwuChoice> = emptyList(),
    val machine: String = "",
    val tools: List<OwuChoice> = emptyList(),
    val selectedTools: Set<String> = emptySet(),
    val knowledge: List<OwuChoice> = emptyList(),
    val selectedKnowledge: Set<String> = emptySet(),
    val attachments: List<JsonObject> = emptyList(),
    val webSearch: Boolean = false,
    val busy: Boolean = false,
    val sending: Boolean = false,
    val connected: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val draft: String = "",
    val page: Int = 1,
    val moreChats: Boolean = true,
    val interaction: OwuInteraction? = null,
)

class OwuViewModel(application: Application) : AndroidViewModel(application) {
    private val store = OwuStore(application)
    private var session = store.load()
    private var api: OwuApi? = session?.let { OwuApi(it.endpoint, it.token) }
    private val socket = OwuSocket()
    private val mutable = MutableStateFlow(OwuState(root = session?.endpoint?.root ?: store.lastRoot(), user = session?.user))
    val state: StateFlow<OwuState> = mutable.asStateFlow()
    private var generation: Job? = null
    private var polling: Job? = null
    private var generatingChat: String? = null
    private var generatingMessage: String? = null
    private var conversationEpoch = 0
    init {
        viewModelScope.launch { socket.connected.collect { value -> mutable.update { it.copy(connected = value) } } }
        viewModelScope.launch { socket.events.collect { event -> acceptEvent(event) } }
        viewModelScope.launch { socket.interactions.collect { prompt -> mutable.update { it.copy(interaction = prompt) } } }
        session?.let { socket.connect(it); refresh() }
    }
    private fun client(): OwuApi = requireNotNull(api) { "请先登录 OWU" }
    private fun action(busy: Boolean = true, work: suspend () -> Unit): Job = viewModelScope.launch {
        if (busy) mutable.update { it.copy(busy = true, error = null) }
        try { work() } catch (error: CancellationException) { throw error }
        catch (error: Exception) { report(error) }
        finally { if (busy) mutable.update { it.copy(busy = false) } }
    }
    private fun report(error: Exception) {
        if (error is OwuHttpException && error.status == 401) {
            socket.close(); store.clear(); api = null; session = null
            mutable.update { it.copy(user = null, chat = null, chats = emptyList(), sending = false) }
        }
        mutable.update { it.copy(error = error.message?.take(500) ?: "无法连接 OWU，请检查服务是否运行") }
    }
    fun dismissError() { mutable.update { it.copy(error = null) } }
    fun answerInteraction(answer: JsonElement) {
        state.value.interaction?.respond?.invoke(answer)
        mutable.update { it.copy(interaction = null) }
    }
    fun draft(value: String) { mutable.update { it.copy(draft = value) } }

    fun login(root: String, email: String, password: String, token: String) = action {
        val endpoint = OwuEndpoint.parse(root)
        val anonymous = OwuApi(endpoint, "")
        val result = if (token.isNotBlank()) null else anonymous.login(email, password)
        val access = token.trim().ifBlank { result?.string("token").orEmpty() }
        if (access.isBlank()) {
            val step = result?.string("next_step")
            error(if (step == "pending") "账号等待 OWU 管理员批准" else "此账号要求额外登录验证。请使用 OWU 用户 API Key 连接")
        }
        val connectedApi = OwuApi(endpoint, access)
        val user = connectedApi.user()
        val connectedSession = OwuSession(endpoint, access, user)
        store.save(connectedSession)
        api = connectedApi; session = connectedSession
        mutable.value = OwuState(root = endpoint.root, user = user, busy = true)
        socket.connect(connectedSession)
        loadHome()
    }
    fun logout() = action {
        generation?.cancel(); polling?.cancel()
        runCatching { api?.signOut() }
        socket.close(); store.clear(); session = null; api = null
        mutable.value = OwuState(root = state.value.root)
    }
    fun refresh() = action { loadHome(); state.value.chat?.let { loadChat(it.id) } }
    private suspend fun loadHome() = coroutineScope {
        val currentApi = client()
        val modelRequest = async { currentApi.models(state.value.machine) }
        val chatsRequest = async { currentApi.chats() }
        val versionRequest = async { runCatching { currentApi.version() }.getOrDefault("") }
        val machineRequest = async { runCatching { currentApi.machines() }.getOrDefault(emptyList()) }
        val models = modelRequest.await(); val chats = chatsRequest.await()
        val version = versionRequest.await(); val machines = machineRequest.await()
        if (api !== currentApi) return@coroutineScope
        mutable.update { old -> old.copy(models = models, chats = chats,
            model = old.model.takeIf { id -> models.any { it.id == id } } ?: models.firstOrNull()?.id.orEmpty(),
            version = version, machines = machines, page = 1, moreChats = chats.isNotEmpty()) }
    }
    fun moreChats() = action {
        val next = state.value.page + 1
        val page = client().chats(next)
        mutable.update { it.copy(chats = (it.chats + page).distinctBy { row -> row.id }, page = next, moreChats = page.isNotEmpty()) }
    }
    fun newChat() {
        if (state.value.sending) return
        conversationEpoch++
        mutable.update { it.copy(chat = null, draft = "", attachments = emptyList(), error = null, status = "") }
    }
    fun openChat(id: String) = action {
        if (state.value.sending && id != state.value.chat?.id) error("请先停止当前回复，再切换对话")
        val epoch = ++conversationEpoch
        session?.let { store.cached(it, id) }?.let { cached -> mutable.update { it.copy(chat = cached) } }
        loadChat(id, epoch)
        mutable.update { it.copy(draft = "", attachments = emptyList()) }
    }
    private suspend fun loadChat(id: String, epoch: Int = conversationEpoch) {
        val currentApi = client()
        val chat = currentApi.chat(id)
        if (epoch != conversationEpoch || api !== currentApi) return
        val models = if (chat.machineId != state.value.machine) currentApi.models(chat.machineId) else state.value.models
        if (api !== currentApi) return
        mutable.update { old -> old.copy(chat = chat, models = models, machine = chat.machineId,
            model = chat.modelId.takeIf { selected -> models.any { it.id == selected } } ?: old.model) }
        session?.let { store.cache(it, chat) }
        socket.join(id)
    }
    fun selectModel(id: String) { mutable.update { it.copy(model = id) } }
    fun selectMachine(id: String) = action {
        check(!state.value.sending) { "生成期间无法切换机器" }
        val models = client().models(id)
        state.value.chat?.let { client().updateChat(it.id, jsonObject("machine_id" to id.j())) }
        mutable.update { it.copy(machine = id, models = models, model = models.firstOrNull()?.id.orEmpty()) }
    }
    fun options() = action {
        val tools = runCatching { client().tools() }.getOrElse { report(it as? Exception ?: Exception(it)); emptyList() }
        val knowledge = mutableListOf<OwuChoice>()
        for (page in 1..20) {
            val items = client().knowledge(page)
            if (items.isEmpty()) break
            knowledge.addAll(items)
        }
        mutable.update { it.copy(tools = tools, knowledge = knowledge.distinctBy { item -> item.id }) }
    }
    fun toggleTool(id: String) { mutable.update { it.copy(selectedTools = it.selectedTools.toggle(id)) } }
    fun toggleKnowledge(id: String) { mutable.update { it.copy(selectedKnowledge = it.selectedKnowledge.toggle(id)) } }
    fun webSearch(value: Boolean) { mutable.update { it.copy(webSearch = value) } }
    private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id
    fun removeAttachment(id: String) { mutable.update { it.copy(attachments = it.attachments.filterNot { item -> item.string("id") == id }) } }
    fun imageRequest(url: String): coil.request.ImageRequest {
        val builder = coil.request.ImageRequest.Builder(getApplication()).data(url)
        api?.let { connection ->
            if (url.startsWith(connection.endpoint.url("api/v1/files/"))) builder.addHeader("Authorization", "Bearer ${connection.token}")
        }
        return builder.build()
    }
    fun upload(uri: Uri) = action {
        val resolver = getApplication<Application>().contentResolver
        var name = "attachment"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0)
        }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val bytes = withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use { stream ->
            val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val read = stream.read(buffer); if (read < 0) break
                require(output.size() + read <= 32 * 1024 * 1024) { "单个附件最大 32 MiB" }; output.write(buffer, 0, read) }
            output.toByteArray()
        } ?: error("无法读取附件") }
        val uploaded = client().upload(name, mime, bytes)
        val image = mime.startsWith("image/")
        val item = JsonObject(uploaded + mapOf("type" to (if (image) "image" else "file").j(), "name" to name.j(),
            "url" to client().endpoint.url("api/v1/files/${uploaded.string("id")}/content").j(), "file" to uploaded))
        mutable.update { it.copy(attachments = it.attachments + item) }
    }

    fun send(text: String = state.value.draft, regenerate: JsonObject? = null) {
        if (state.value.sending || state.value.busy || state.value.model.isBlank() || (text.isBlank() && regenerate == null)) return
        generation = viewModelScope.launch {
            var direct = false
            var ended = false
            var chatId: String? = null
            mutable.update { it.copy(sending = true, error = null, status = "正在连接 OWU…") }
            try {
                val before = state.value
                var chat = before.chat ?: client().createChat(before.model, before.machine)
                check(chat.writable) { "这个对话只有读取权限" }
                chatId = chat.id; generatingChat = chat.id
                val parent = if (regenerate == null) chat.currentId else regenerate.string("parentId").ifBlank { null }
                val userMessage = if (regenerate != null) chat.messages[parent] ?: error("找不到原始问题") else jsonObject(
                    "id" to UUID.randomUUID().toString().j(), "parentId" to (parent?.j() ?: JsonNull), "role" to "user".j(),
                    "content" to text.j(), "timestamp" to JsonPrimitive(System.currentTimeMillis() / 1000), "files" to JsonArray(before.attachments))
                val assistantId = UUID.randomUUID().toString(); generatingMessage = assistantId
                val assistant = jsonObject("id" to assistantId.j(), "parentId" to userMessage.string("id").j(), "role" to "assistant".j(),
                    "content" to "".j(), "model" to before.model.j(), "done" to JsonPrimitive(false))
                chat = chat.withMessage(userMessage).withMessage(assistant)
                mutable.update { it.copy(chat = chat, draft = "", attachments = emptyList(), status = "正在回复…") }
                socket.join(chat.id)
                val sid = socket.sessionId(); direct = sid == null
                val files = before.attachments + before.selectedKnowledge.map { jsonObject("type" to "collection".j(), "id" to it.j()) }
                val body = JsonObject(buildMap {
                    put("model", before.model.j()); put("stream", JsonPrimitive(true)); put("chat_id", chat.id.j())
                    put("id", assistantId.j()); put("parent_id", if (regenerate == null) parent?.j() ?: JsonNull else userMessage.string("parentId").ifBlank { null }?.j() ?: JsonNull)
                    put("user_message", userMessage)
                    put("message_ids", JsonArray(listOf(jsonObject("model_id" to before.model.j(), "message_id" to assistantId.j()))))
                    if (regenerate != null) put("regeneration_message_id", regenerate.string("id").j())
                    if (sid != null) put("session_id", sid.j())
                    if (before.machine.isNotBlank()) put("machine_id", before.machine.j())
                    put("messages", JsonArray(chat.branch(userMessage.string("id")).map { message ->
                        jsonObject("role" to message.string("role").j(), "content" to (message["content"] ?: messageAnswer(message).j())) }))
                    put("files", JsonArray(files)); put("tool_ids", JsonArray(before.selectedTools.map { it.j() }))
                    put("features", jsonObject("web_search" to JsonPrimitive(before.webSearch)))
                    put("background_tasks", jsonObject("title_generation" to JsonPrimitive(before.chat == null)))
                })
                client().completion(body).collect { frame ->
                    if (frame.containsKey("run_ids")) {
                        if (frame.array("run_ids").isEmpty()) ended = true
                        else startPolling(chat.id)
                    } else {
                        val delta = parseStreamDelta(frame)
                        delta.error?.let { error(it) }
                        applyDelta(assistantId, delta)
                        ended = ended || delta.done
                    }
                }
                if (direct) {
                    check(ended) { "OWU 连接中断，已保留收到的内容" }
                    finishLocalMessage()
                    saveDirect(chat.id)
                    finishGeneration()
                } else if (ended) finishGeneration() else startPolling(chat.id)
                loadChat(chat.id); loadHome()
            } catch (error: CancellationException) {
                if (direct && chatId != null) withContext(NonCancellable) { runCatching { finishLocalMessage(); saveDirect(chatId) } }
                throw error
            } catch (error: Exception) {
                generatingMessage?.let { applyDelta(it, OwuStreamDelta(snapshot = jsonObject("done" to JsonPrimitive(true),
                    "error" to jsonObject("content" to (error.message ?: "连接中断").j())))) }
                if (direct && chatId != null) runCatching { saveDirect(chatId) }
                report(error); finishGeneration()
            }
        }
    }
    private fun applyDelta(id: String, delta: OwuStreamDelta) {
        mutable.update { old ->
            val chat = old.chat ?: return@update old
            val message = chat.messages[id] ?: return@update old
            val patch = delta.snapshot ?: jsonObject("content" to (message.string("content") + delta.content).j(),
                "reasoning_content" to (message.string("reasoning_content") + delta.thought).j())
            old.copy(chat = chat.copy(messages = chat.messages + (id to JsonObject(message + patch))))
        }
    }
    private fun finishLocalMessage() {
        generatingMessage?.let { applyDelta(it, OwuStreamDelta(snapshot = jsonObject("done" to JsonPrimitive(true)))) }
    }
    private suspend fun saveDirect(id: String) {
        val local = state.value.chat ?: return
        val latest = client().chat(id)
        val ours = local.messages.filterKeys { it == generatingMessage || it == local.messages[generatingMessage]?.string("parentId") }
        val merged = latest.messages + ours
        client().updateChat(id, jsonObject("history" to jsonObject("messages" to JsonObject(merged), "currentId" to (local.currentId?.j() ?: JsonNull))))
    }
    private fun startPolling(id: String) {
        if (polling?.isActive == true) return
        polling = viewModelScope.launch {
            var failures = 0
            while (state.value.sending && state.value.chat?.id == id) {
                delay(2000)
                try {
                    loadChat(id); failures = 0
                    val chat = state.value.chat ?: break
                    val message = chat.messages[generatingMessage]
                    if (!chat.active && (message?.flag("done") == true || message?.let(::pendingCalls)?.isNotEmpty() == true)) {
                        finishGeneration(); break
                    }
                } catch (error: CancellationException) { throw error }
                catch (error: Exception) {
                    failures++
                    mutable.update { it.copy(status = "连接暂时中断，正在恢复…") }
                    if (failures >= 5) { report(error); finishGeneration(); break }
                }
            }
        }
    }
    private fun finishGeneration() {
        mutable.update { it.copy(sending = false, status = "") }
        polling?.cancel(); polling = null
    }
    fun stop() = action(busy = false) {
        val id = generatingChat ?: state.value.chat?.id ?: return@action
        client().cancel(id)
        generation?.cancel(); finishGeneration(); loadChat(id)
    }
    private fun acceptEvent(envelope: JsonObject) {
        val event = envelope.obj("data"); val type = event.string("type")
        if (type == "request:interaction:done") {
            if (event.obj("data").string("interaction_id") == state.value.interaction?.id) mutable.update { it.copy(interaction = null) }
            return
        }
        if (type == "client:reconnected") { state.value.chat?.let { action(false) { loadChat(it.id) } }; return }
        val id = envelope.string("chat_id")
        if (id != state.value.chat?.id) return
        val messageId = envelope.string("message_id").ifBlank { generatingMessage.orEmpty() }
        val payload = event["data"] as? JsonObject ?: JsonObject(emptyMap())
        when (type) {
            "chat:completion", "response:completion", "chat:message" -> {
                val delta = parseStreamDelta(payload)
                applyDelta(messageId, delta)
                if (delta.error != null) { mutable.update { it.copy(error = delta.error) }; finishGeneration() }
                if (delta.done) { finishGeneration(); action(false) { loadChat(id); loadHome() } }
            }
            "chat:message:error" -> { mutable.update { it.copy(error = payload.obj("error").string("content").ifBlank { "OWU 生成失败" }) }; finishGeneration(); action(false) { loadChat(id) } }
            "chat:runs:cancel" -> { finishGeneration(); action(false) { loadChat(id) } }
            "chat:title" -> { mutable.update { old -> old.copy(chat = old.chat?.copy(title = contentText(event["data"]))) }; action(false) { loadHome() } }
            "status" -> mutable.update { it.copy(status = payload.string("description").ifBlank { "正在处理…" }) }
            "chat:reload", "chat:messages", "files", "source", "citation", "chat:active" -> action(false) { loadChat(id) }
        }
    }
    fun selectBranch(id: String) {
        val chat = state.value.chat ?: return
        var leaf = id
        val seen = mutableSetOf<String>()
        while (seen.add(leaf)) {
            val child = chat.messages.values.lastOrNull { it.string("parentId") == leaf } ?: break
            leaf = child.string("id")
        }
        mutable.update { it.copy(chat = chat.copy(currentId = leaf)) }
    }
    fun editMessage(message: JsonObject, text: String) {
        mutable.update { it.copy(chat = it.chat?.copy(currentId = message.string("parentId").ifBlank { null })) }
        send(text)
    }
    fun rename(title: String) = action { val id = state.value.chat?.id ?: return@action; client().updateChat(id, jsonObject("title" to title.j())); loadChat(id); loadHome() }
    fun pin() = action { state.value.chat?.let { client().pin(it.id); loadChat(it.id); loadHome() } }
    fun archive() = action { state.value.chat?.let { client().archive(it.id); newChat(); loadHome() } }
    fun resolve(messageId: String, callId: String, action: String, answers: String? = null) = action {
        val id = state.value.chat?.id ?: return@action
        val value = answers?.let { wireJson.parseToJsonElement(it) }
        val result = client().resolve(id, messageId, callId, action, value)
        loadChat(id)
        if (result.array("run_ids").isNotEmpty()) {
            generatingMessage = messageId; generatingChat = id
            mutable.update { it.copy(sending = true) }; startPolling(id)
        }
    }
    override fun onCleared() { socket.close(); super.onCleared() }
}
