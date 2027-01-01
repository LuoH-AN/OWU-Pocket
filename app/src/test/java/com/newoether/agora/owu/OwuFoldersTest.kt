package com.newoether.agora.owu

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class OwuFoldersTest {
    @Test fun nestedCollapsedFoldersDoNotHidePinnedOrUngroupedChats() {
        val state = OwuFolderState(
            folders = listOf(OwuFolder("work", "工作", expanded = true), OwuFolder("child", "代码", "work"),
                OwuFolder("grandchild", "修复", "child")),
            chatFolders = mapOf("pinned" to "grandchild", "hidden" to "grandchild", "visible" to "work"),
        )
        assertEquals(listOf("section:pinned", "conversation:pinned", "folder:work", "conversation:visible",
            "folder:child", "section:conversations", "conversation:ordinary"),
            state.drawerKeys(listOf("hidden", "pinned", "visible", "ordinary"), setOf("pinned")))
        assertEquals("工作 / 代码 / 修复", state.path("grandchild"))
    }

    @Test fun removingOrLosingAccessToAFolderLeavesItsConversationReachable() {
        val state = OwuFolderState(chatFolders = mapOf("chat" to "removed"))
        assertEquals(listOf("section:conversations", "conversation:chat"), state.drawerKeys(listOf("chat"), emptySet()))
    }

    @Test fun brokenParentLinksRemainReachableAndOrderingUsesOwuActivity() {
        val state = OwuFolderState(folders = listOf(OwuFolder("a", "A", "b", updatedAt = 1),
            OwuFolder("b", "B", "a", updatedAt = 2), OwuFolder("orphan", "Orphan", "missing", updatedAt = 3),
            OwuFolder("new", "New", updatedAt = 4)))
        assertEquals(listOf("new", "orphan", "b", "a"), state.tree().map { it.first.id })
        assertEquals(4, state.tree().map { it.first.id }.distinct().size)
        assertEquals("A / B", state.path("b"))
    }

    @Test fun cachedExpansionAndMembershipSurviveSerialization() {
        val state = OwuFolderState(listOf(OwuFolder("f", "中文")), mapOf("c" to "f"), mapOf("f" to true), true)
        val loaded = wireJson.decodeFromString<OwuFolderState>(wireJson.encodeToString(state))
        assertTrue(loaded.isExpanded("f"))
        assertEquals(listOf("folder:f", "conversation:c"), loaded.drawerKeys(listOf("c"), emptySet()))
    }

    @Test fun sharedReadOnlyFoldersKeepServerPermissions() {
        val folder = OwuFolder.parse(wireJson.parseToJsonElement("""{"id":"f","name":"Shared","parent_id":null,"write_access":false,"is_expanded":true}""").jsonObject)
        assertFalse(folder.writable)
        assertTrue(folder.expanded)
        assertNull(folder.parentId)
    }

    @Test fun expandedFolderShowsOnlyChatsFromLoadedPages() {
        val state = OwuFolderState(folders = listOf(OwuFolder("f", "Folder", expanded = true)),
            chatFolders = mapOf("first" to "f", "second" to "f"))
        assertEquals(listOf("folder:f", "conversation:first", "folder-page:f"),
            state.drawerKeys(listOf("first", "second"), emptySet(), setOf("f"), mapOf("f" to setOf("first"))))
    }
}
