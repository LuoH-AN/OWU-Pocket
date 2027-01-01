package com.newoether.agora.owu

import android.content.Context
import android.content.Intent
import com.newoether.agora.auth.CallbackReply
import com.newoether.agora.auth.LoopbackCallbackServer
import com.newoether.agora.auth.OAuthCredentialFile
import com.newoether.agora.auth.Pkce
import com.newoether.agora.auth.openInBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.UUID

/** Native OWU sessions are issued only after the user authorizes the app in OWU's own page. */
internal class OwuNativeAuth(private val context: Context) {
    data class Access(val api: OwuApi, val user: JsonObject)
    private val mutex = Mutex()
    private val credentials = mutableMapOf<String, JsonObject>()
    private var cached: Pair<String, Access>? = null

    private fun identity(api: OwuApi): String = MessageDigest.getInstance("SHA-256")
        .digest(api.endpoint.root.toByteArray())
        .joinToString("") { "%02x".format(it) }

    suspend fun connect(original: OwuApi, interactive: Boolean): Access = mutex.withLock {
        val id = identity(original)
        val file = OAuthCredentialFile(context, "owu-$id", requireEncryption = true)
        var record = credentials[id] ?: file.read()?.let {
            runCatching { wireJson.parseToJsonElement(it).jsonObject }.getOrNull()
        }
        val now = System.currentTimeMillis() / 1000
        if (record != null) {
            try {
                if (record.expiry() <= now + 60) {
                    val refreshed = original.withToken("").json("api/v1/auths/sessions/refresh", jsonObject(
                        "refresh_token" to record.string("refresh_token").j(), "request_id" to UUID.randomUUID().toString().j(),
                    )).jsonObject
                    record = validated(refreshed)
                    file.write(record.toString())
                    credentials[id] = record
                    cached = null
                }
                val activeRecord = checkNotNull(record)
                cached?.takeIf { it.first == id && it.second.api.token == activeRecord.string("token") }?.let { hit ->
                    if (!interactive) return@withLock hit.second
                    val access = Access(hit.second.api, hit.second.api.user())
                    cached = id to access
                    return@withLock access
                }
                val client = original.withToken(activeRecord.string("token"))
                val access = Access(client, client.user())
                credentials[id] = record
                cached = id to access
                return@withLock access
            } catch (error: OwuHttpException) {
                if (error.status != 401) throw error
                file.delete(); credentials.remove(id); cached = null
            }
        }
        try {
            return@withLock Access(original, original.user())
        } catch (error: OwuHttpException) {
            if (!interactive || (original.token.isNotBlank() && !error.requiresHumanSession)) throw error
        }
        record = authorize(original.withToken(""))
        file.write(record.toString())
        credentials[id] = record
        val client = original.withToken(record.string("token"))
        val access = Access(client, client.user())
        cached = id to access
        access
    }

    private fun JsonObject.expiry(): Long = (get("expires_at") as? JsonPrimitive)?.longOrNull ?: 0

    private fun validated(record: JsonObject): JsonObject {
        check(record.string("token").isNotBlank() && record.string("refresh_token").isNotBlank() && record.expiry() > System.currentTimeMillis() / 1000) {
            "OpenWebUI 未返回有效的原生登录会话"
        }
        return record
    }

    internal suspend fun authorize(client: OwuApi): JsonObject = withContext(Dispatchers.IO) {
        val verifier = Pkce.randomToken(48)
        val state = Pkce.randomToken()
        LoopbackCallbackServer.open(0).use { server ->
            val path = "/owu-login"
            val redirect = "http://127.0.0.1:${server.port}$path"
            val request = client.json("api/v1/auths/sessions/requests", jsonObject(
                "name" to "Open Web UI Android".j(), "redirect_uri" to redirect.j(),
                "state" to state.j(), "code_challenge" to Pkce.challenge(verifier).j(),
            )).jsonObject
            val session = request.string("session_id")
            check(runCatching { UUID.fromString(session) }.isSuccess) { "OpenWebUI 未返回有效的登录请求" }
            openInBrowser(context, client.endpoint.url("auth/sessions/$session"))
            val result = withTimeout(600_000) {
                server.await(path) { params ->
                    val outcome = runCatching {
                        check(params["state"] == state) { "OpenWebUI 登录回调不匹配，请重新连接" }
                        val code = checkNotNull(params["code"]?.takeIf(String::isNotBlank)) { "OpenWebUI 登录回调缺少授权码" }
                        validated(client.json("api/v1/auths/sessions/exchange", jsonObject(
                            "session_id" to session.j(), "code" to code.j(),
                            "code_verifier" to verifier.j(), "redirect_uri" to redirect.j(),
                        )).jsonObject)
                    }
                    outcome to CallbackReply.Page(if (outcome.isSuccess) "登录成功" else "登录未完成",
                        if (outcome.isSuccess) "请返回 Open Web UI 安卓应用。" else "请返回应用重新连接。")
                }
            }.getOrThrow()
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            result
        }
    }
}
