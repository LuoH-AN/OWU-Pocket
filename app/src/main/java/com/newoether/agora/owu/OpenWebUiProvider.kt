package com.newoether.agora.owu

import com.newoether.agora.api.*
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import java.util.UUID

/** Native Agora generation delegates the entire run and tools to OWU, not a model relay. */
class OpenWebUiProvider(
    override val name: String,
    override val defaultBaseUrl: String,
    private val bridge: OpenWebUiBridge,
) : LlmProvider {
    override val nativeTextParsingAuthoritative: Boolean = true
    override suspend fun fetchModels(apiKey: String, baseUrl: String?): List<String> {
        // Validate API-key access through the model endpoint before requesting a human session.
        if (apiKey.isNotBlank()) bridge.discovery(baseUrl ?: defaultBaseUrl, apiKey).models()
        val client = bridge.connection(baseUrl ?: defaultBaseUrl, apiKey, interactive = true)
        return client.models().filter { it.availableForMachine("") }.map { it.id }.distinct()
    }
    suspend fun saveGeneratedTitle(local: String, title: String) {
        val client = bridge.api ?: return
        if (bridge.messageSync.isTemporary(local)) return
        val remote = bridge.remoteChat(local) ?: return
        if (bridge.conversations.getConversation(local)?.title != title) return
        val updated = client.updateChat(remote, jsonObject("title" to title.j()))
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        bridge.rememberChat(local, updated)
    }
    override fun generateResponse(messages: List<ChatMessage>, config: ProviderConfig): Flow<StreamEvent> {
        val expectedAccount = bridge.account.value
        fun requireRequestAccount() {
            expectedAccount?.let { expected ->
                check(bridge.account.value?.let { it.id == expected.id && it.server == expected.server } == true) { "OpenWebUI 连接已切换" }
            }
            check(!bridge.media.busy.value) { "请等待媒体生成或保存完成后发送消息" }
            config.conversationId?.let(bridge::requireChatAccount)
        }
        if (config.responseMessageId?.startsWith(ModelConstants.COMPACT_MSG_PREFIX) == true) {
            return flow {
                val client = bridge.connection(config.baseUrl ?: defaultBaseUrl, config.apiKey, interactive = true)
                requireRequestAccount()
                val local = checkNotNull(config.conversationId) { "OpenWebUI 压缩请求缺少会话" }
                val remote = checkNotNull(bridge.remoteChat(local)) { "请先将此会话同步到 OpenWebUI，再压缩上下文" }
                emit(StreamEvent.TextChunk(client.compactSummary(remote, config.modelId)))
            }.flowOn(Dispatchers.IO)
        }
        if (config.responseMessageId == null) {
            val endpoint = OwuEndpoint.parse(config.baseUrl ?: defaultBaseUrl)
            return flow {
                val client = bridge.connection(endpoint.root, config.apiKey, interactive = true)
                requireRequestAccount()
                emitAll(com.newoether.agora.api.openai.CustomOpenAiProvider(name, endpoint.url("api"))
                    .generateResponse(messages, config.copy(apiKey = client.token,
                        baseUrl = endpoint.url("api"), responsesApiEnabled = false)))
            }.flowOn(Dispatchers.IO)
        }
        return channelFlow {
        val client = bridge.connection(config.baseUrl ?: defaultBaseUrl, config.apiKey, interactive = true)
                requireRequestAccount()
        val resolved = config.requestResolver?.resolve(messages, config)
        val input = (resolved?.messages ?: messages).map { message ->
            if (message.participant == Participant.USER) {
                val original = bridge.conversations.getMessage(message.id)?.text ?: message.text
                message.copy(text = plainOwuUserText(original))
            } else message
        }
        val local = config.conversationId ?: "owu-task-${UUID.randomUUID()}"
        bridge.requireChatAccount(local)
        val promptId = config.conversationId?.let { bridge.conversations.getConversation(it)?.systemPromptId } ?: bridge.settings.activeSystemPromptId.value
        var variables = promptId?.let { bridge.promptRecords[it] }?.obj("data")?.obj("agora_variables") ?: JsonObject(emptyMap())
        val sourcePrompt = resolved?.systemPrompt ?: config.systemPrompt
        val missing = sourcePrompt?.let(::owuPromptInputs).orEmpty().filter { it !in variables }
        if (missing.isNotEmpty()) {
            val set = if (missing.size > 1) bridge.askUser.newSetId() else null
            val requests = missing.map { key -> bridge.askUser.open(local, "提示词变量：$key", emptyList(), false, true, set) }
            try {
                val answers = bridge.askUser.awaitAnswers(requests, 240000)
                check(client === bridge.api) { "OpenWebUI 连接已切换" }
                check(answers.size == missing.size && answers.all { it.answered }) { "提示词变量尚未填写" }
                variables = JsonObject(variables + missing.mapIndexed { index, key -> key to answers[index].text.orEmpty().j() }.toMap())
            } finally { requests.forEach { bridge.askUser.abandon(it.id) } }
        }
        val systemPrompt = sourcePrompt?.let { renderOwuPrompt(it, bridge.account.value, variables) }
        val responseId = config.responseMessageId ?: UUID.randomUUID().toString()
        val user = input.lastOrNull { it.participant == Participant.USER } ?: error("OpenWebUI 请求需要用户消息")
        val temporary = bridge.messageSync.isTemporary(local)
        val sid = bridge.socket.sessionId() ?: error("无法建立 OpenWebUI 实时连接，请检查服务和 WebSocket 设置")
        var chat = bridge.remoteChat(local)?.let { if (temporary) bridge.remoteChats[local] else client.chat(it) }
        val execution = chat?.let { OwuExecutionSettings.fromChat(it.raw.obj("chat"), bridge.userSettings.obj("ui")) }
            ?: bridge.executionSettings(local)
        val machine = execution.machineId
        val requestModels = bridge.messageSync.requestModels(local, config.modelId)
        val requestModel = requestModels.first()
        val availableModels = client.models(machine, chat?.id.takeUnless { temporary }, execution.directory.takeIf { chat == null }.orEmpty())
        check(requestModels.all { requested -> availableModels.any { it.id == requested && it.availableForMachine(machine) } }) { "此模型在当前终端和工作目录中不可用，请重新选择模型" }
        val initialParams = bridge.generationParams(local)
        if (chat == null && temporary) {
            val id = "temporary:$sid:$local"
            chat = OwuChat.parse(jsonObject("id" to id.j(), "title" to "Temporary chat".j(), "chat" to JsonObject(execution.patch() + mapOf(
                "models" to JsonArray(requestModels.map(String::j)), "params" to initialParams,
                "history" to jsonObject("currentId" to JsonNull, "messages" to JsonObject(emptyMap()))))))
            bridge.bindChat(local, id)
        }
        if (chat == null) {
            chat = client.createChat(requestModel, machine)
            bridge.bindChat(local, chat.id)
            if (machine.isNotBlank() && execution.directory.isNotBlank()) {
                val location = client.setMachineDirectory(machine, execution.directory, chat!!.id)
                check(location.cwd.isNotBlank()) { "OpenWebUI 未确认工作目录" }
            }
            chat = client.updateChat(chat!!.id, JsonObject(execution.patch() + ("params" to initialParams)))
            // Forks and restored native transcripts keep their context when they first reach OWU.
            val previous = input.filter { it.id != user.id && it.participant in setOf(Participant.USER, Participant.MODEL) }
            if (previous.isNotEmpty()) {
                val history = previous.associate { message ->
                    bridge.bindMessage(local, message.id, message.id)
                    message.id to jsonObject("id" to message.id.j(), "role" to (if (message.participant == Participant.USER) "user" else "assistant").j(),
                        "content" to message.text.j(), "parentId" to (message.parentId?.takeIf { id -> previous.any { it.id == id } }?.j() ?: JsonNull),
                        "done" to JsonPrimitive(true), "timestamp" to JsonPrimitive(message.timestamp / 1000))
                }
                chat = client.updateChat(chat!!.id, jsonObject("history" to jsonObject("messages" to JsonObject(history),
                    "currentId" to previous.last().id.j())))
            }
            bridge.conversations.getConversation(local)?.title?.takeIf { it.isNotBlank() }?.let {
                chat = client.updateChat(chat!!.id, jsonObject("title" to it.j()))
            }
        }
        if (!temporary && chat!!.raw.obj("chat").array("models") != JsonArray(requestModels.map(String::j))) {
            chat = client.updateChat(chat!!.id, JsonObject(execution.patch(chat!!.raw.obj("chat").array("files")) +
                ("models" to JsonArray(requestModels.map(String::j)))))
        }
        val contextPatch = owuContextPatch(chat!!.raw.obj("chat"), config.remoteContextBudget, config.remoteCompactPercent)
        if (!temporary && contextPatch.isNotEmpty()) chat = client.updateChat(chat!!.id, contextPatch)
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        val remoteChat = checkNotNull(chat)
        bridge.rememberChat(local, remoteChat)
        val serverUserId = bridge.remoteMessage(local, user.id)
        val regenerationSource = if (serverUserId in remoteChat.messages) {
            remoteChat.branch().lastOrNull { it.string("role") == "assistant" && it.string("parentId") == serverUserId }
                ?: remoteChat.messages.values.lastOrNull { it.string("role") == "assistant" && it.string("parentId") == serverUserId && it.string("model") == requestModel }
        } else null
        bridge.bindMessage(local, user.id, serverUserId)
        val responses = requestModels.mapIndexed { index, model -> model to if (index == 0) responseId else UUID.randomUUID().toString() }
        responses.forEach { (_, id) -> bridge.bindMessage(local, id, id) }
        val files = remoteChat.raw.obj("chat").array("files").toMutableList()
        for (path in user.images) bridge.uploadImage(client, path)?.let(files::add)
        user.attachmentMeta?.items.orEmpty().filter { it.type != "image" }.forEach { item ->
            item.originalUri?.let { bridge.uploadFile(client, it, item.mimeType, item.fileName)?.let(files::add) }
        }
        val serverMessage = jsonObject("id" to serverUserId.j(), "role" to "user".j(), "content" to user.text.j(),
            "parentId" to (user.parentId?.let { bridge.remoteMessage(local, it).j() } ?: JsonNull),
            "timestamp" to JsonPrimitive(System.currentTimeMillis() / 1000), "files" to JsonArray(files), "models" to JsonArray(requestModels.map(String::j)))
        if (!temporary) bridge.socket.join(remoteChat.id)
        val stored = remoteChat.raw.obj("chat")
        val preferredTools = (stored["tool_ids"] as? JsonArray) ?: bridge.userSettings.obj("ui").array("tool_ids")
        val toolIds = execution.toolIds?.map(String::j) ?: preferredTools
        val body = JsonObject(buildMap {
            put("model", requestModel.j()); put("stream", JsonPrimitive(true)); put("chat_id", remoteChat.id.j())
            put("id", responseId.j()); put("session_id", sid.j()); put("user_message", serverMessage)
            regenerationSource?.string("id")?.takeIf(String::isNotBlank)?.let { put("regeneration_message_id", it.j()) }
            put("parent_id", user.parentId?.let { bridge.remoteMessage(local, it).j() } ?: JsonNull)
            put("message_ids", JsonArray(responses.map { (model, id) -> jsonObject("model_id" to model.j(), "message_id" to id.j()) }))
            put("machine_id", machine.j())
            if (machine.isNotBlank() && execution.directory.isNotBlank()) put("machine_cwd", execution.directory.j())
            put("files", JsonArray(files)); put("tool_ids", JsonArray(toolIds))
            put("features", JsonObject(stored.obj("features") + config.remoteFeatures.orEmpty()))
            put("background_tasks", jsonObject("title_generation" to JsonPrimitive(false),
                "tags_generation" to (bridge.userSettings.obj("ui")["autoTags"] ?: JsonPrimitive(true)),
                "follow_up_generation" to (bridge.userSettings.obj("ui")["autoFollowUps"] ?: JsonPrimitive(true))))
            (execution.filterIds?.let { JsonArray(it.map(String::j)) } ?: stored["filter_ids"])?.let { put("filter_ids", it) }
            (execution.skillIds?.let { JsonArray(it.map(String::j)) } ?: stored["skill_ids"])?.let { put("skill_ids", it) }
            put("params", JsonObject(owuContextParams(stored.obj("params"), config.remoteContextBudget, config.remoteCompactPercent) + buildMap {
                config.temperature?.let { put("temperature", JsonPrimitive(it)) }
                config.maxTokens?.let { put("max_tokens", JsonPrimitive(it)) }
                config.topP?.let { put("top_p", JsonPrimitive(it)) }
                config.frequencyPenalty?.let { put("frequency_penalty", JsonPrimitive(it)) }
                config.presencePenalty?.let { put("presence_penalty", JsonPrimitive(it)) }
            }))
            put("messages", JsonArray(buildList {
                systemPrompt?.takeIf(String::isNotBlank)?.let { add(jsonObject("role" to "system".j(), "content" to it.j())) }
                bridge.appContexts[local]?.values?.takeIf { it.isNotEmpty() }?.let { contexts ->
                    add(jsonObject("role" to "system".j(), "content" to ("MCP App context:\n" + JsonArray(contexts.toList()).toString()).j()))
                }
                addAll(input.map { msg -> jsonObject("role" to (if (msg.participant == Participant.USER) "user" else "assistant").j(), "content" to msg.text.j()) })
            }))
        })
        val done = CompletableDeferred<Unit>()
        var text = ""; var thought = ""
        var receipt = false
        val snapshots = java.util.concurrent.ConcurrentHashMap<String, JsonObject>()
        val finished = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        var temporaryHistory = remoteChat.messages + (serverUserId to serverMessage) + responses.associate { (model, id) ->
            id to jsonObject("id" to id.j(), "role" to "assistant".j(), "parentId" to serverUserId.j(), "model" to model.j(),
                "timestamp" to JsonPrimitive(System.currentTimeMillis() / 1000), "content" to "".j(), "done" to JsonPrimitive(false))
        }
        fun publishSnapshots() {
            val history = temporaryHistory.mapValues { (id, raw) -> JsonObject(raw + snapshots[id].orEmpty()) }
            bridge.messageSync.publish(local, remoteChat.copy(messages = history, currentId = responseId))
        }
        suspend fun snapshot(id: String, update: JsonObject) {
            if (client !== bridge.api) { done.completeExceptionally(IllegalStateException("OpenWebUI 连接已切换")); return }
            val raw = snapshots.compute(id) { _, old -> mergeOwuSnapshot(old ?: JsonObject(emptyMap()), update) }!!
            val errorText = owuErrorText(raw["error"])
            if ((raw.flag("done") && pendingCalls(raw).isEmpty()) || errorText.isNotBlank()) finished += id
            publishSnapshots()
            if (id != responseId) { if (finished.size == responses.size) done.complete(Unit); return }
            errorText.takeIf(String::isNotBlank)?.let { error(it) }
            val segments = owuSegments(raw)
            text = segments.filter { it.type == "answer" }.joinToString("\n") { it.content }
            thought = segments.filter { it.type == "thought" }.joinToString("\n") { it.content }
            send(StreamEvent.SegmentsSnapshot(segments, raw.flag("done")))
            owuCitations(raw).forEach { send(StreamEvent.CitationUpdate(it)) }
            val pending = pendingCalls(raw)
            if (pending.isNotEmpty()) bridge.handlePending(local, remoteChat.copy(currentId = responseId), pending.first())
            if (finished.size == responses.size) done.complete(Unit)
        }
        bridge.owned += local
        val events = launch {
            bridge.socket.events.collect { envelope ->
                val id = envelope.string("message_id")
                if (envelope.string("chat_id") != remoteChat.id || responses.none { it.second == id }) return@collect
                val event = envelope.obj("data")
                val payload = event["data"] as? JsonObject ?: JsonObject(emptyMap())
                when (event.string("type")) {
                    "chat:completion", "response:completion" -> snapshot(id, payload)
                    "embeds" -> snapshot(id, jsonObject("embeds" to JsonArray((snapshots[id]?.array("embeds").orEmpty() + payload.array("embeds")).distinct())))
                    "chat:message:error" -> snapshot(id, jsonObject("error" to (payload["error"] ?: payload), "done" to JsonPrimitive(true)))
                    "chat:runs:cancel" -> done.complete(Unit)
                }
            }
        }
        val poll = launch {
            var failures = 0
            while (isActive && !done.isCompleted) {
                delay(2000)
                try {
                    if (temporary) {
                        val state = client.json("api/v1/chats/${remoteChat.id}/runs/resume", jsonObject("session_id" to (bridge.socket.sessionId() ?: error("OpenWebUI 实时连接已断开")).j())).jsonObject
                        state.array("streams").mapNotNull { it as? JsonObject }.forEach { stream ->
                            val id = stream.string("message_id")
                            if (responses.any { it.second == id }) snapshot(id, stream)
                        }
                        if (state.array("run_ids").isEmpty() && receipt) {
                            responses.forEach { (_, id) -> snapshots[id]?.let { snapshot(id, JsonObject(it + ("done" to JsonPrimitive(true)))) } }
                            check(finished.size == responses.size) { "OpenWebUI 临时回答已结束，但未收到完整结果" }
                        }
                    } else {
                        val latest = client.chat(remoteChat.id)
                        responses.forEach { (_, id) -> latest.messages[id]?.let { snapshot(id, if (!latest.active) JsonObject(it + ("done" to JsonPrimitive(true))) else it) } }
                    }
                    failures = 0
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { if (++failures >= 5) done.completeExceptionally(error) }
            }
        }
        var completed = false
        try {
            client.completion(body).collect { frame ->
                if (frame.containsKey("run_ids")) { receipt = true; if (frame.array("run_ids").isEmpty()) done.complete(Unit) }
                else {
                    val delta = parseStreamDelta(frame)
                    delta.error?.let { error(it) }
                    if (delta.content.isNotEmpty()) { text += delta.content; send(StreamEvent.TextChunk(delta.content)) }
                    if (delta.thought.isNotEmpty()) { thought += delta.thought; send(StreamEvent.ThoughtChunk(delta.thought)) }
                    if (delta.done) { finished += responseId; if (finished.size == responses.size) done.complete(Unit) }
                }
            }
            check(receipt || done.isCompleted) { "OpenWebUI 未确认接收请求" }
            done.await(); completed = true
        } finally {
            events.cancel(); poll.cancel()
            if (temporary && client === bridge.api) {
                val history = temporaryHistory.mapValues { (id, raw) -> JsonObject(raw + snapshots[id].orEmpty()) }
                bridge.messageSync.remember(local, remoteChat.copy(messages = history, currentId = responseId))
            }
            bridge.owned -= local
            if (!completed && receipt) withContext(NonCancellable) { runCatching { client.cancel(remoteChat.id) } }
            bridge.scope.launch {
                while (bridge.conversations.getLiveRun(local) != null) delay(500)
                if (client === bridge.api) {
                    runCatching {
                        bridge.load(local)
                        bridge.messageSync.snapshots.update { it - local }
                    }.onFailure { OwuDiagnostics.error("MESSAGE SYNC", it) }
                }
            }
        }
        }.flowOn(Dispatchers.IO)
    }
}
