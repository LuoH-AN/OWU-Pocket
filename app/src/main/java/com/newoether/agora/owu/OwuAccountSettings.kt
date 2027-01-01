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
suspend fun OpenWebUiBridge.saveAccountUi(key: String, value: JsonElement) = accountWrites.withLock {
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
    check(client.json("api/v1/auths/update/password", jsonObject("password" to password.j(), "new_password" to newPassword.j())) == JsonPrimitive(true)) {
        "OpenWebUI 未修改密码"
    }
}
