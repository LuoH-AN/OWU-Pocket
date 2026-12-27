package com.newoether.agora.screenshot

import com.newoether.agora.AgoraApplication
import com.newoether.agora.data.ApiKeyEntry
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.OPEN_WEB_UI_NAME
import com.newoether.agora.data.initializeOpenWebUi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch

/** Test-only account for the isolated Actions fixture; no real credentials or model calls. */
object OpenWebUiFixture {
    fun seed(application: AgoraApplication) = runBlocking {
        val container = application.awaitContainer() ?: error("Database unavailable")
        val settings = container.settingsManager
        settings.initializeOpenWebUi()
        settings.saveAppLanguage("en")
        settings.saveOnboardingCompleted(true)
        settings.saveThemeMode("DARK")
        settings.saveReduceMotion(true)
        settings.saveProviderBaseUrl(OPEN_WEB_UI_NAME, "http://127.0.0.1:8089")
        settings.saveApiKeys(listOf(ApiKeyEntry(id = "owu-fixture", name = "Actions fixture", key = "sk-fixture-token", provider = OPEN_WEB_UI_NAME)))
        settings.setActiveApiKeyId(OPEN_WEB_UI_NAME, "owu-fixture")
        val model = "$OPEN_WEB_UI_ID:fixture-model"
        settings.saveAvailableModels(OPEN_WEB_UI_NAME, listOf(model))
        settings.saveEnabledModels(setOf(model))
        settings.saveSelectedModel(model)
        settings.saveModelAliases(mapOf(model to "OWU fixture"))
        container.openWebUi.scope.launch { container.openWebUi.connection("http://127.0.0.1:8089", "sk-fixture-token", interactive = true) }
    }
}
