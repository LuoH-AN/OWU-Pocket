package com.newoether.agora.ui.chat

import com.newoether.agora.model.ChatConversation

internal fun drawerConversationKeys(conversations: List<ChatConversation>): List<String> {
    val (pinned, ordinary) = conversations.partition { it.isPinned }
    return buildList {
        if (pinned.isNotEmpty()) add("section:pinned")
        pinned.forEach { add("conversation:${it.id}") }
        if (pinned.isNotEmpty() && ordinary.isNotEmpty()) add("section:conversations")
        ordinary.forEach { add("conversation:${it.id}") }
    }
}
