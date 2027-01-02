package com.newoether.agora.owu

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

internal data class OwuChatTag(val name: String, val color: String = "")
internal data class OwuChatSearchPage(val rows: List<OwuChoice>, val page: Int, val hasMore: Boolean)

internal suspend fun OwuApi.searchChats(text: String, page: Int): OwuChatSearchPage {
    require(page > 0)
    val url = endpoint.url("api/v1/chats/search").toHttpUrl().newBuilder()
        .addQueryParameter("text", text).addQueryParameter("page", page.toString()).build()
    val value = json(url.toString().removePrefix(endpoint.root + "/"))
    check(value is JsonArray) { "OpenWebUI 未返回会话搜索结果" }
    val rows = OwuApi.choices(value, title = true)
    return OwuChatSearchPage(rows, page, value.size == 60)
}

internal suspend fun OwuApi.chatSearchSnippet(id: String, text: String): String {
    val url = endpoint.url("api/v1/chats/${owuResourceId(id)}/search/snippet").toHttpUrl().newBuilder()
        .addQueryParameter("text", text).build()
    val value = json(url.toString().removePrefix(endpoint.root + "/"))
    check(value is JsonPrimitive) { "OpenWebUI 未返回搜索摘要" }
    return if (value is JsonNull) "" else value.content
}

internal suspend fun OwuApi.archivedChatTitles(): List<OwuChoice> {
    val rows = linkedMapOf<String, OwuChoice>()
    var page = 1
    while (true) {
        val value = json("api/v1/chats/archived?page=$page")
        check(value is JsonArray) { "OpenWebUI 未返回归档列表" }
        val next = OwuApi.choices(value, title = true)
        val fresh = next.filter { it.id !in rows }
        fresh.forEach { rows[it.id] = it }
        if (value.size < 60 || fresh.isEmpty()) break
        page++
    }
    return rows.values.toList()
}

internal suspend fun OwuApi.setChatArchived(id: String, archived: Boolean): OwuChat {
    val current = chat(owuResourceId(id))
    val saved = if (current.raw.flag("archived") == archived) current
        else OwuChat.parse(json("api/v1/chats/${owuResourceId(id)}/archive", JsonObject(emptyMap())).jsonObject)
    check(saved.raw.flag("archived") == archived) { "OpenWebUI 未确认归档状态" }
    return saved
}

private fun chatTags(value: JsonElement): List<OwuChatTag> {
    check(value is JsonArray) { "OpenWebUI 未返回标签列表" }
    return value.map { item -> OwuChatTag(item.jsonObject.string("name"), item.jsonObject.string("color")) }
        .filter { it.name.isNotBlank() }
}
internal suspend fun OwuApi.chatTags(id: String): List<OwuChatTag> = chatTags(json("api/v1/chats/${owuResourceId(id)}/tags"))
internal suspend fun OwuApi.changeChatTag(id: String, name: String, remove: Boolean = false): List<OwuChatTag> {
    require(name.isNotBlank())
    return chatTags(json("api/v1/chats/${owuResourceId(id)}/tags", jsonObject("name" to name.trim().j()),
        if (remove) "DELETE" else "POST"))
}
internal suspend fun OwuApi.setChatTagColor(id: String, name: String, color: String): List<OwuChatTag> =
    chatTags(json("api/v1/chats/${owuResourceId(id)}/tags", jsonObject("name" to name.j(), "color" to color.j()), "PATCH"))

internal suspend fun OwuApi.forkChat(id: String, messageId: String?): OwuChat {
    val fork = OwuChat.parse(json("api/v1/chats/${owuResourceId(id)}/fork", JsonObject(buildMap {
        messageId?.let { put("message_id", it.j()) }
    })).jsonObject)
    check(fork.id.isNotBlank() && fork.id != id) { "OpenWebUI 未确认分叉会话" }
    return fork
}
internal suspend fun OwuApi.shareChat(id: String): OwuChat {
    val shared = OwuChat.parse(json("api/v1/chats/${owuResourceId(id)}/share", jsonObject("share_mode" to JsonNull)).jsonObject)
    check(shared.raw.string("share_id").isNotBlank()) { "OpenWebUI 未返回分享链接" }
    return shared
}
internal suspend fun OwuApi.unshareChat(id: String) {
    check(json("api/v1/chats/${owuResourceId(id)}/share", method = "DELETE") == JsonPrimitive(true)) {
        "OpenWebUI 未确认撤销分享"
    }
}
