package com.newoether.agora.owu

import android.net.Uri
import com.newoether.agora.data.*
import com.newoether.agora.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File

internal suspend fun OpenWebUiBridge.uploadImage(client: OwuApi, path: String): JsonObject? = withContext(Dispatchers.IO) {
    val uri = Uri.parse(path)
    val file = if (uri.scheme == "file") File(uri.path.orEmpty()) else File(path)
    if (!file.isFile) return@withContext null
    require(file.length() <= 32 * 1024 * 1024) { "OpenWebUI 单个附件最大 32 MiB" }
    val mime = when (file.extension.lowercase()) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
    val uploaded = client.upload(file.name, mime, file.readBytes())
    JsonObject(uploaded + mapOf("type" to "image".j(), "name" to file.name.j(), "file" to uploaded,
        "url" to client.endpoint.url("api/v1/files/${uploaded.string("id")}/content").j()))
}
