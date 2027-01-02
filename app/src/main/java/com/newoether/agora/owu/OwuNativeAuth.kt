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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.UUID

/** Encrypted human sessions, isolated by server and account. Browser grants remain available. */
internal class OwuNativeAuth(private val context: Context) {
    data class Access(val api: OwuApi, val user: JsonObject)
    private val mutex = Mutex()
    private val store = OAuthCredentialFile(context, "owu-accounts", requireEncryption = true)
    private var state = store.read()?.let { runCatching { wireJson.parseToJsonElement(it).jsonObject }.getOrNull() }
        ?: JsonObject(emptyMap())
    private val mutableAccounts = MutableStateFlow(descriptors())
    val accounts = mutableAccounts.asStateFlow()
    val revision = MutableStateFlow(0L)
    private var cached: Pair<String, Access>? = null

    private fun identity(api: OwuApi): String = MessageDigest.getInstance("SHA-256")
        .digest(api.endpoint.root.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun descriptors(): List<OwuSavedAccount> = state.obj("accounts").map { (id, value) ->
        val row = value.jsonObject
        OwuSavedAccount(id, row.string("server"), row.string("user_id"), row.string("name"), row.string("email"))
    }
    private fun write(next: JsonObject) {
        store.write(next.toString()); state = next; cached = null
        mutableAccounts.value = descriptors()
    }
    private fun selection(server: String): String? = state.obj("selected")[server]?.jsonPrimitive?.content
    private fun select(server: String, id: String) {
        write(JsonObject(state + ("selected" to JsonObject(state.obj("selected") + (server to id.j())))))
    }
    private fun save(client: OwuApi, record: JsonObject, user: JsonObject, activate: Boolean = true) {
        val id = identity(client) + ":" + user.string("id")
        val row = JsonObject(record + mapOf("server" to client.endpoint.root.j(), "user_id" to user.string("id").j(),
            "name" to user.string("name").j(), "email" to user.string("email").j()))
        write(JsonObject(state + ("accounts" to JsonObject(state.obj("accounts") + (id to row)))))
        if (activate) select(client.endpoint.root, id)
    }
    suspend fun choose(id: String) = mutex.withLock {
        val row = checkNotNull(state.obj("accounts")[id]) { "此账户已移除" }.jsonObject
        select(row.string("server"), id); revision.value++
    }
    suspend fun forget(client: OwuApi, id: String? = null) = mutex.withLock {
        val selected = id ?: selection(client.endpoint.root)
        val row = selected?.let { state.obj("accounts")[it] as? JsonObject }
        val server = row?.string("server") ?: client.endpoint.root
        var next = JsonObject(state + ("accounts" to JsonObject(state.obj("accounts") - listOfNotNull(selected))))
        if (id == null || selection(server) == selected)
            next = JsonObject(next + ("selected" to JsonObject(next.obj("selected") + (server to "".j()))))
        write(next)
        OAuthCredentialFile(context, "owu-${identity(client)}", requireEncryption = true).delete()
        revision.value++
    }
    suspend fun adopt(original: OwuApi, result: JsonObject): Access = mutex.withLock {
        check(result.string("token").isNotBlank()) { "OpenWebUI 未返回登录会话" }
        val initial = original.withToken(result.string("token"))
        val record = if (result.string("refresh_token").isNotBlank()) validated(result) else
            validated(initial.json("api/v1/auths/sessions", jsonObject("name" to "Open Web UI Android".j())).jsonObject)
        val client = original.withToken(record.string("token"))
        val user = client.user()
        save(client, record, user); revision.value++
        Access(client, user)
    }
    suspend fun browser(original: OwuApi): Access = adopt(original, authorize(original.withToken("")))

    suspend fun connect(original: OwuApi, interactive: Boolean): Access = mutex.withLock {
        val server = original.endpoint.root
        var selected = selection(server)
        if (selected == "" && !interactive) error("请登录 OpenWebUI")
        var record = selected?.let { state.obj("accounts")[it] as? JsonObject }
        if (selected == null) {
            val legacy = OAuthCredentialFile(context, "owu-${identity(original)}", requireEncryption = true)
            record = legacy.read()?.let { runCatching { wireJson.parseToJsonElement(it).jsonObject }.getOrNull() }
        }
        if (record != null) {
            try {
                if (record.expiry() <= System.currentTimeMillis() / 1000 + 60) {
                    record = validated(original.withToken("").json("api/v1/auths/sessions/refresh", jsonObject(
                        "refresh_token" to record.string("refresh_token").j(), "request_id" to UUID.randomUUID().toString().j(),
                    )).jsonObject)
                    // Persist rotation before fetching the profile, including on transient profile failures.
                    if (selected != null) write(JsonObject(state + ("accounts" to JsonObject(state.obj("accounts") +
                        (selected to JsonObject(state.obj("accounts").obj(selected) + record))))))
                }
                val activeRecord = checkNotNull(record)
                cached?.takeIf { it.first == selected && it.second.api.token == activeRecord.string("token") }?.let { hit ->
                    if (!interactive) return@withLock hit.second
                }
                val client = original.withToken(activeRecord.string("token"))
                val user = client.user()
                save(client, activeRecord, user)
                selected = selection(server)
                OAuthCredentialFile(context, "owu-${identity(original)}", requireEncryption = true).delete()
                return@withLock Access(client, user).also { cached = selected.orEmpty() to it }
            } catch (error: OwuHttpException) {
                if (error.status != 401) throw error
                select(server, "")
                if (!interactive) throw error
            }
        }
        if (selected == null) try { return@withLock Access(original, original.user()) }
        catch (error: OwuHttpException) {
            if (!interactive || (original.token.isNotBlank() && !error.requiresHumanSession)) throw error
        }
        check(interactive) { "请登录 OpenWebUI" }
        val grant = authorize(original.withToken(""))
        val client = original.withToken(grant.string("token"))
        val user = client.user()
        save(client, grant, user)
        Access(client, user)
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

data class OwuSavedAccount(val key: String, val server: String, val id: String, val name: String, val email: String)
