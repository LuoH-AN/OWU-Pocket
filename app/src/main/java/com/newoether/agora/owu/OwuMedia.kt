package com.newoether.agora.owu

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

enum class OwuMediaKind(val route: String, val capability: String) {
    IMAGE("api/v1/images/generations", "image_generation"),
    EDIT("api/v1/images/edit", "image_edit"),
    VIDEO("api/v1/videos/generations", "video_generation")
}
enum class OwuMediaPhase { IDLE, GENERATING, SAVING, SUCCEEDED, FAILED, TIMED_OUT, CANCELLED }
data class OwuMediaState(val identity: String = "", val owner: String? = null, val phase: OwuMediaPhase = OwuMediaPhase.IDLE,
    val kind: OwuMediaKind = OwuMediaKind.IMAGE, val error: String? = null, val files: List<JsonObject> = emptyList(),
    val startedAt: Long = 0)
data class OwuMediaCatalog(val images: List<OwuChoice>, val videos: List<OwuChoice>, val config: JsonObject,
    val imageError: String? = null, val videoError: String? = null)

/** One account-owned native request; closing a sheet does not discard its result or save. */
class OwuMedia internal constructor(private val context: Context, private val bridge: OpenWebUiBridge) {
    private val mutableState = MutableStateFlow(OwuMediaState())
    val state = mutableState.asStateFlow()
    private val mutableLastResult = MutableStateFlow<OwuMediaState?>(null)
    val lastResult = mutableLastResult.asStateFlow()
    private val mutableBusy = MutableStateFlow(false)
    val busy = mutableBusy.asStateFlow()
    private val prefs = context.getSharedPreferences("owu-media-settings", Context.MODE_PRIVATE)
    private var job: Job? = null
    private val requestSeq = java.util.concurrent.atomic.AtomicLong()
    private data class Pending(val identity: String, val owner: String, val body: JsonObject,
        val files: List<JsonObject>, val userId: String, val answerId: String)
    private var pending: Pending? = null
    fun identity(): String = bridge.account.value?.let { it.server + "|" + it.id }.orEmpty()
    fun preferences(kind: OwuMediaKind): JsonObject = runCatching {
        wireJson.parseToJsonElement(prefs.getString(identity() + ":" + kind.name, "{}")!!).jsonObject
    }.getOrDefault(JsonObject(emptyMap()))
    fun savePreferences(kind: OwuMediaKind, data: JsonObject, expectedIdentity: String) {
        if (expectedIdentity.isNotBlank() && identity() == expectedIdentity) prefs.edit().putString(expectedIdentity + ":" + kind.name, data.toString()).apply()
    }
    internal fun clearAccount() { requestSeq.incrementAndGet(); job?.cancel(); pending = null; mutableState.value = OwuMediaState(); mutableLastResult.value = null; mutableBusy.value = false }

    suspend fun catalog(): OwuMediaCatalog {
        val client = checkNotNull(bridge.api) { "请先登录 OpenWebUI" }
        val config = client.json("api/config").jsonObject
        var imageError: String? = null; var videoError: String? = null
        val images = try { OwuApi.choices(client.json("api/v1/images/models")) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { imageError = failure.message; emptyList() }
        val videos = try { OwuApi.choices(client.json("api/v1/videos/models")) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { videoError = failure.message; emptyList() }
        check(client === bridge.api) { "OpenWebUI 账户连接已切换" }
        return OwuMediaCatalog(images, videos, config, imageError, videoError)
    }

    fun generate(owner: String, kind: OwuMediaKind, body: JsonObject, references: Map<String, List<String>>, expectedIdentity: String) {
        check(expectedIdentity.isNotBlank() && expectedIdentity == identity()) { "OpenWebUI 账户已切换，请重新打开生成页面" }
        check(!busy.value) { "请等待当前媒体请求完成" }
        check(pending == null || mutableState.value.phase == OwuMediaPhase.SUCCEEDED) { "请先重试保存已有生成结果，再开始下一次生成" }
        bridge.requireAccountIdle(); bridge.requireChatAccount(owner)
        check(bridge.remoteChat(owner) != null) { "请先在此聊天发送一条消息" }
        val client = checkNotNull(bridge.api) { "请先登录 OpenWebUI" }
        val identity = identity()
        val request = requestSeq.incrementAndGet()
        mutableState.value.takeIf { it.files.isNotEmpty() }?.let { mutableLastResult.value = it }
        pending = null; mutableBusy.value = true
        mutableState.value = OwuMediaState(identity, owner, OwuMediaPhase.GENERATING, kind, startedAt = System.currentTimeMillis())
        job = bridge.scope.launch {
            try {
                if (kind == OwuMediaKind.EDIT) validateMask(references)
                val fields = body.toMutableMap()
                for ((field, uris) in references) {
                    val refs = uris.map { uploadReference(client, it) }
                    if (refs.isNotEmpty()) fields[field] = if (field == "mask" || refs.size == 1) refs.first().j() else JsonArray(refs.map(String::j))
                }
                if (kind == OwuMediaKind.EDIT) require(fields["image"] != null) { "请选择要编辑的图片" }
                val raw = client.mediaJson(kind.route, JsonObject(fields))
                check(client === bridge.api) { "OpenWebUI 账户连接已切换" }
                val array = raw as? JsonArray ?: error("OpenWebUI 未返回生成文件列表")
                val files = array.map { value ->
                    val file = value as? JsonObject ?: error("OpenWebUI 返回的媒体文件格式无效")
                    check(file.string("id").matches(Regex("[A-Za-z0-9._-]+"))) { "OpenWebUI 未返回可保存的文件 ID" }
                    val mime = file.string("content_type")
                    check(mime.startsWith(if (kind == OwuMediaKind.VIDEO) "video/" else "image/")) { "OpenWebUI 返回的文件类型与生成请求不符" }
                    JsonObject(file + ("type" to (if (kind == OwuMediaKind.VIDEO) "file" else "image").j()))
                }
                check(files.isNotEmpty()) { "OpenWebUI 返回了空生成结果" }
                pending = Pending(identity, owner, body, files, UUID.randomUUID().toString(), UUID.randomUUID().toString())
                mutableState.value = mutableState.value.copy(phase = OwuMediaPhase.SAVING, files = files)
                savePending()
            } catch (cancelled: CancellationException) {
                if (requestSeq.get() == request) mutableState.value = mutableState.value.copy(phase = OwuMediaPhase.CANCELLED,
                    error = if (pending == null) "已停止本机等待；供应商任务可能继续，当前接口无法查询或取消" else "已停止本机保存等待；生成文件仍在服务端，可重试保存")
                throw cancelled
            } catch (failure: Exception) {
                if (requestSeq.get() == request) mutableState.value = mutableState.value.copy(
                    phase = if (failure is java.io.InterruptedIOException) OwuMediaPhase.TIMED_OUT else OwuMediaPhase.FAILED,
                    error = (failure.message ?: "媒体请求失败") + if (failure is java.io.InterruptedIOException && pending == null) "；供应商任务可能仍在运行，当前接口无法查询其状态" else "")
            } finally { if (requestSeq.get() == request) { mutableState.value.takeIf { it.files.isNotEmpty() }?.let { mutableLastResult.value = it }; mutableBusy.value = false } }
        }
    }
    private suspend fun savePending() {
        val result = checkNotNull(pending)
        check(bridge.api != null && result.identity == identity()) { "请切换回生成时的 OpenWebUI 账户" }
        bridge.messageSync.appendMedia(result.owner, result.body.string("prompt"), result.body.string("model"), result.files, result.userId, result.answerId)
        mutableState.value = mutableState.value.copy(phase = OwuMediaPhase.SUCCEEDED, error = null)
        pending = null
    }
    fun retrySave() {
        check(!busy.value); checkNotNull(pending)
        bridge.requireAccountIdle()
        val request = requestSeq.incrementAndGet()
        mutableBusy.value = true; mutableState.value = mutableState.value.copy(phase = OwuMediaPhase.SAVING, error = null)
        job = bridge.scope.launch {
            try { savePending() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { mutableState.value = mutableState.value.copy(phase = OwuMediaPhase.FAILED, error = failure.message) }
            finally { if (requestSeq.get() == request) mutableBusy.value = false }
        }
    }
    fun cancelWait() { if (mutableState.value.phase == OwuMediaPhase.GENERATING) job?.cancel() }

    private suspend fun uploadReference(client: OwuApi, value: String): String = withContext(Dispatchers.IO) {
        // Existing OWU result references are already authorized by the generating account.
        if (value.startsWith("/api/v1/files/") && value.endsWith("/content")) return@withContext value
        val uri = Uri.parse(value)
        val mime = context.contentResolver.getType(uri) ?: when (File(uri.path.orEmpty()).extension.lowercase()) {
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "mp4" -> "video/mp4"; "wav" -> "audio/wav"; "mp3" -> "audio/mpeg"; else -> "application/octet-stream"
        }
        val bytes = open(value).use { input ->
            val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count); require(output.size() <= 32 * 1024 * 1024) { "参考文件超过 32 MiB" }; currentCoroutineContext().ensureActive() }
            output.toByteArray()
        }
        val name = uri.lastPathSegment?.substringAfterLast('/')?.take(120)?.takeIf(String::isNotBlank) ?: "reference"
        val file = client.upload(name, mime, bytes, process = false)
        val id = file.string("id")
        check(id.matches(Regex("[A-Za-z0-9._-]+"))) { "参考文件上传未返回文件 ID" }
        "/api/v1/files/$id/content"
    }
    private fun open(value: String): java.io.InputStream {
        val uri = Uri.parse(value)
        return if (uri.scheme == "content") checkNotNull(context.contentResolver.openInputStream(uri)) else File(uri.path ?: value).inputStream()
    }
    private suspend fun validateMask(references: Map<String, List<String>>) = withContext(Dispatchers.IO) {
        val mask = references["mask"]?.firstOrNull() ?: return@withContext
        val image = checkNotNull(references["image"]?.firstOrNull()) { "请先选择原图" }
        // A mask selected with a server result resolves through the same authenticated file route.
        fun bounds(value: String): BitmapFactory.Options = BitmapFactory.Options().apply { inJustDecodeBounds = true; open(value).use { BitmapFactory.decodeStream(it, null, this) } }
        require(!image.startsWith("/api/")) { "使用蒙版时请先从设备选择同尺寸原图" }
        val a = bounds(image); val b = bounds(mask)
        require(b.outMimeType == "image/png" && a.outWidth > 0 && a.outWidth == b.outWidth && a.outHeight == b.outHeight) { "蒙版必须是与首张原图同尺寸的 PNG；透明区域用于编辑" }
    }
}
