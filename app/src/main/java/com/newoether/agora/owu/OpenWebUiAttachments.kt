package com.newoether.agora.owu

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.newoether.agora.model.AttachmentItem
import com.newoether.agora.model.AttachmentMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File

/** OWU's private files become the attachment records already understood by Agora's viewers. */
internal suspend fun remoteAttachments(client: OwuApi, message: JsonObject, context: Context): Pair<List<String>, AttachmentMeta> = withContext(Dispatchers.IO) {
    val images = mutableListOf<String>(); val items = mutableListOf<AttachmentItem>()
    val directory = File(context.filesDir, "owu-media").apply { mkdirs() }
    message.array("files").mapNotNull { it as? JsonObject }.forEach { file ->
        val id = file.string("id").ifBlank { file.obj("file").string("id") }
        if (!id.matches(Regex("[A-Za-z0-9._-]+"))) return@forEach
        val name = file.string("name").ifBlank { file.string("filename") }.ifBlank { id }
        val mime = file.string("content_type").ifBlank { file.obj("meta").string("content_type") }
        val target = File(directory, id + "." + name.substringAfterLast('.', "bin").take(10).replace(Regex("[^A-Za-z0-9]"), ""))
        if (!target.exists()) runCatching {
            val bytes = client.file(id)
            val temporary = File(directory, target.name + ".tmp")
            temporary.writeBytes(bytes); check(temporary.renameTo(target))
        }.getOrElse { return@forEach }
        val image = file.string("type") == "image" || mime.startsWith("image/")
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (image) BitmapFactory.decodeFile(target.absolutePath, size)
        val index = if (image) images.size else null
        if (image) images += target.absolutePath
        items += AttachmentItem(originalUri = Uri.fromFile(target).toString(), type = if (image) "image" else if (mime == "application/pdf") "pdf" else "file",
            fileName = name, mimeType = mime, imageIndex = index, fileSize = target.length(),
            pixelWidth = size.outWidth.takeIf { it > 0 }, pixelHeight = size.outHeight.takeIf { it > 0 })
    }
    images to AttachmentMeta(items)
}

internal suspend fun OpenWebUiBridge.uploadFile(client: OwuApi, uri: String, mime: String?, name: String?): JsonObject? = withContext(Dispatchers.IO) {
    val source = Uri.parse(uri)
    val file = if (source.scheme == "file") File(source.path.orEmpty()) else File(uri)
    if (!file.isFile) return@withContext null
    require(file.length() <= 32 * 1024 * 1024) { "OpenWebUI 单个附件最大 32 MiB" }
    val uploaded = client.upload(name ?: file.name, mime ?: "application/octet-stream", file.readBytes())
    JsonObject(uploaded + mapOf("type" to "file".j(), "name" to (name ?: file.name).j(), "file" to uploaded,
        "url" to client.endpoint.url("api/v1/files/${uploaded.string("id")}/content").j()))
}
