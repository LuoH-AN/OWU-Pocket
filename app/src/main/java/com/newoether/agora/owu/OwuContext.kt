package com.newoether.agora.owu

import com.newoether.agora.api.util.ContextWindowUsage
import com.newoether.agora.model.ContextBudget
import kotlinx.serialization.json.*

/** These are the server's actual compaction fields; num_ctx is unrelated Ollama configuration. */
internal fun owuContextParams(stored: JsonObject, budget: Int?, percent: Int): JsonObject =
    if (budget == null) stored else JsonObject(stored + ("compact_token_threshold" to JsonPrimitive(ContextBudget.threshold(budget, percent))))

/** Clear only a threshold this client owns when returning to server defaults. */
internal fun owuContextPatch(chat: JsonObject, budget: Int?, percent: Int): JsonObject {
    val params = chat.obj("params")
    if (budget != null) {
        val threshold = ContextBudget.threshold(budget, percent)
        val owner = jsonObject("budget" to JsonPrimitive(budget), "threshold" to JsonPrimitive(threshold))
        val updated = owuContextParams(params, budget, percent)
        return if (updated == params && chat["agora_context"] == owner) JsonObject(emptyMap())
            else jsonObject("params" to updated, "agora_context" to owner)
    }
    val owner = chat.obj("agora_context")
    if (owner.isEmpty()) return JsonObject(emptyMap())
    val updated = if (params["compact_token_threshold"] == owner["threshold"])
        JsonObject(params + ("compact_token_threshold" to JsonNull)) else params
    return jsonObject("params" to updated, "agora_context" to JsonNull)
}

data class OwuContextUsage(val tokens: Int, val threshold: Int, val estimated: Boolean) {
    fun projection(fallback: ContextWindowUsage) = fallback.copy(estimatedTokenCount = tokens, tokenBudget = threshold)
    companion object {
        fun parse(value: JsonObject): OwuContextUsage? {
            val tokens = (value["tokens"] as? JsonPrimitive)?.intOrNull ?: (value["estimated_tokens"] as? JsonPrimitive)?.intOrNull ?: return null
            val threshold = (value["threshold"] as? JsonPrimitive)?.intOrNull ?: return null
            if (tokens < 0 || threshold <= 0) return null
            return OwuContextUsage(tokens, threshold, value.string("source") != "reported")
        }
    }
}

internal suspend fun OwuApi.chatConfig(): JsonObject = json("api/v1/chats/config").jsonObject
internal suspend fun OwuApi.updateChatConfig(patch: JsonObject): JsonObject {
    // OWU's config endpoint takes a full form: preserve all unrelated settings.
    val current = chatConfig()
    return json("api/v1/chats/config", JsonObject(current + patch)).jsonObject
}

/** OWU checkpoint boundaries identify the branch messages that still contribute context. */
internal fun OwuChat.contextMessageIds(): Set<String> {
    val branch = branch()
    for (index in branch.indices.reversed()) {
        val message = branch[index]
        if (message.string("contextSummary").isNotBlank() || message.string("context_summary").isNotBlank())
            return branch.drop(index).mapTo(linkedSetOf()) { it.string("id") }
        val marker = message.array("output").mapNotNull { it as? JsonObject }.lastOrNull {
            it.string("type") == "open_webui:context_compaction" && it.string("summary").isNotBlank()
        } ?: continue
        val callId = marker.string("call_id")
        val retained = (index downTo 0).firstOrNull { earlier -> branch[earlier].array("output").any {
            (it as? JsonObject)?.let { output -> output.string("type") == "function_call" && output.string("call_id") == callId } == true
        } } ?: index
        return branch.drop((retained - 1).coerceAtLeast(0)).mapTo(linkedSetOf()) { it.string("id") }
    }
    return branch.mapTo(linkedSetOf()) { it.string("id") }
}
