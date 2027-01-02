package com.newoether.agora.ui.chat

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.*

internal val LocalOwuUiPreferences = staticCompositionLocalOf { JsonObject(emptyMap()) }
internal fun JsonObject.owuFlag(key: String, fallback: Boolean = true): Boolean = (get(key) as? JsonPrimitive)?.booleanOrNull ?: fallback

internal fun owuFlagValue(values: JsonObject, key: String, fallback: Boolean) = values.owuFlag(key, fallback)
