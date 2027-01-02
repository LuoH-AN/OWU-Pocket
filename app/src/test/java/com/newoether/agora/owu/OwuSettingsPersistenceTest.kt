package com.newoether.agora.owu

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.newoether.agora.data.*
import com.newoether.agora.data.local.ChatDatabase
import com.newoether.agora.data.repository.*
import com.newoether.agora.presentation.withGenerationParameters
import com.newoether.agora.viewmodel.AskUserController
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OwuSettingsPersistenceTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    @Before fun clear() { runBlocking { context.dataStore.edit { it.clear() } } }
    @Test fun anExistingExplicitBudgetRemainsCustomAfterUpgrade() = runBlocking {
        val manager = SettingsManager(context)
        assertTrue(manager.contextFollowServer.first())
        manager.saveMaxContextWindow(2_500_000)
        assertFalse(SettingsManager(context).contextFollowServer.first())
        manager.saveContextFollowServer(true)
        assertTrue(manager.contextFollowServer.first())
    }
    @Test fun largerBudgetModeAndConversationOverrideSurviveReopening() = runBlocking {
        val manager = SettingsManager(context)
        manager.saveMaxContextWindow(4_194_304); manager.saveContextFollowServer(false)
        val override = ConversationSettings(thinkingEnabled = false).withGenerationParameters(ConversationSettings(contextWindow = 2_500_000, contextFollowServer = false))
        manager.saveConversationSettings("chat", override)
        val reopened = SettingsManager(context)
        assertEquals(4_194_304, reopened.maxContextWindow.first()); assertFalse(reopened.contextFollowServer.first())
        assertEquals(override, reopened.conversationSettings.first()["chat"])
        assertEquals(2_500_000, override.contextWindow); assertEquals(false, override.contextFollowServer)
        assertEquals(false, override.thinkingEnabled)
    }
    @Test fun refreshChangesServerNamesWithoutOverwritingUserAliases() = runBlocking {
        val manager = SettingsManager(context)
        val id = "$OPEN_WEB_UI_ID:model"
        manager.saveModelAliases(mapOf(id to "Old server name"))
        manager.synchronizeOwuModelNames(mapOf(id to "Model · Codex"), mapOf(id to "Old server name"))
        assertEquals("Model · Codex", manager.modelAliases.first()[id])
        manager.updateModelAlias(id, "My model")
        manager.synchronizeOwuModelNames(mapOf(id to "Updated model · Codex"), mapOf(id to "Updated model"))
        assertEquals("My model", SettingsManager(context).modelAliases.first()[id])
        manager.updateModelAlias(id, "")
        assertEquals("Updated model · Codex", manager.modelAliases.first()[id])
    }
    @Test fun oldDefaultIsRemovedWhileUserEditedPromptRemains() = runBlocking {
        val manager = SettingsManager(context)
        val user = SystemPromptEntry(id = "custom", title = "My prompt", content = "Use my rules")
        manager.saveSystemPrompts(listOf(DefaultSystemPrompt.create(java.util.Locale.ENGLISH), user))
        manager.setActiveSystemPromptId(user.id)
        manager.initializeOpenWebUi()
        val prompts = manager.systemPrompts.first()
        assertEquals(listOf("owu-follow-server", "custom"), prompts.map { it.id })
        assertEquals("Use my rules", prompts.last().content)
        assertEquals(user.id, manager.activeSystemPromptId.first())
    }
    @Test fun promptSaveWaitsForServerAndRefreshPreservesStructure() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val database = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repository = SettingsRepository(SettingsManager(context), scope)
            repository.awaitInitialLoad()
            val bridge = OpenWebUiBridge(context, repository, ConversationRepository(database.chatDao(), database, scheduleMaintenance = {}),
                AskUserController(), MemoryManager(context), SkillManager(context), scope)
            MockWebServer().use { server ->
                val draft = SystemPromptEntry(id = "draft", title = "Rules")
                val system = listOf(PromptTemplateItem(type = PromptItemType.CUSTOM, value = "Be concise."))
                val saved = draft.copy(content = "Be concise.", systemItems = system, userItems = listOf(PredefinedVariables.promptItem()))
                val remote = jsonObject("id" to "remote".j(), "command" to "android_draft".j(), "name" to "Rules".j(), "content" to "Be concise.".j(),
                    "data" to jsonObject("agora_template" to wireJson.encodeToJsonElement(saved)))
                server.enqueue(MockResponse().setBody(remote.toString()))
                server.enqueue(MockResponse().setBody(jsonObject("items" to JsonArray(listOf(remote))).toString()))
                server.enqueue(MockResponse().setBody("""{"items":[]}"""))
                server.start()
                bridge.api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "fixture")
                withTimeout(10_000) { bridge.savePrompt(draft, "Rules", system, listOf(PredefinedVariables.promptItem()), emptyList()) }
                assertEquals("/api/v1/prompts/create", server.takeRequest().path)
                withTimeout(10_000) { bridge.refreshPrompts() }
                assertEquals(system, repository.systemPrompts.value.single().systemItems)
                assertEquals("draft", repository.systemPrompts.value.single().id)
            }
        } finally { scope.cancel(); database.close() }
    }
}
