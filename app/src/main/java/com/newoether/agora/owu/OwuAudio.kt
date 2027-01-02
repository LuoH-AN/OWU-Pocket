package com.newoether.agora.owu

import com.newoether.agora.data.SpeechRecognitionConfig
import com.newoether.agora.data.TextToSpeechConfig
import com.newoether.agora.speech.TtsAudioSink
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.atomic.AtomicBoolean

/** Uses the current native account session; provider keys never enter speech settings. */
class OwuAudio internal constructor(private val bridge: OpenWebUiBridge) {
    val account get() = bridge.account
    private data class Binding(val client: OwuApi, val accountId: String)
    @Volatile private var binding: Binding? = null
    internal fun connected(client: OwuApi, accountId: String) { binding = Binding(client, accountId) }
    internal fun clearAccount() { binding = null }
    private val mutableBusy = MutableStateFlow(0)
    val busy = mutableBusy.asStateFlow()
    fun ready(server: String, accountId: String): Boolean = binding?.let {
        accountId.isNotBlank() && it.accountId == accountId && it.client.endpoint.root == server && bridge.api === it.client
    } == true

    internal fun acquire(server: String, accountId: String): Lease {
        val access = binding
        check(access != null && accountId.isNotBlank() && access.accountId == accountId &&
            access.client.endpoint.root == server && bridge.api === access.client) {
            "请切换到此语音来源绑定的 OpenWebUI 账户，或重新添加来源"
        }
        val client = access.client
        synchronized(this) { mutableBusy.value += 1 }
        return Lease(client)
    }
    internal inner class Lease(val client: OwuApi) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        fun ensureCurrent() { check(!closed.get() && bridge.api === client) { "OpenWebUI 账户连接已切换" } }
        override fun close() { if (closed.compareAndSet(false, true)) synchronized(this@OwuAudio) { mutableBusy.value -= 1 } }
    }

    suspend fun catalog(tts: Boolean): JsonObject {
        val client = checkNotNull(bridge.api) { "请先登录 OpenWebUI" }
        val config = client.json("api/config").jsonObject
        val models = if (tts) client.json("api/v1/audio/models").jsonObject.array("models") else JsonArray(emptyList())
        val voices = if (tts) client.json("api/v1/audio/voices").jsonObject.array("voices") else JsonArray(emptyList())
        check(bridge.api === client) { "OpenWebUI 账户连接已切换" }
        return JsonObject(config.obj("audio") + mapOf("models" to models, "voices" to voices))
    }

    internal suspend fun transcribe(config: SpeechRecognitionConfig, wav: ByteArray, lease: Lease? = null): String {
        val access = lease ?: acquire(config.baseUrl, config.accountId)
        try {
            access.ensureCurrent()
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", "speech.wav", wav.toRequestBody("audio/wav".toMediaType())).apply {
                    config.language.takeIf(String::isNotBlank)?.let { addFormDataPart("language", it) }
                }.build()
            val result = access.client.mediaRequest("api/v1/audio/transcriptions", body).first.decodeToString()
            access.ensureCurrent()
            return wireJson.parseToJsonElement(result).jsonObject.string("text").trim()
        } finally { if (lease == null) access.close() }
    }

    internal suspend fun speak(config: TextToSpeechConfig, chunks: List<String>, sink: TtsAudioSink,
        aborted: AtomicBoolean, firstAudio: () -> Unit) {
        acquire(config.baseUrl, config.accountId).use { access ->
            for (text in chunks) {
                currentCoroutineContext().ensureActive()
                if (aborted.get()) break
                access.ensureCurrent()
                val body = buildJsonObject {
                    put("input", text)
                    if (config.voice.isNotBlank()) put("voice", config.voice)
                    put("response_format", "mp3")
                    put("speed", config.speed.toDouble())
                }.toString().toRequestBody("application/json".toMediaType())
                val (bytes, mime) = access.client.mediaRequest("api/v1/audio/speech", body, 32 * 1024 * 1024)
                access.ensureCurrent()
                if (aborted.get()) break
                check(bytes.isNotEmpty()) { "OpenWebUI 返回了空音频" }
                firstAudio()
                // The route returns a file, including engines that override response_format.
                sink.playEncodedAudio(bytes, when {
                    mime.contains("wav") -> "wav"
                    mime.contains("ogg") || mime.contains("opus") -> "ogg"
                    mime.contains("aac") -> "aac"
                    mime.contains("mp4") -> "m4a"
                    else -> "mp3"
                })
            }
        }
    }
}
