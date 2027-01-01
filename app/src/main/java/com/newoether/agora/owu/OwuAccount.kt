package com.newoether.agora.owu

import kotlinx.serialization.json.JsonObject

data class OwuAccount(
    val id: String,
    val name: String,
    val email: String,
    val avatar: String,
    val server: String,
    val role: String = "",
    val permissions: JsonObject = JsonObject(emptyMap()),
    val bio: String = "",
    val statusEmoji: String = "",
    val statusMessage: String = "",
)
