package io.github.luohan.owu.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.*

data class OwuSession(val endpoint: OwuEndpoint, val token: String, val user: JsonObject)

/** Fail closed: credentials are never stored as plaintext when Android Keystore is unavailable. */
class OwuStore(context: Context) {
    private val prefs = context.getSharedPreferences("owu", Context.MODE_PRIVATE)
    private val cache = File(context.filesDir, "owu-cache").apply { mkdirs() }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("owu-session", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("owu-session", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
    private fun decrypt(text: String): String {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        require(bytes.size > 12)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        }.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }
    fun load(): OwuSession? = runCatching {
        val raw = wireJson.parseToJsonElement(decrypt(prefs.getString("session", null) ?: return null)).jsonObject
        OwuSession(OwuEndpoint.parse(raw.string("root")), raw.string("token"), raw.obj("user"))
    }.getOrNull()
    fun save(session: OwuSession) {
        val value = jsonObject("root" to session.endpoint.root.j(), "token" to session.token.j(), "user" to session.user)
        check(prefs.edit().putString("session", encrypt(value.toString())).putString("lastRoot", session.endpoint.root).commit()) {
            "无法保存登录状态，请检查手机存储空间"
        }
    }
    fun lastRoot(): String = prefs.getString("lastRoot", OwuEndpoint.LOCAL) ?: OwuEndpoint.LOCAL
    fun clear() { prefs.edit().remove("session").apply(); cache.listFiles()?.forEach { it.delete() } }
    private fun chatFile(session: OwuSession, id: String): File {
        val identity = session.endpoint.root + "|" + session.user.string("id") + "|" + id
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(cache, "$digest.json")
    }
    fun cache(session: OwuSession, chat: OwuChat) = runCatching {
        val file = chatFile(session, chat.id)
        val tmp = File(cache, file.name + ".tmp")
        tmp.writeText(encrypt(chat.raw.toString()))
        check(tmp.renameTo(file))
        cache.listFiles()?.filter { it.extension == "json" }?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
    }.let { Unit }
    fun cached(session: OwuSession, id: String): OwuChat? = runCatching {
        OwuChat.parse(wireJson.parseToJsonElement(decrypt(chatFile(session, id).readText())).jsonObject)
    }.getOrNull()
}
