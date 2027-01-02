package com.newoether.agora.ui.chat

import com.newoether.agora.presentation.advancedMaxTokensPresets
import com.newoether.agora.presentation.validGenerationParameters

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.Icons
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.ConversationSettings
import com.newoether.agora.model.ContextBudget
import com.newoether.agora.ui.components.optionClickable
import java.util.Locale

@Composable
fun AdvancedSettingsDialog(
    overrides: ConversationSettings,
    globalDefaults: ConversationSettings,
    saving: Boolean = false,
    saveError: String? = null,
    onSave: (ConversationSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var contextWindow by remember { mutableStateOf(overrides.contextWindow?.let(ContextBudget::normalize)) }
    var contextFollowServer by remember { mutableStateOf(overrides.contextFollowServer ?: overrides.contextWindow?.let { false }) }
    var contextInput by remember { mutableStateOf(overrides.contextWindow?.toString().orEmpty()) }
    var temperature by remember { mutableStateOf(overrides.temperature) }
    var maxTokens by remember { mutableStateOf(overrides.maxTokens) }
    var topP by remember { mutableStateOf(overrides.topP) }
    var frequencyPenalty by remember { mutableStateOf(overrides.frequencyPenalty) }
    var presencePenalty by remember { mutableStateOf(overrides.presencePenalty) }

    fun currentSettings() = overrides.copy(
        contextWindow = contextWindow,
        contextFollowServer = contextFollowServer,
        temperature = temperature,
        maxTokens = maxTokens,
        topP = topP,
        frequencyPenalty = frequencyPenalty,
        presencePenalty = presencePenalty
    )

    var submitted by remember { mutableStateOf(currentSettings()) }
    fun commit() {
        val values = currentSettings()
        if ((contextFollowServer != false || contextInput.isBlank() || ContextBudget.parse(contextInput) != null) &&
            validGenerationParameters(values) && values != submitted) {
            submitted = values
            onSave(values)
        }
    }
    val latestCommit by rememberUpdatedState(::commit)
    LaunchedEffect(currentSettings(), contextInput) {
        kotlinx.coroutines.delay(350)
        commit()
    }
    DisposableEffect(Unit) { onDispose { latestCommit() } }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { commit(); onDismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.advanced_generation_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = {
                contextWindow = null; contextInput = ""; contextFollowServer = null; temperature = null; maxTokens = null
                topP = null; frequencyPenalty = null; presencePenalty = null
                commit()
            }) { Icon(Icons.Rounded.RestartAlt, stringResource(R.string.gen_reset)) }

        }
    }, content = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding())
            ) {
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                saveError?.let { message -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { submitted = overrides; commit() }) { Text(stringResource(R.string.retry)) }
                } }
                val fmt2: (Float) -> String = { v -> String.format(Locale.US, "%.2f", v) }
                val gDefaults = globalDefaults

                com.newoether.agora.ui.settings.SettingsChoiceItem(
                    titleRes = R.string.owu_context_mode, descRes = R.string.owu_context_mode_desc,
                    icon = androidx.compose.material.icons.Icons.Rounded.Memory,
                    selected = contextFollowServer?.let { if (it) "server" else "custom" } ?: "global",
                    choices = listOf("global" to R.string.owu_follow_global, "server" to R.string.owu_follow_server, "custom" to R.string.owu_custom),
                    onSelect = {
                        contextFollowServer = when (it) { "server" -> true; "custom" -> false; else -> null }
                        if (it == "global") { contextWindow = null; contextInput = "" }
                        if (it == "custom" && contextInput.isBlank()) { contextWindow = gDefaults.contextWindow ?: ContextBudget.DEFAULT_TOKENS; contextInput = contextWindow.toString() }
                        commit()
                    },
                )
                if (contextFollowServer == false) {
                OutlinedTextField(
                    value = contextInput, onValueChange = { contextInput = it; contextWindow = ContextBudget.parse(it); if (contextWindow != null) contextFollowServer = false },
                    label = { Text(stringResource(R.string.owu_context_custom)) },
                    placeholder = { Text(gDefaults.contextWindow?.toString().orEmpty()) },
                    isError = contextInput.isNotBlank() && ContextBudget.parse(contextInput) == null,
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                // The existing slider supplies shortcuts; the text input preserves exact values.
                AdvancedParamRow(
                    label = stringResource(R.string.context_window),
                    value = contextWindow?.let(ContextBudget::normalize),
                    defaultVal = gDefaults.contextWindow?.let(ContextBudget::normalize),
                    presets = ContextBudget.PRESETS,
                    format = ContextBudget::compactLabel,
                    onChange = { contextWindow = it; contextInput = it.toString(); contextFollowServer = false },
                    onReset = { contextWindow = null; contextInput = ""; contextFollowServer = null }
                )
                }
                // Temperature
                AdvancedParamRow(
                    label = stringResource(R.string.gen_temperature),
                    value = temperature,
                    defaultVal = gDefaults.temperature,
                    valueRange = 0f..2f,
                    format = fmt2,
                    onChange = { temperature = it },
                    onReset = { temperature = null }
                )
                // Max Tokens
                AdvancedParamRow(
                    label = stringResource(R.string.gen_max_tokens),
                    value = maxTokens,
                    defaultVal = gDefaults.maxTokens,
                    presets = advancedMaxTokensPresets,
                    format = { it.toString() },
                    onChange = { maxTokens = it },
                    onReset = { maxTokens = null }
                )
                // Top P
                AdvancedParamRow(
                    label = stringResource(R.string.gen_top_p),
                    value = topP,
                    defaultVal = gDefaults.topP,
                    valueRange = 0f..1f,
                    format = fmt2,
                    onChange = { topP = it },
                    onReset = { topP = null }
                )
                // Frequency Penalty
                AdvancedParamRow(
                    label = stringResource(R.string.gen_frequency_penalty),
                    value = frequencyPenalty,
                    defaultVal = gDefaults.frequencyPenalty,
                    valueRange = -2f..2f,
                    format = fmt2,
                    onChange = { frequencyPenalty = it },
                    onReset = { frequencyPenalty = null }
                )
                // Presence Penalty
                AdvancedParamRow(
                    label = stringResource(R.string.gen_presence_penalty),
                    value = presencePenalty,
                    defaultVal = gDefaults.presencePenalty,
                    valueRange = -2f..2f,
                    format = fmt2,
                    onChange = { presencePenalty = it },
                    onReset = { presencePenalty = null }
                )
            }
    })
}

/**
 * Parameter row for the Advanced dialog. Always shows value.
 * When value is null, shows the default value passed from global settings.
 * Reset clears the local override (doesn't close dialog).
 */
@Composable
private fun AdvancedParamRow(
    label: String,
    value: Float?,
    defaultVal: Float?,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
    onReset: () -> Unit
) {
    val hasDefault = defaultVal != null
    val sliderPos = value ?: defaultVal ?: (valueRange.start + valueRange.endInclusive) / 2f
    val isOverride = value != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            if (isOverride) {
                Text(
                    text = format(sliderPos),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(
                    text = stringResource(R.string.gen_reset),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.optionClickable(onClick = onReset)
                )
            } else if (hasDefault) {
                Text(
                    text = format(sliderPos),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal
                )
            } else {
                Text(
                    text = stringResource(R.string.gen_not_specified),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Slider(
            value = sliderPos,
            onValueChange = onChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun AdvancedParamRow(
    label: String,
    value: Int?,
    defaultVal: Int?,
    presets: IntArray,
    format: (Int) -> String,
    onChange: (Int) -> Unit,
    onReset: () -> Unit
) {
    fun toIndex(v: Int) = presets.indices.minByOrNull { kotlin.math.abs(presets[it] - v) } ?: 3
    val hasDefault = defaultVal != null
    val effective = value ?: defaultVal ?: 4096
    val index = toIndex(effective)
    val isOverride = value != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            if (isOverride) {
                Text(
                    text = format(value!!),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(
                    text = stringResource(R.string.gen_reset),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.optionClickable(onClick = onReset)
                )
            } else if (hasDefault) {
                Text(
                    text = format(effective),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal
                )
            } else {
                Text(
                    text = stringResource(R.string.gen_not_specified),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Slider(
            value = index.toFloat(),
            // Rounding, not truncation: a tick that lands on 2.999999 must still select preset 3,
            // otherwise dragging skips presets.
            onValueChange = {
                onChange(presets[kotlin.math.round(it).toInt().coerceIn(0, presets.lastIndex)])
            },
            valueRange = 0f..(presets.size - 1).toFloat(),
            steps = presets.size - 2,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
