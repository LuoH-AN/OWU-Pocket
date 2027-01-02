package com.newoether.agora.owu

import com.newoether.agora.data.ConversationSettings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.util.concurrent.ConcurrentHashMap

/** Application-owned writes survive closing a picker and serialize changes to the same chat. */
class OwuSettingsAutosave(private val bridge: OpenWebUiBridge) {
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val counts = ConcurrentHashMap<String, Int>()
    val pending = MutableStateFlow<Set<String>>(emptySet())
    val errors = MutableStateFlow<Map<String, String>>(emptyMap())
    fun key(local: String?, channel: String) = "${bridge.account.value?.server}|${bridge.account.value?.id}|${local ?: "new"}|$channel"
    fun submit(local: String?, channel: String, report: (String) -> Unit, write: suspend () -> Unit) {
        val client = bridge.api
        val account = bridge.account.value
        val key = key(local, channel)
        val owner = key.substringBeforeLast('|')
        counts.compute(key) { _, n -> (n ?: 0) + 1 }
        pending.update { it + key }
        bridge.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                locks.getOrPut(owner) { Mutex() }.withLock {
                    check(client != null && client === bridge.api && account == bridge.account.value) { "OpenWebUI 连接已切换" }
                    write()
                    errors.update { it - key }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                val message = failure.message.orEmpty()
                errors.update { it + (key to message) }
                withContext(Dispatchers.Main.immediate) { report(message) }
            } finally {
                counts.compute(key) { _, n -> ((n ?: 1) - 1).takeIf { it > 0 } }
                if (counts[key] == null) pending.update { it - key }
            }
        }
    }
    suspend fun awaitIdle(local: String?) {
        val prefix = key(local, "")
        pending.first { keys -> keys.none { it.startsWith(prefix) } }
    }
    fun execution(local: String?, report: (String) -> Unit, change: (OwuExecutionSettings) -> OwuExecutionSettings) =
        submit(local, "execution", report) {
            val previous = bridge.executionSettings(local)
            val next = change(previous)
            if (next != previous) bridge.saveExecutionSettings(local, next)
            if (next.machineId != previous.machineId && (local == null || local !in bridge.owned && bridge.conversations.getLiveRun(local) == null)) {
                val available = bridge.chatModels(local).map { it.id }
                val selected = bridge.messageSync.selectedModels(local)
                val retained = selected.filter { it in available }
                if (retained != selected && available.isNotEmpty()) {
                    bridge.messageSync.saveModels(local, (retained.ifEmpty { listOf(available.first()) }).map { "${com.newoether.agora.data.OPEN_WEB_UI_ID}:$it" })
                }
            }
        }

    suspend fun generation(local: String?, values: ConversationSettings, defaults: ConversationSettings, percent: Int) {
        val client = checkNotNull(bridge.api)
        val follow = values.contextFollowServer ?: defaults.contextFollowServer ?: true
        val budget = (values.contextWindow ?: defaults.contextWindow).takeUnless { follow }
        val fields = jsonObject(
            "temperature" to ((values.temperature ?: defaults.temperature)?.let { JsonPrimitive(it) } ?: JsonNull),
            "max_tokens" to ((values.maxTokens ?: defaults.maxTokens)?.let { JsonPrimitive(it) } ?: JsonNull),
            "top_p" to ((values.topP ?: defaults.topP)?.let { JsonPrimitive(it) } ?: JsonNull),
            "frequency_penalty" to ((values.frequencyPenalty ?: defaults.frequencyPenalty)?.let { JsonPrimitive(it) } ?: JsonNull),
            "presence_penalty" to ((values.presencePenalty ?: defaults.presencePenalty)?.let { JsonPrimitive(it) } ?: JsonNull),
        )
        val id = local?.let { bridge.remoteChat(it) }
        if (id == null) {
            bridge.saveDraftGenerationParams(local, owuContextParams(fields, budget, percent))
        } else {
            val temporary = bridge.messageSync.isTemporary(local)
            val chat = if (temporary) checkNotNull(bridge.remoteChats[local]) else client.chat(id)
            val context = owuContextPatch(chat.raw.obj("chat"), budget, percent)
            val params = JsonObject((context["params"] as? JsonObject ?: chat.raw.obj("chat").obj("params")) + fields)
            val patch = JsonObject(context + ("params" to params))
            val updated = if (temporary) chat.copy(raw = JsonObject(chat.raw + ("chat" to JsonObject(chat.raw.obj("chat") + patch))))
                else client.updateChat(id, patch)
            check(client === bridge.api) { "OpenWebUI 连接已切换" }
            bridge.rememberChat(local!!, updated)
        }
    }
}
