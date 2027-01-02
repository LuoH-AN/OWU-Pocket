package com.newoether.agora.owu

import android.content.SharedPreferences
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString

internal class OpenWebUiFolders(private val preferences: SharedPreferences) {
    private val mutableState = MutableStateFlow(OwuFolderState())
    val state = mutableState.asStateFlow()
    private val revision = AtomicLong()
    @Volatile private var identity = ""

    fun reset() {
        identity = ""
        revision.incrementAndGet()
        mutableState.value = OwuFolderState()
    }

    fun selectIdentity(value: String) {
        if (identity == value) return
        revision.incrementAndGet()
        identity = value
        mutableState.value = runCatching {
            wireJson.decodeFromString<OwuFolderState>(preferences.getString("$value:folders", "{}")!!)
        }.getOrDefault(OwuFolderState())
    }

    private fun save() {
        if (identity.isNotBlank()) preferences.edit()
            .putString("$identity:folders", wireJson.encodeToString(mutableState.value)).apply()
    }

    suspend fun refresh(client: OwuApi, memberships: Map<String, String?>, current: () -> Boolean) {
        val started = revision.get()
        val folders = try { client.folders() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        if (!current() || revision.get() != started) return
        mutableState.update { previous ->
            if (!current() || revision.get() != started) previous else previous.copy(
                folders = folders ?: previous.folders,
                chatFolders = previous.chatFolders + memberships,
                expandedOverrides = if (folders == null) previous.expandedOverrides else
                    previous.expandedOverrides.filterKeys { id -> folders.any { it.id == id } },
                ready = folders != null || previous.ready,
            )
        }
        save()
    }

    fun recordChat(local: String, folderId: String?) {
        recordChats(mapOf(local to folderId))
    }

    fun recordChats(memberships: Map<String, String?>) {
        if (memberships.isEmpty()) return
        revision.incrementAndGet()
        mutableState.update { it.copy(chatFolders = it.chatFolders + memberships) }
        save()
    }

    suspend fun create(client: OwuApi, name: String, parentId: String?, current: () -> Boolean) {
        require(name.trim().isNotEmpty())
        val folder = client.createFolder(name.trim(), parentId)
        check(current()) { "OpenWebUI 连接已切换，请重新操作" }
        revision.incrementAndGet()
        mutableState.update { previous -> previous.copy(
            folders = previous.folders.filterNot { it.id == folder.id } + folder.copy(writable = true),
            expandedOverrides = previous.expandedOverrides + listOfNotNull(parentId).associateWith { true },
        ) }
        save()
    }

    suspend fun rename(client: OwuApi, id: String, name: String, current: () -> Boolean) {
        require(name.trim().isNotEmpty())
        client.renameFolder(id, name.trim())
        check(current()) { "OpenWebUI 连接已切换，请重新操作" }
        revision.incrementAndGet()
        mutableState.update { previous -> previous.copy(folders = previous.folders.map {
            if (it.id == id) it.copy(name = name.trim()) else it
        }) }
        save()
    }

    suspend fun expand(client: OwuApi, id: String, expanded: Boolean, current: () -> Boolean) {
        check(current()) { "OpenWebUI 连接已切换，请重新操作" }
        revision.incrementAndGet()
        mutableState.update { it.copy(expandedOverrides = it.expandedOverrides + (id to expanded)) }
        save()
        // Expansion is navigation state. A slow or incompatible server must not freeze the drawer.
        client.expandFolder(id, expanded)
    }

    fun setExpanded(id: String, expanded: Boolean) {
        revision.incrementAndGet()
        mutableState.update { it.copy(expandedOverrides = it.expandedOverrides + (id to expanded)) }
        save()
    }

    suspend fun persistExpanded(client: OwuApi, id: String, expanded: Boolean, current: () -> Boolean) {
        check(current()) { "OpenWebUI 连接已切换，请重新操作" }
        client.expandFolder(id, expanded)
    }

    suspend fun delete(client: OwuApi, id: String, current: () -> Boolean) {
        client.deleteFolder(id)
        check(current()) { "OpenWebUI 连接已切换，请重新操作" }
        revision.incrementAndGet()
        mutableState.update { previous ->
            val removed = mutableSetOf(id)
            do {
                val added = previous.folders.filter { it.parentId in removed }.map { it.id }.filter { it !in removed }
                removed += added
            } while (added.isNotEmpty())
            previous.copy(
                folders = previous.folders.filterNot { it.id in removed },
                chatFolders = previous.chatFolders.mapValues { (_, folder) -> folder?.takeUnless { it in removed } },
                expandedOverrides = previous.expandedOverrides.filterKeys { it !in removed },
            )
        }
        save()
    }
}
