package com.newoether.agora.owu

import kotlinx.serialization.json.JsonObject

data class OwuMemory(val id: String, val content: String, val type: String, val path: String, val folderId: String?) {
    companion object {
        fun parse(raw: JsonObject) = OwuMemory(raw.string("id"), raw.string("content"), raw.string("type").ifBlank { "context" },
            raw.string("path"), raw.string("folder_id").takeIf(String::isNotBlank))
    }
}
