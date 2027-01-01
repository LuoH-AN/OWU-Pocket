package com.newoether.agora.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.newoether.agora.owu.OwuEndpoint
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

const val OPEN_WEB_UI_NAME = "Open Web UI"
const val OPEN_WEB_UI_ID = "custom-provider-8c0b51dd-09ef-4f84-b813-e1ef5b6281d9"

/** Adds the OWU connection through the unchanged Provider editor, once, without rewriting user settings. */
internal suspend fun SettingsManager.initializeOpenWebUi() {
    context.dataStore.edit { prefs ->
        for (setting in listOf(PROXY_ENABLED, SHELL_ENABLED, SANDBOX_ENABLED, AUTOMATION_TOOLS_ENABLED,
            EXACT_EXECUTION_ENABLED, SUBAGENT_TOOLS_ENABLED, TODO_ENABLED, WEB_SEARCH_ENABLED, AUTO_BACKUP_ENABLED)) {
            prefs[setting] = false
        }
        prefs[booleanPreferencesKey("webui_enabled")] = false
        prefs[MANUAL_SEARCH_METHOD] = com.newoether.agora.util.Constants.SEARCH_METHOD_KEYWORD
        prefs.remove(ACTIVE_EMBEDDING_MODEL_ID)
        prefs[ENABLED_MODELS] = prefs[ENABLED_MODELS].orEmpty().filter { it.startsWith("$OPEN_WEB_UI_ID:") }.toSet()
        if (prefs[SELECTED_MODEL]?.startsWith("$OPEN_WEB_UI_ID:") == false) prefs.remove(SELECTED_MODEL)
        val cleaned = booleanPreferencesKey("owu_prompt_defaults_v2")
        if (prefs[cleaned] != true) {
            val prompts = Json.decodeFromString<List<SystemPromptEntry>>(prefs[SYSTEM_PROMPTS_JSON] ?: "[]")
            val kept = prompts.filterNot { DefaultSystemPrompt.isUnmodifiedBuiltIn(it) || it.id.startsWith("owu-knowledge-") }
            val follow = SystemPromptEntry(id = "owu-follow-server", title = context.getString(com.newoether.agora.R.string.owu_follow_server))
            prefs[SYSTEM_PROMPTS_JSON] = Json.encodeToString(listOf(follow) + kept)
            if (prefs[ACTIVE_SYSTEM_PROMPT_ID] == null || kept.none { it.id == prefs[ACTIVE_SYSTEM_PROMPT_ID] }) prefs[ACTIVE_SYSTEM_PROMPT_ID] = follow.id
            prefs[cleaned] = true
        }
        val initialized = booleanPreferencesKey("open_web_ui_initialized_v1")
        if (prefs[initialized] == true) return@edit
        val customs = Json.decodeFromString<List<CustomProviderConfig>>(prefs[CUSTOM_PROVIDERS_JSON] ?: "[]")
        if (customs.none { it.id == OPEN_WEB_UI_ID || it.name == OPEN_WEB_UI_NAME }) {
            prefs[CUSTOM_PROVIDERS_JSON] = Json.encodeToString(customs + CustomProviderConfig(name = OPEN_WEB_UI_NAME, id = OPEN_WEB_UI_ID))
            val urls = Json.decodeFromString<Map<String, String>>(prefs[PROVIDER_BASE_URLS] ?: "{}")
            prefs[PROVIDER_BASE_URLS] = Json.encodeToString(urls + (OPEN_WEB_UI_NAME to OwuEndpoint.LOCAL))
        }
        prefs[initialized] = true
    }
}
