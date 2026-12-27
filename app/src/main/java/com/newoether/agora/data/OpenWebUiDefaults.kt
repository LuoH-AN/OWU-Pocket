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
