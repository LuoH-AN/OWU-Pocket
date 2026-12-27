package com.newoether.agora.owu

import android.content.Context
import com.newoether.agora.api.LlmProvider
import com.newoether.agora.data.*
import com.newoether.agora.data.local.ChatEntity
import com.newoether.agora.data.local.MessageEntity
import com.newoether.agora.data.local.RunEntity
import com.newoether.agora.data.repository.ConversationRepository
import com.newoether.agora.data.repository.SettingsRepository
import com.newoether.agora.model.*
import com.newoether.agora.viewmodel.AskUserController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** OWU owns remote data; Room is the projection consumed by the unchanged Agora UI. */
class OpenWebUiBridge(
    private val context: Context,
    private val settings: SettingsRepository,
    internal val conversations: ConversationRepository,
    internal val askUser: AskUserController,
    private val memory: MemoryManager,
    private val skills: SkillManager,
    internal val scope: CoroutineScope,
) {
    internal var api: OwuApi? = null
    internal val socket = OwuSocket()
    internal val remoteChats = ConcurrentHashMap<String, OwuChat>()
    private val indexPrefs = context.getSharedPreferences("owu-projection", Context.MODE_PRIVATE)
    private val chatIds = ConcurrentHashMap<String, String>()
    private val messageIds = ConcurrentHashMap<String, String>()
    internal val owned = ConcurrentHashMap.newKeySet<String>()
    private val mutableActive = MutableStateFlow<Set<String>>(emptySet())
    val active: StateFlow<Set<String>> = mutableActive.asStateFlow()
    private var fingerprint = ""
    private var identity = ""
    internal var userSettings = JsonObject(emptyMap())
    internal var toolCatalog: List<OwuChoice> = emptyList()
    internal var knowledgeCatalog: List<OwuChoice> = emptyList()
    private var syncJob: Job? = null
    private var started = false
    fun start() {
        if (started) return
        started = true
        scope.launch {
            settings.awaitInitialLoad()
            combine(settings.customProviders, settings.providerBaseUrls, settings.apiKeys, settings.activeApiKeyIds) { customs, urls, _, _ ->
                val config = customs.firstOrNull { it.id == OPEN_WEB_UI_ID }
                Triple(config, config?.let { urls[it.name] }.orEmpty(), config?.let { settings.resolveActiveKey(it.name) }.orEmpty())
            }.collect { (config, url, key) ->
                val current = "${config?.id}|$url|$key"
                if (fingerprint == current) return@collect
                fingerprint = current
                syncJob?.cancel(); socket.close(); api = null; remoteChats.clear(); mutableActive.value = emptySet()
                if (config == null || key.isBlank()) return@collect
                syncJob = scope.launch {
                    try {
                        val connected = OwuApi(OwuEndpoint.parse(url.ifBlank { OwuEndpoint.LOCAL }), key)
                        val user = connected.user()
                        identity = connected.endpoint.root + "|" + user.string("id")
                        chatIds.clear(); messageIds.clear()
                        runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":chats", "{}")!!) }.getOrNull()?.let(chatIds::putAll)
                        runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":messages", "{}")!!) }.getOrNull()?.let(messageIds::putAll)
                        api = connected
                        toolCatalog = runCatching { connected.tools() }.getOrDefault(emptyList())
                        knowledgeCatalog = runCatching { connected.knowledge() }.getOrDefault(emptyList())
                        socket.connect(OwuSession(connected.endpoint, key, user))
                        userSettings = runCatching { connected.json("api/v1/users/user/settings").jsonObject }.getOrDefault(JsonObject(emptyMap()))
                        refreshModels(connected, config.name)
                        while (isActive) {
                            try { refreshChats() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { delay(5000) }
                            runCatching { syncLibraries(connected, settings, memory, skills, context) }
                            delay(10000)
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { com.newoether.agora.util.DebugLog.w("OpenWebUI", "OWU synchronization paused: ${error.javaClass.simpleName}") }
                }
            }
        }
        scope.launch { socket.interactions.collect { request -> scope.launch { answerInteraction(request) } } }
    }
    fun provider(name: String, baseUrl: String): LlmProvider = OpenWebUiProvider(name, baseUrl, this)
    internal suspend fun connection(baseUrl: String, key: String): OwuApi {
        api?.takeIf { it.token == key && it.endpoint == OwuEndpoint.parse(baseUrl) }?.let { return it }
        val connected = OwuApi(OwuEndpoint.parse(baseUrl.ifBlank { OwuEndpoint.LOCAL }), key)
        val user = connected.user()
        api = connected; identity = connected.endpoint.root + "|" + user.string("id")
        if (!socket.connected.value) socket.connect(OwuSession(connected.endpoint, key, user))
        return connected
    }
    internal fun bindChat(local: String, remote: String) { chatIds[local] = remote; saveIndex() }
    internal fun remoteChat(local: String): String? = chatIds[local]
    internal fun bindMessage(chat: String, local: String, remote: String) { messageIds["$chat|$local"] = remote; saveIndex() }
    internal fun remoteMessage(chat: String, local: String): String = messageIds["$chat|$local"] ?: local
    private fun localChat(remote: String): String = chatIds.entries.firstOrNull { it.value == remote }?.key
        ?: stable("chat:$remote").also { bindChat(it, remote) }
    internal fun localMessage(chat: String, remote: String): String = messageIds.entries.firstOrNull { it.key.startsWith("$chat|") && it.value == remote }?.key?.substringAfter('|')
        ?: stable("message:$chat:$remote").also { bindMessage(chat, it, remote) }
    private fun stable(value: String): String = UUID.nameUUIDFromBytes(("$identity|$value").toByteArray()).toString()
    private fun saveIndex() { indexPrefs.edit().putString(identity + ":chats", wireJson.encodeToString(chatIds.toMap()))
        .putString(identity + ":messages", wireJson.encodeToString(messageIds.toMap())).apply() }
    private suspend fun refreshModels(client: OwuApi, provider: String) {
        val models = client.models().toMutableList()
        runCatching { client.machines() }.getOrDefault(emptyList()).forEach { machine ->
            models += runCatching { client.models(machine.id) }.getOrDefault(emptyList())
        }
        val unique = models.distinctBy { it.id }
        val ids = unique.map { "$OPEN_WEB_UI_ID:${it.id}" }
        settings.saveAvailableModels(provider, ids)
        settings.setEnabledModels(settings.enabledModels.value + ids)
        settings.saveModelAliases(settings.modelAliases.value + unique.associate { "$OPEN_WEB_UI_ID:${it.id}" to it.name })
        if (settings.selectedModel.value == com.newoether.agora.util.Constants.EXAMPLE_MODEL_ID && ids.isNotEmpty()) settings.setSelectedModel(ids.first())
    }
    suspend fun refreshChats() {
        val client = api ?: return
        val rows = mutableListOf<OwuChoice>()
        for (page in 1..20) { val next = client.chats(page); if (next.isEmpty()) break; rows += next }
        val remoteActive = linkedSetOf<String>()
        for (row in rows.distinctBy { it.id }) {
            val local = localChat(row.id)
            if (row.raw.flag("active")) remoteActive += local
            if (local in owned) continue
            val cached = remoteChats[local]
            if (cached != null && cached.raw["updated_at"] == row.raw["updated_at"] && !row.raw.flag("active") && !row.raw.flag("pending_approval")) continue
            val chat = client.chat(row.id)
            if (client !== api) return
            remoteChats[local] = chat
            if (chat.active) remoteActive += local
            project(local, chat)
            pendingCalls(chat.messages[chat.currentId] ?: JsonObject(emptyMap())).forEach { call ->
                handlePending(local, chat, call)
            }
        }
        mutableActive.value = remoteActive + owned
    }
    internal suspend fun project(local: String, remote: OwuChat) {
        if (local in owned) return
        val root = stable("run:$local")
        val stamp = (remote.raw["updated_at"] as? JsonPrimitive)?.longOrNull?.times(1000) ?: System.currentTimeMillis()
        val old = conversations.getConversation(local)
        val nativeMessages = remote.messages.map { (id, raw) ->
            val localId = localMessage(local, id)
            val previous = conversations.getMessage(localId)
            val model = agoraMessage(raw)
            val segments = model.segments.orEmpty() + MessageSegment("answer", model.text)
            (previous ?: MessageEntity(id = localId, conversationId = local,
                parentId = raw.string("parentId").takeIf(String::isNotBlank)?.let { localMessage(local, it) },
                text = model.text, participant = model.participant,
                timestamp = (raw["timestamp"] as? JsonPrimitive)?.longOrNull?.times(1000) ?: stamp,
                runId = root, runSequence = 0, consumedAtPass = if (model.participant == Participant.USER) 0 else null)).copy(
                text = model.text, thoughts = model.thoughts,
                status = if (raw.obj("error").isNotEmpty()) MessageStatus.ERROR else MessageStatus.SUCCESS,
                modelName = raw.string("model").takeIf(String::isNotBlank)?.let { "$OPEN_WEB_UI_ID:$it" },
                toolCallJson = wireJson.encodeToString(segments),
            )
        }.sortedWith(compareBy<MessageEntity> { it.timestamp }.thenBy { it.participant != Participant.USER }).mapIndexed { i, row ->
            if (row.runId == root) row.copy(runSequence = i.toLong()) else row
        }
        val selections = remote.branch().drop(1).associate { raw ->
            localMessage(local, raw.string("parentId")) to localMessage(local, raw.string("id"))
        }
        val conversation = (old ?: ChatEntity(local, remote.title)).copy(title = remote.title, lastUpdated = stamp, dataChangedAt = stamp,
            modelId = remote.modelId.takeIf(String::isNotBlank)?.let { "$OPEN_WEB_UI_ID:$it" },
            isPinned = remote.raw.flag("pinned"), selectedBranchesJson = wireJson.encodeToString(selections))
        val run = RunEntity(root, local, null, RunStatus.COMPLETED, null, stamp, stamp, endedAt = stamp, endReason = RunEndReason.MODEL_COMPLETED)
        conversations.importExternalConversationGraph(listOf(conversation), listOf(run), nativeMessages, replace = false)
    }
    internal suspend fun load(local: String): OwuChat? {
        val id = remoteChat(local) ?: return null
        return api?.chat(id)?.also { remoteChats[local] = it; project(local, it) }
    }
    fun open(local: String) { scope.launch { runCatching { load(local); remoteChat(local)?.let(socket::join) } } }
    fun rename(local: String, title: String) { scope.launch { remoteChat(local)?.let { api?.updateChat(it, jsonObject("title" to title.j())) } } }
    fun pin(local: String, pinned: Boolean) { scope.launch { remoteChat(local)?.let { id ->
        val remote = api?.chat(id) ?: return@launch
        if (remote.raw.flag("pinned") != pinned) api?.pin(id)
    } } }
    fun archive(local: String) { scope.launch { remoteChat(local)?.let { api?.archive(it) } } }
    fun deleteMessage(local: String?, message: String) { if (local != null) scope.launch { remoteChat(local)?.let {
        api?.json("api/v1/chats/$it/messages/${remoteMessage(local, message)}", method = "DELETE")
    } } }
    fun stop(local: String?) { if (local != null) scope.launch { remoteChat(local)?.let { api?.cancel(it) }; owned.remove(local); mutableActive.update { it - local }; load(local) } }
    private val pending = ConcurrentHashMap.newKeySet<String>()
    internal fun handlePending(local: String, chat: OwuChat, call: JsonObject) {
        val messageId = chat.currentId ?: return
        val callId = call.string("call_id").ifBlank { call.string("id") }
        if (!pending.add("${chat.id}|$messageId|$callId")) return
        scope.launch {
            try {
                val payload = runCatching { wireJson.parseToJsonElement(call.string("arguments")).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                val isQuestion = call.string("name") == "ask_user"
                val answer = if (isQuestion) ask(local, payload) else {
                    val request = askUser.open(local, "OWU 请求执行 ${call.string("name")}：\n${call.string("arguments")}", listOf("允许", "拒绝"), false, true)
                    val result = askUser.awaitAnswers(listOf(request), 240000).firstOrNull()
                    JsonPrimitive(result?.choices?.contains("允许") == true)
                }
                if (isQuestion) api?.resolve(chat.id, messageId, callId, "answer", answer.objOrEmpty().obj("answers"))
                else api?.resolve(chat.id, messageId, callId, if ((answer as? JsonPrimitive)?.booleanOrNull == true) "approve" else "reject")
            } finally { pending.remove("${chat.id}|$messageId|$callId") }
        }
    }
    private fun JsonElement.objOrEmpty() = this as? JsonObject ?: JsonObject(emptyMap())
    private suspend fun answerInteraction(interaction: OwuInteraction) {
        val remote = interaction.payload.string("chat_id")
        val local = chatIds.entries.firstOrNull { it.value == remote }?.key ?: owned.firstOrNull().orEmpty()
        val answer = if (interaction.kind == "request:user_input") ask(local, interaction.payload) else {
            val request = askUser.open(local, interaction.payload.obj("tool_call").string("name").ifBlank { interaction.payload.string("message") }, listOf("允许", "拒绝"), false, true)
            JsonPrimitive(askUser.awaitAnswers(listOf(request), 240000).firstOrNull()?.choices?.contains("允许") == true)
        }
        interaction.respond(answer)
    }
    private suspend fun ask(local: String, payload: JsonObject): JsonObject {
        val questions = payload.array("questions").mapNotNull { it as? JsonObject }
        val set = if (questions.size > 1) askUser.newSetId() else null
        val requests = questions.map { q -> askUser.open(local, q.string("question").ifBlank { q.string("title") },
            q.array("options").map { if (it is JsonObject) it.string("label") else contentText(it) }, false, true, set) }
        val answers = askUser.awaitAnswers(requests, 240000)
        return jsonObject("status" to "answered".j(), "answers" to JsonObject(questions.mapIndexed { i, q ->
            q.string("id").ifBlank { q.string("header") } to (answers.getOrNull(i)?.let { answer ->
                if (!answer.text.isNullOrBlank()) jsonObject("type" to "other".j(), "text" to answer.text.j())
                else jsonObject("type" to "option".j(), "label" to answer.choices.joinToString(", ").j())
            } ?: JsonObject(emptyMap()))
        }.toMap()))
    }
}
