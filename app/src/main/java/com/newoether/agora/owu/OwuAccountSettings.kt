package com.newoether.agora.owu

import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

suspend fun OpenWebUiBridge.refreshAccountSettings() {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    val loaded = client.json("api/v1/users/user/settings") as? JsonObject ?: JsonObject(emptyMap())
    check(client === api) { "OpenWebUI 连接已切换" }
    userSettings = loaded
}

/** Fetch/merge/write under one lock so unrelated settings and newer server edits survive. */
suspend fun OpenWebUiBridge.saveAccountUi(key: String, value: JsonElement, expected: OwuApi? = api) = accountWrites.withLock {
    check(expected === api) { "OpenWebUI 连接已切换" }
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    val existing = client.json("api/v1/users/user/settings") as? JsonObject ?: JsonObject(emptyMap())
    check(client === api) { "OpenWebUI 连接已切换" }
    val ui = existing.obj("ui")
    val selected = if (value is JsonObject) JsonObject(ui.obj(key) + value) else value
    val updated = client.json("api/v1/users/user/settings/update", JsonObject(existing +
        ("ui" to JsonObject(ui + (key to selected))))).jsonObject
    check(client === api) { "OpenWebUI 连接已切换" }
    userSettings = updated
    check(updated.obj("ui")[key] == selected) { "OpenWebUI 未保存此设置，请检查账户的界面设置权限" }
}

suspend fun OpenWebUiBridge.updateAccountProfile(key: String, value: String) = accountWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    val current = client.user()
    check(client === api) { "OpenWebUI 连接已切换" }
    val form = JsonObject(listOf("name", "profile_image_url", "bio", "gender", "date_of_birth")
        .associateWith { current[it] ?: JsonNull } + (key to value.j()))
    client.json("api/v1/auths/update/profile", form)
    val saved = client.user()
    check(client === api) { "OpenWebUI 连接已切换" }
    accountConnected(client, saved)
}

suspend fun OpenWebUiBridge.updateAccountPassword(password: String, newPassword: String) {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    requireAccountIdle()
    check(client.json("api/v1/auths/update/password", jsonObject("password" to password.j(), "new_password" to newPassword.j())) == JsonPrimitive(true)) {
        "OpenWebUI 未修改密码"
    }
    check(client === api) { "OpenWebUI 连接已切换" }
    logoutAccount(revoke = false)
}


suspend fun OpenWebUiBridge.updateAccountStatus(emoji: String, message: String, expiresAt: Long?) = accountWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    client.json("api/v1/users/user/status/update", jsonObject("status_emoji" to emoji.j(),
        "status_message" to message.j(), "status_expires_at" to (expiresAt?.let(::JsonPrimitive) ?: JsonNull)))
    val saved = client.user()
    check(client === api) { "OpenWebUI 连接已切换" }; accountConnected(client, saved)
}

suspend fun OpenWebUiBridge.uploadAccountImage(bytes: ByteArray, mime: String, banner: Boolean) = accountWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    if (banner) client.multipart("api/v1/users/user/profile/banner", listOf(Triple("banner", mime, bytes)), fileField = "file")
    else {
        val current = client.user()
        check(client === api) { "OpenWebUI 连接已切换" }
        val data = "data:$mime;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        val form = JsonObject(listOf("name", "profile_image_url", "bio", "gender", "date_of_birth")
            .associateWith { current[it] ?: JsonNull } + ("profile_image_url" to data.j()))
        client.json("api/v1/auths/update/profile", form)
    }
    val saved = client.user()
    check(client === api) { "OpenWebUI 连接已切换" }; accountConnected(client, saved)
}

suspend fun OpenWebUiBridge.removeAccountBanner() = accountWrites.withLock {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    client.json("api/v1/users/user/profile/banner", method = "DELETE")
    val saved = client.user()
    check(client === api) { "OpenWebUI 连接已切换" }; accountConnected(client, saved)
}

internal suspend fun OpenWebUiBridge.accountRequest(path: String, body: JsonElement? = null,
    method: String = if (body == null) "GET" else "POST"): JsonElement {
    val client = checkNotNull(api) { "请先连接 OpenWebUI" }
    val result = client.json("api/v1/auths/$path", body, method)
    check(client === api) { "OpenWebUI 连接已切换" }
    return result
}
