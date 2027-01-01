package com.newoether.agora.owu

data class OwuAccount(
    val id: String,
    val name: String,
    val email: String,
    val avatar: String,
    val server: String,
    val role: String = "",
    val bio: String = "",
    val statusEmoji: String = "",
    val statusMessage: String = "",
)
