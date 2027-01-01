package com.newoether.agora.owu

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

data class OwuFolderPage(
    val page: Int = 0,
    val ids: List<String> = emptyList(),
    val hasMore: Boolean = true,
    val loading: Boolean = false,
    val error: String? = null,
    val refresh: Boolean = false,
)

@Serializable
data class OwuFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val expanded: Boolean = false,
    val updatedAt: Long = 0,
    val writable: Boolean = false,
    val ownerId: String? = null,
) {
    companion object {
        fun parse(raw: JsonObject): OwuFolder = OwuFolder(
            id = raw.string("id"), name = raw.string("name"),
            parentId = raw.string("parent_id").takeIf(String::isNotBlank),
            expanded = raw.flag("is_expanded"),
            updatedAt = raw["updated_at"]?.jsonPrimitive?.longOrNull ?: 0,
            writable = raw.flag("write_access"),
            ownerId = raw.string("user_id").takeIf(String::isNotBlank),
        )
    }
}

/** Cached navigation metadata only; OWU remains the authority for folders and membership. */
@Serializable
data class OwuFolderState(
    val folders: List<OwuFolder> = emptyList(),
    val chatFolders: Map<String, String?> = emptyMap(),
    val expandedOverrides: Map<String, Boolean> = emptyMap(),
    val ready: Boolean = false,
) {
    fun isExpanded(id: String): Boolean = expandedOverrides[id] ?: folders.firstOrNull { it.id == id }?.expanded ?: false

    fun path(id: String?): String {
        val byId = folders.associateBy { it.id }
        val names = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var current = id
        while (current != null && seen.add(current)) {
            val folder = byId[current] ?: break
            names += folder.name
            current = folder.parentId
        }
        return names.asReversed().joinToString(" / ")
    }

    /** Missing parents and cycles still produce one reachable row per folder. */
    fun tree(): List<Pair<OwuFolder, Int>> {
        val ordered = folders.distinctBy { it.id }.sortedWith(compareByDescending<OwuFolder> { it.updatedAt }.thenBy { it.id })
        val ids = ordered.map { it.id }.toSet()
        val children = ordered.groupBy { it.parentId }
        val seen = mutableSetOf<String>()
        val result = mutableListOf<Pair<OwuFolder, Int>>()
        fun visit(folder: OwuFolder, depth: Int) {
            if (!seen.add(folder.id)) return
            result += folder to depth
            children[folder.id].orEmpty().forEach { visit(it, depth + 1) }
        }
        ordered.filter { it.parentId !in ids }.forEach { visit(it, 0) }
        ordered.forEach { if (it.id !in seen) visit(it, 0) }
        return result
    }

    fun drawerKeys(conversationIds: List<String>, pinnedIds: Set<String>, pagedFolders: Set<String> = emptySet(),
        folderChatIds: Map<String, Set<String>> = emptyMap(), folderTree: List<Pair<OwuFolder, Int>> = tree()): List<String> = buildList {
        val pinned = conversationIds.filter { it in pinnedIds }
        if (pinned.isNotEmpty()) add("section:pinned")
        pinned.forEach { add("conversation:$it") }
        // Index once per navigation change instead of scanning every chat for every folder.
        val ordinary = conversationIds.filterNot { it in pinnedIds }
        val chatsByFolder = ordinary.groupBy { chatFolders[it] }
        val expanded = folderTree.associate { it.first.id to it.first.expanded } + expandedOverrides
        val hiddenDepths = mutableListOf<Int>()
        for ((folder, depth) in folderTree) {
            while (hiddenDepths.isNotEmpty() && hiddenDepths.last() >= depth) hiddenDepths.removeAt(hiddenDepths.lastIndex)
            if (hiddenDepths.isNotEmpty()) continue
            add("folder:${folder.id}")
            if (expanded[folder.id] == true) {
                val loaded = folderChatIds[folder.id]
                chatsByFolder[folder.id].orEmpty().forEach { id ->
                    if (loaded == null || id in loaded) add("conversation:$id")
                }
                if (folder.id in pagedFolders) add("folder-page:${folder.id}")
            } else hiddenDepths += depth
        }
        val knownFolders = folders.map { it.id }.toSet()
        val ungrouped = ordinary.filter { chatFolders[it] !in knownFolders }
        if (ungrouped.isNotEmpty()) add("section:conversations")
        ungrouped.forEach { add("conversation:$it") }
    }
}
