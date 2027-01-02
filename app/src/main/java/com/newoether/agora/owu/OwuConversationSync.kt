package com.newoether.agora.owu

import android.content.Context
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.model.ModelId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

/** Message selections are chat history; /view belongs to the viewer's panel layout. */
class OwuConversationSync(private val context: Context, private val bridge: OpenWebUiBridge) {
    private val prefs = context.getSharedPreferences("owu-message-sync", Context.MODE_PRIVATE)
    private val writes = ConcurrentHashMap<String, Mutex>()
    private val temporaryIds = ConcurrentHashMap.newKeySet<String>()
    private val capturedModels = ConcurrentHashMap<String, List<String>>()
    val temporary = MutableStateFlow(false)
    val revision = MutableStateFlow(0L)
    val snapshots = MutableStateFlow<Map<String, OwuChat>>(emptyMap())
    private var abandoned = ConcurrentHashMap.newKeySet<String>()
    private fun key(local: String?) = "${bridge.account.value?.server}|${bridge.account.value?.id}|models:${local ?: "new"}"
    private fun changed() { revision.update { it + 1 } }
    fun isTemporary(local: String?) = local != null && local in temporaryIds
    fun temporaryEnforced() = bridge.account.value?.role == "user" && bridge.account.value?.permissions?.obj("chat")?.flag("temporary_enforced") == true
    fun temporaryAllowed() = bridge.account.value?.role != "user" || bridge.account.value?.permissions?.obj("chat")?.get("temporary") != JsonPrimitive(false)
    fun multipleAllowed() = bridge.account.value?.role != "user" || bridge.account.value?.permissions?.obj("chat")?.get("multiple_models") != JsonPrimitive(false)
    fun ratingAllowed() = bridge.account.value?.role != "user" || bridge.account.value?.permissions?.obj("chat")?.get("rate_response") != JsonPrimitive(false)
    fun captureNewChat(local: String) {
        capturedModels[local] = selectedModels(null)
        if (temporary.value || temporaryEnforced()) {
            temporaryIds += local
            prefs.edit().putStringSet("temporary-projections", temporaryIds.toSet()).apply()
            changed()
        }
    }
    suspend fun removePreviousSessions() {
        val stale = prefs.getStringSet("temporary-projections", emptySet()).orEmpty().toSet()
        stale.forEach { bridge.conversations.deleteConversation(it) }
        prefs.edit().remove("temporary-projections").apply()
    }
    fun accountChanged() {
        bridge.appContexts.clear()
        temporary.value = false
        capturedModels.clear()
        snapshots.value = emptyMap()
        temporaryIds.toList().forEach(::leave)
        changed()
    }
    fun leave(local: String?) {
        if (!isTemporary(local) || !abandoned.add(local!!)) return
        val client = bridge.api
        val id = bridge.remoteChat(local)
        bridge.scope.launch {
            try {
                if (client != null && id != null) runCatching { client.cancel(id) }
                while (local in bridge.owned || bridge.conversations.getLiveRun(local) != null) delay(500)
                bridge.conversations.deleteConversation(local)
                bridge.remoteChats.remove(local)
                bridge.appContexts.remove(local)
                snapshots.update { it - local }
                temporaryIds -= local
                prefs.edit().putStringSet("temporary-projections", temporaryIds.toSet()).apply()
                changed()
            } finally { abandoned -= local }
        }
    }
    fun followUpPrompts(local: String, message: String): List<String> {
        val chat = snapshots.value[local] ?: return emptyList()
        val remote = bridge.remoteMessage(local, message)
        if (remote != chat.currentId) return emptyList()
        return chat.messages[remote]?.array("followUps").orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
    }
    fun selectedModels(local: String?): List<String> {
        val stored = local?.let { bridge.remoteChats[it] }?.raw?.obj("chat")?.array("models")
        return stored?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotEmpty() }
            ?: capturedModels[local ?: "new"]?.takeIf { it.isNotEmpty() }
            ?: prefs.getString(key(local), null)?.let { runCatching { wireJson.parseToJsonElement(it).jsonArray.map { model -> model.jsonPrimitive.content } }.getOrNull() }
            ?: emptyList()
    }
    suspend fun saveModels(local: String?, values: List<String>) {
        val models = values.map { ModelId.parse(it).modelName }.distinct()
        require(models.isNotEmpty()) { "请选择回答模型" }
        check(models.size == 1 || multipleAllowed()) { "此账户不允许多个模型同时回答" }
        require(owuModelSelectionCompatible(models)) { context.getString(R.string.owu_agent_single_only) }
        if (local != null) {
            val client = checkNotNull(bridge.api) { "请先连接 OpenWebUI" }
            check(local !in bridge.owned && bridge.conversations.getLiveRun(local) == null) { "请等待回答完成" }
            writes.getOrPut(local) { Mutex() }.withLock {
                val id = bridge.remoteChat(local)
                if (id != null && !isTemporary(local)) {
                    val updated = client.updateChat(id, jsonObject("models" to JsonArray(models.map(String::j))))
                    check(client === bridge.api) { "OpenWebUI 连接已切换" }
                    bridge.rememberChat(local, updated)
                } else bridge.remoteChats[local]?.let { chat ->
                    remember(local, chat.copy(raw = JsonObject(chat.raw + ("chat" to JsonObject(chat.raw.obj("chat") + ("models" to JsonArray(models.map(String::j))))))))
                }
            }
        }
        capturedModels[local ?: "new"] = models
        prefs.edit().putString(key(local), JsonArray(models.map(String::j)).toString()).apply()
        changed()
    }
    fun comparison(local: String): OwuComparisonSettings =
        prefs.getString(key(local) + ":comparison", null)?.let { runCatching { wireJson.decodeFromString<OwuComparisonSettings>(it) }.getOrNull() } ?: OwuComparisonSettings()
    fun saveComparison(local: String, value: OwuComparisonSettings) {
        prefs.edit().putString(key(local) + ":comparison", wireJson.encodeToString(value)).apply()
    }
    fun requestModels(local: String, primary: String): List<String> {
        val selected = selectedModels(local)
        return (if (selected.isEmpty()) listOf(primary) else if (primary in selected) listOf(primary) + selected.filter { it != primary } else selected).distinct().also {
            check(it.size == 1 || multipleAllowed()) { "此账户不允许多个模型同时回答" }
            require(owuModelSelectionCompatible(it)) { context.getString(R.string.owu_agent_single_only) }
        }
    }
    fun remember(local: String, chat: OwuChat) {
        bridge.rememberChat(local, chat)
        changed()
    }
    fun publish(local: String, chat: OwuChat) { snapshots.update { it + (local to chat) }; changed() }
    suspend fun selectBranch(local: String, target: String, selected: Map<String?, String>) = writes.getOrPut(local) { Mutex() }.withLock {
        val client = checkNotNull(bridge.api) { "请先连接 OpenWebUI" }
        val id = bridge.remoteChat(local) ?: return@withLock
        check(local !in bridge.owned && bridge.conversations.getLiveRun(local) == null) { "请等待回答完成" }
        val chat = if (isTemporary(local)) checkNotNull(bridge.remoteChats[local]) else client.chat(id)
        var leaf = bridge.remoteMessage(local, target)
        check(leaf in chat.messages) { "此消息尚未同步到 OpenWebUI" }
        val seen = mutableSetOf<String>()
        while (seen.add(leaf)) {
            val children = chat.messages.filterValues { it.string("parentId") == leaf }
            if (children.isEmpty()) break
            val preferred = selected[bridge.localMessage(local, leaf)]?.let { bridge.remoteMessage(local, it) }
            leaf = preferred?.takeIf { it in children } ?: children.entries.maxWithOrNull(compareBy<Map.Entry<String, JsonObject>> {
                (it.value["timestamp"] as? JsonPrimitive)?.longOrNull ?: 0L
            }.thenBy { it.key })!!.key
        }
        val updated = if (isTemporary(local)) chat.copy(currentId = leaf) else client.updateChat(id,
            jsonObject("history" to jsonObject("currentId" to leaf.j())))
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        check(updated.currentId == leaf) { "OpenWebUI 未确认分支选择" }
        remember(local, updated)
    }
    suspend fun editAssistant(local: String, message: String, content: String): Boolean = writes.getOrPut(local) { Mutex() }.withLock {
        val client = checkNotNull(bridge.api) { "请先连接 OpenWebUI" }
        val id = bridge.remoteChat(local) ?: return@withLock false
        check(local !in bridge.owned && bridge.conversations.getLiveRun(local) == null) { "请等待回答完成" }
        val remote = bridge.remoteMessage(local, message)
        val chat = if (isTemporary(local)) checkNotNull(bridge.remoteChats[local]) else client.chat(id)
        check(chat.messages[remote]?.string("role") == "assistant") { "此消息尚未同步到 OpenWebUI" }
        val newId = UUID.randomUUID().toString()
        val source = chat.messages.getValue(remote)
        val output = source.array("output").filterNot { (it as? JsonObject)?.string("type") == "message" } +
            jsonObject("id" to newId.j(), "type" to "message".j(), "role" to "assistant".j(), "status" to "completed".j(),
                "content" to JsonArray(listOf(jsonObject("type" to "output_text".j(), "text" to content.j()))))
        val edited = JsonObject(source - "annotation" - "feedbackId" + mapOf("id" to newId.j(), "content" to content.j(),
            "output" to JsonArray(output), "childrenIds" to JsonArray(emptyList()), "done" to JsonPrimitive(true),
            "timestamp" to JsonPrimitive(System.currentTimeMillis() / 1000)))
        val updated = if (isTemporary(local)) chat.copy(messages = chat.messages + (newId to edited), currentId = newId)
        else client.updateChat(id, jsonObject("history" to jsonObject("messages" to jsonObject(newId to edited), "currentId" to newId.j())))
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        remember(local, updated)
        bridge.project(local, updated)
        return@withLock true
    }
    /** Files returned by generation already belong to OWU; persist them on the selected branch. */
    internal suspend fun appendMedia(local: String, prompt: String, model: String, files: List<JsonObject>,
        userId: String, answerId: String) = writes.getOrPut(local) { Mutex() }.withLock {
        bridge.requireChatAccount(local)
        val client = checkNotNull(bridge.api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(bridge.remoteChat(local)) { "请先在此聊天发送一条消息" }
        check(local !in bridge.owned && bridge.conversations.getLiveRun(local) == null) { "请等待回答完成后保存媒体" }
        val chat = if (isTemporary(local)) checkNotNull(bridge.remoteChats[local]) else client.chat(id)
        check(chat.writable && !chat.active) { "请等待聊天结束，或选择可编辑的聊天" }
        // Stable IDs allow saving to be retried after a lost HTTP response without another generation.
        if (answerId in chat.messages) { remember(local, chat); bridge.project(local, chat); return@withLock }
        val parent = chat.currentId
        val stamp = JsonPrimitive(System.currentTimeMillis() / 1000)
        val input = jsonObject("id" to userId.j(), "role" to "user".j(), "content" to prompt.j(), "timestamp" to stamp,
            "parentId" to parent?.j(), "childrenIds" to JsonArray(listOf(answerId.j())), "models" to chat.raw.obj("chat").array("models"))
        val answer = jsonObject("id" to answerId.j(), "role" to "assistant".j(), "content" to "".j(), "model" to model.j(),
            "timestamp" to stamp, "parentId" to userId.j(), "childrenIds" to JsonArray(emptyList()), "done" to JsonPrimitive(true),
            "files" to JsonArray(files))
        val patch = linkedMapOf(userId to input, answerId to answer)
        parent?.let { key -> chat.messages[key]?.let { source -> patch[key] = JsonObject(source +
            ("childrenIds" to JsonArray((source.array("childrenIds") + userId.j()).distinct()))) } }
        val updated = if (isTemporary(local)) chat.copy(messages = chat.messages + patch, currentId = answerId)
        else client.updateChat(id, jsonObject("history" to jsonObject("messages" to JsonObject(patch), "currentId" to answerId.j())))
        check(client === bridge.api) { "OpenWebUI 账户连接已切换" }
        remember(local, updated)
        bridge.project(local, updated)
    }
    fun markRead(local: String) {
        if (isTemporary(local)) return
        bridge.remoteChat(local)?.let { bridge.socket.markRead(it) }
    }
    suspend fun markUnread(local: String) {
        val client = checkNotNull(bridge.api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(bridge.remoteChat(local)) { "请先将会话保存到 OpenWebUI" }
        check(!isTemporary(local)) { "临时聊天没有未读记录" }
        client.json("api/v1/chats/$id/unread", JsonObject(emptyMap()))
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        bridge.conversations.setConversationUnreadGeneration(local, true)
    }
    fun message(local: String, id: String) = (snapshots.value[local] ?: bridge.remoteChats[local])?.messages?.get(bridge.remoteMessage(local, id))
    internal val autosave get() = bridge.autosave
    fun saveFeedback(local: String, message: String, rating: Int, comment: String, report: (String) -> Unit) {
        bridge.autosave.submit(local, "feedback:$message", report) { feedback(local, message, rating, comment) }
    }
    suspend fun feedback(local: String, message: String, rating: Int, comment: String) = writes.getOrPut(local) { Mutex() }.withLock {
        check(ratingAllowed()) { "此账户不允许评价回答" }
        check(!isTemporary(local)) { "临时聊天不保存反馈" }
        val client = checkNotNull(bridge.api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(bridge.remoteChat(local)) { "请先将会话保存到 OpenWebUI" }
        val chat = client.chat(id)
        val remote = bridge.remoteMessage(local, message)
        val raw = checkNotNull(chat.messages[remote]) { "此消息尚未同步到 OpenWebUI" }
        check(raw.string("role") == "assistant" && raw.flag("done")) { "请等待回答完成" }
        val annotation = JsonObject(raw.obj("annotation") + ("rating" to JsonPrimitive(rating)) + ("comment" to comment.j()))
        val siblings = chat.messages.values.filter { it.string("parentId") == raw.string("parentId") && it.string("role") == "assistant" && it.string("id") != remote }
        val data = JsonObject(annotation + ("model_id" to raw.string("selectedModelId").ifBlank { raw.string("model") }.j()) +
            ("sibling_model_ids" to JsonArray(siblings.map { it.string("selectedModelId").ifBlank { it.string("model") }.j() })))
        val body = jsonObject("type" to "rating".j(), "data" to data,
            "meta" to jsonObject("chat_id" to id.j(), "message_id" to remote.j(), "model_id" to raw.string("model").j(),
                "message_index" to JsonPrimitive(chat.branch(remote).size), "strategy" to (raw["strategy"] ?: JsonNull)),
            "snapshot" to jsonObject("chat" to chat.raw))
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        val feedbackId = raw.string("feedbackId")
        val result = client.json(if (feedbackId.isBlank()) "api/v1/evaluations/feedback" else "api/v1/evaluations/feedback/$feedbackId", body).jsonObject
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        val updatedMessage = JsonObject(raw + ("annotation" to annotation) + ("feedbackId" to result.string("id").j()))
        val updated = client.updateChat(id, jsonObject("history" to jsonObject("messages" to jsonObject(remote to updatedMessage))))
        check(client === bridge.api) { "OpenWebUI 连接已切换" }
        remember(local, updated)
    }
}

/** The deployed server only permits one agent entry, with no other models in that turn. */
internal fun owuModelSelectionCompatible(models: Collection<String>): Boolean =
    models.size <= 1 || models.none { it.removePrefix("$OPEN_WEB_UI_ID:").startsWith("agent:") }

@Serializable
data class OwuComparisonSettings(val question: String? = null, val first: String? = null, val second: String? = null, val single: Boolean = false)
