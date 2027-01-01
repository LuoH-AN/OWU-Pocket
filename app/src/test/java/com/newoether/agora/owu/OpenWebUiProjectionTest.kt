package com.newoether.agora.owu

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newoether.agora.data.*
import com.newoether.agora.data.local.*
import com.newoether.agora.data.repository.*
import com.newoether.agora.model.*
import com.newoether.agora.viewmodel.AskUserController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OpenWebUiProjectionTest {
    private lateinit var database: ChatDatabase
    private lateinit var repository: ConversationRepository
    private lateinit var bridge: OpenWebUiBridge
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Before fun prepare() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java).allowMainThreadQueries().build()
        repository = ConversationRepository(database.chatDao(), database, scheduleMaintenance = {})
        bridge = OpenWebUiBridge(context, SettingsRepository(SettingsManager(context), scope), repository,
            AskUserController(), MemoryManager(context), SkillManager(context), scope)
        bridge.api = OwuApi(OwuEndpoint.parse("http://127.0.0.1:8089"), "fixture")
    }
    @After fun close() { scope.cancel(); database.close() }
    private fun chat(extra: Map<String, JsonObject> = emptyMap(), current: String = "b"): OwuChat {
        val messages = mapOf(
            "u" to jsonObject("id" to "u".j(), "role" to "user".j(), "content" to "Question".j(), "parentId" to JsonNull),
            "a" to jsonObject("id" to "a".j(), "role" to "assistant".j(), "content" to "First".j(), "parentId" to "u".j(), "done" to JsonPrimitive(true)),
            "b" to jsonObject("id" to "b".j(), "role" to "assistant".j(), "content" to "Second".j(), "parentId" to "u".j(), "done" to JsonPrimitive(true)),
        ) + extra
        return OwuChat.parse(jsonObject("id" to "remote-chat".j(), "title" to "OWU history".j(), "pinned" to JsonPrimitive(true),
            "chat" to jsonObject("models" to JsonArray(listOf("model".j())), "history" to jsonObject("currentId" to current.j(), "messages" to JsonObject(messages)))))
    }
    @Test fun remoteAlternativesHaveValidNativeRunAncestryAndSelectedBranch() = runBlocking {
        bridge.project("local", chat())
        val row = repository.getAllConversations().first().single()
        assertEquals("OWU history", row.title); assertTrue(row.isPinned)
        val u = repository.getMessage(bridge.localMessage("local", "u"))!!
        val a = repository.getMessage(bridge.localMessage("local", "a"))!!
        val b = repository.getMessage(bridge.localMessage("local", "b"))!!
        assertEquals(u.id, a.parentId); assertEquals(u.id, b.parentId)
        assertEquals(u.runId, repository.getRun(a.runId)!!.parentRunId)
        assertEquals(u.runId, repository.getRun(b.runId)!!.parentRunId)
        val selected = wireJson.parseToJsonElement(repository.getConversation("local")!!.selectedRunBranchesJson!!).jsonObject
        assertEquals(b.runId, selected.string(u.runId))
    }
    @Test fun webContinuationKeepsTheRunOwnedByNativeGeneration() = runBlocking {
        bridge.project("local", chat())
        val parent = repository.getMessage(bridge.localMessage("local", "b"))!!
        val native = RunEntity("native-run", "local", parent.runId, RunStatus.COMPLETED, null, 1, 1, endedAt = 2, endReason = RunEndReason.MODEL_COMPLETED)
        database.chatDao().insertRun(native)
        database.chatDao().upsertMessage(MessageEntity("native-user", "local", parent.id, "Next", participant = Participant.USER, timestamp = 2,
            runId = native.id, runSequence = 0, consumedAtPass = 0))
        database.chatDao().upsertMessage(MessageEntity("native-answer", "local", "native-user", "Native", participant = Participant.MODEL, timestamp = 3,
            runId = native.id, runSequence = 1))
        bridge.bindMessage("local", "native-user", "nu"); bridge.bindMessage("local", "native-answer", "na")
        val updated = chat(mapOf(
            "nu" to jsonObject("role" to "user".j(), "content" to "Next".j(), "parentId" to "b".j()),
            "na" to jsonObject("role" to "assistant".j(), "content" to "Native".j(), "parentId" to "nu".j()),
            "web-u" to jsonObject("role" to "user".j(), "content" to "Web follow-up".j(), "parentId" to "na".j()),
        ), "web-u")
        bridge.project("local", updated)
        assertEquals(native.id, repository.getMessage("native-answer")!!.runId)
        val web = repository.getMessage(bridge.localMessage("local", "web-u"))!!
        assertEquals("native-answer", web.parentId)
        assertEquals(native.id, repository.getRun(web.runId)!!.parentRunId)
    }
    @Test fun folderMembershipSurvivesTitleListsWithoutFolderIds() = runBlocking {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            val title = """[{"id":"remote-chat","title":"Chat","updated_at":1}]"""
            val pinned = """[{"id":"remote-chat","title":"Chat","updated_at":1}]"""
            val folder = """[{"id":"f","name":"Folder","is_expanded":true}]"""
            val folderPage = """[{"id":"remote-chat","title":"Chat","updated_at":1}]"""
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(title))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("[]"))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(pinned))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(folder))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(folderPage))
            server.start()
            bridge.api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            bridge.refreshChats()
            val owner = bridge.folders.value.chatFolders.keys.single()
            assertEquals("f", bridge.folders.value.chatFolders[owner])
            assertEquals(listOf(owner), bridge.folderPages.value.getValue("f").ids)
            assertTrue(bridge.conversations.getConversation(owner)!!.isPinned)
            assertTrue(bridge.folders.value.drawerKeys(listOf(owner), emptySet(), setOf("f"), mapOf("f" to setOf(owner)))
                .contains("conversation:$owner"))
            val requests = server.requestCount
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(title))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("[]"))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(pinned))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(folder))
            bridge.refreshChats()
            assertEquals("f", bridge.folders.value.chatFolders[owner])
            assertTrue(bridge.conversations.getConversation(owner)!!.isPinned)
            assertEquals(requests + 4, server.requestCount)
            assertTrue(bridge.folders.value.drawerKeys(listOf(owner), emptySet(), setOf("f"), mapOf("f" to setOf(owner)))
                .contains("conversation:$owner"))
        }
    }
    @Test fun uiFoldingPreferenceSurvivesReopeningTheBridge() {
        bridge.setPreference("memory:context:project", false)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val reopened = OpenWebUiBridge(context, SettingsRepository(SettingsManager(context), scope), repository,
            AskUserController(), MemoryManager(context), SkillManager(context), scope)
        assertFalse(reopened.preference("memory:context:project"))
    }

    @Test fun savingExecutionSettingsChangesTheSessionAndCanDisableEverything() = runBlocking {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"cwd":"/work/canonical"}"""))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"id":"remote","chat":{"machine_id":"telegram","working_directory":"/work/canonical","tool_ids":[]}}"""))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"id":"remote","chat":{"machine_id":"","working_directory":"","tool_ids":[]}}"""))
            server.start()
            bridge.api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            bridge.bindChat("local", "remote")
            bridge.saveExecutionSettings("local", OwuExecutionSettings("telegram", "/work/alias", emptyList()))
            assertEquals("/work/canonical", bridge.executionSettings("local").directory)
            val cwd = server.takeRequest()
            assertEquals("/api/v1/machines/telegram/chats/remote/files/cwd", cwd.path)
            assertEquals("/work/alias", wireJson.parseToJsonElement(cwd.body.readUtf8()).jsonObject.string("path"))
            val patch = wireJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject.obj("chat")
            assertEquals("/work/canonical", patch.string("working_directory"))
            bridge.saveExecutionSettings("local", OwuExecutionSettings(directory = "/old", toolIds = emptyList()))
            val disabled = wireJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject.obj("chat")
            assertEquals("", disabled.string("machine_id"))
            assertEquals("", disabled.string("working_directory"))
            assertEquals(JsonArray(emptyList()), disabled["tool_ids"])
            assertEquals(OwuExecutionSettings("", "", emptyList()), bridge.executionSettings("local"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun executionSettingsFollowRemoteEditsAndKeepDisabledTools() {
        bridge.userSettings = jsonObject("ui" to jsonObject("tool_ids" to JsonArray(listOf("search".j()))))
        fun execution(machine: String, directory: String) = OwuChat.parse(jsonObject("id" to "remote".j(),
            "chat" to jsonObject("machine_id" to machine.j(), "working_directory" to directory.j(), "tool_ids" to JsonArray(emptyList()))))
        bridge.rememberChat("local", execution("telegram", "/work"))
        val firstRevision = bridge.executionRevision.value
        assertEquals(OwuExecutionSettings("telegram", "/work", emptyList()), bridge.executionSettings("local"))
        bridge.rememberChat("local", execution("", ""))
        assertTrue(bridge.executionRevision.value > firstRevision)
        assertEquals(OwuExecutionSettings("", "", emptyList()), bridge.executionSettings("local"))
        val disabledRevision = bridge.executionRevision.value
        bridge.rememberChat("local", execution("", ""))
        assertEquals(disabledRevision, bridge.executionRevision.value)
    }

    @Test fun newChatExecutionSettingsSurviveReopeningAndDoNotLeakIntoRemoteChats() = runBlocking {
        val selected = OwuExecutionSettings("telegram", "/work", emptyList())
        bridge.saveExecutionSettings(null, selected)
        bridge.saveGenerationParam(null, "reasoning_effort", "high".j())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val reopened = OpenWebUiBridge(context, SettingsRepository(SettingsManager(context), scope), repository,
            AskUserController(), MemoryManager(context), SkillManager(context), scope)
        assertEquals("high", reopened.generationParams(null).string("reasoning_effort"))
        assertEquals("high", reopened.generationParams("newly-created-local").string("reasoning_effort"))
        assertEquals(selected, reopened.executionSettings(null))
        assertEquals(selected, reopened.executionSettings("newly-created-local"))
        reopened.rememberChat("existing", OwuChat.parse(jsonObject("id" to "remote".j(),
            "chat" to jsonObject("machine_id" to "".j(), "working_directory" to "".j(), "tool_ids" to JsonArray(emptyList())))))
        assertEquals(OwuExecutionSettings("", "", emptyList()), reopened.executionSettings("existing"))
    }

}
