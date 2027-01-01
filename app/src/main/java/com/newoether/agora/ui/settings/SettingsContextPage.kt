package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.model.ContextBudget
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.optionClickable
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
fun SettingsContextPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val window by viewModel.settings.maxContextWindow.collectAsState()
    val followServer by viewModel.settings.contextFollowServer.collectAsState()
    val percent by viewModel.settings.contextCompactThresholdPercent.collectAsState()
    val visualize by viewModel.settings.visualizeContextRollout.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    val scope = rememberCoroutineScope()
    var config by remember(account?.server, account?.id) { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val admin = account?.role == "admin"
    fun update(patch: JsonObject) {
        if (busy) return
        busy = true
        scope.launch {
            try { config = checkNotNull(viewModel.openWebUi.api).updateChatConfig(patch); error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(account?.server, account?.id) {
        try { config = viewModel.openWebUi.api?.chatConfig() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    CollapsingSettingsScaffold(title = stringResource(R.string.context_title), onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = stringResource(R.string.context_window_default), items = listOf({
                SettingsChoiceItem(R.string.owu_context_mode, R.string.owu_context_mode_desc, Icons.Rounded.Memory,
                    if (followServer) "server" else "custom",
                    listOf("server" to R.string.owu_follow_server, "custom" to R.string.owu_custom),
                    onSelect = { viewModel.settings.setContextFollowServer(it == "server") })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_context_custom)) },
                    supportingContent = { Text("${ContextBudget.compactLabel(window)} · $window tokens") },
                    leadingContent = { Icon(Icons.Rounded.Edit, null) },
                    modifier = Modifier.clickable { editing = "budget" })
            }, {
                val presets = ContextBudget.PRESETS
                var index by remember(window) { mutableFloatStateOf(presets.indices.minBy { kotlin.math.abs(presets[it].toLong() - window) }.toFloat()) }
                ContextSliderItem(Icons.Rounded.Memory, stringResource(R.string.context_window), stringResource(R.string.owu_context_input_hint),
                    ContextBudget.compactLabel(presets[index.toInt().coerceIn(0, presets.lastIndex)]), index,
                    0f..presets.lastIndex.toFloat(), presets.size - 2,
                    { index = kotlin.math.round(it) }, {
                        viewModel.settings.setMaxContextWindow(presets[index.toInt()]); viewModel.settings.setContextFollowServer(false)
                    })
            }, {
                var draft by remember(percent) { mutableFloatStateOf(percent.toFloat()) }
                ContextSliderItem(Icons.Rounded.Compress, stringResource(R.string.context_compact_threshold), stringResource(R.string.owu_context_threshold_desc),
                    "${draft.toInt()}%", draft, 50f..100f, 49, { draft = it }, { viewModel.settings.setContextCompactThresholdPercent(draft.toInt()) })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.context_visualize)) },
                    supportingContent = { Text(stringResource(R.string.owu_context_usage_desc)) },
                    trailingContent = { Switch(visualize, viewModel.settings::setVisualizeContextRollout) })
            }))
            SettingsGroup(title = stringResource(R.string.owu_context_server), items = buildList {
                add {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.owu_context_server_cap)) },
                        supportingContent = { Text(config?.get("CONTEXT_COMPACTION_TOKEN_CAP")?.toString() ?: stringResource(R.string.owu_context_usage_desc)) },
                        modifier = Modifier.clickable(enabled = admin && !busy) { editing = "CONTEXT_COMPACTION_TOKEN_CAP" })
                }
                add {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.context_compact_auto)) },
                        supportingContent = { Text(stringResource(R.string.owu_context_server_desc)) },
                        trailingContent = { Switch(config?.flag("ENABLE_CONTEXT_COMPACTION") == true,
                            { update(jsonObject("ENABLE_CONTEXT_COMPACTION" to JsonPrimitive(it))) }, enabled = admin && config != null && !busy) })
                }
                for ((key, label) in listOf("CONTEXT_COMPACTION_TOKEN_THRESHOLD" to R.string.context_compact_threshold,
                    "CONTEXT_COMPACTION_MODEL" to R.string.context_compact_model,
                    "CONTEXT_COMPACTION_RETENTION_PERCENTAGE" to R.string.owu_context_retention)) add {
                    SettingsItem(headlineContent = { Text(stringResource(label)) },
                        supportingContent = { Text(config?.get(key)?.jsonPrimitive?.contentOrNull.orEmpty()) },
                        modifier = Modifier.clickable(enabled = admin && config != null && !busy) { editing = key })
                }
                add {
                    PromptSettingItem(stringResource(R.string.context_compact_prompt), stringResource(R.string.owu_context_server_desc),
                        config?.string("CONTEXT_COMPACTION_PROMPT_TEMPLATE").orEmpty(),
                        onClick = { if (admin && config != null && !busy) editing = "CONTEXT_COMPACTION_PROMPT_TEMPLATE" })
                }
                add {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.owu_refresh)) }, modifier = Modifier.clickable(enabled = !busy) {
                        scope.launch {
                            try { config = checkNotNull(viewModel.openWebUi.api).chatConfig(); error = null }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { error = failure.message }
                        }
                    })
                }
            })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    editing?.let { key ->
        val numeric = key == "budget" || key.endsWith("TOKEN_CAP") || key.endsWith("TOKEN_THRESHOLD")
        val retention = key.endsWith("RETENTION_PERCENTAGE")
        PromptEditDialog(title = stringResource(if (key == "budget") R.string.owu_context_custom else R.string.owu_context_server),
            initialPrompt = if (key == "budget") window.toString() else config?.get(key)?.jsonPrimitive?.contentOrNull.orEmpty(),
            onDismiss = { editing = null },
            validate = { when { numeric -> ContextBudget.parse(it) != null; retention -> it.toIntOrNull() in 10..50; else -> true } },
            singleLine = !key.endsWith("PROMPT_TEMPLATE"),
            hint = if (numeric) stringResource(R.string.owu_context_input_hint) else null,
            onSave = { value ->
                if (key == "budget") { viewModel.settings.setMaxContextWindow(ContextBudget.parse(value)!!); viewModel.settings.setContextFollowServer(false) }
                else update(jsonObject(key to when { numeric -> JsonPrimitive(ContextBudget.parse(value)!!); retention -> JsonPrimitive(value.toInt()); else -> value.j() }))
            })
    }
}

@Composable
internal fun CompactModelItem(
    label: String,
    provider: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    SettingsItem(
        headlineContent = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        supportingContent = provider?.let {
            {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        },
        leadingContent = { RadioButton(selected = selected, onClick = onClick) },
        modifier = Modifier.optionClickable(onClick = onClick),
    )
}

@Composable
private fun ContextSliderItem(
    icon: ImageVector,
    label: String,
    description: String,
    displayValue: String,
    sliderValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = displayValue,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Slider(
                    value = sliderValue,
                    onValueChange = onValueChange,
                    valueRange = valueRange,
                    steps = steps,
                    onValueChangeFinished = onValueChangeFinished,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }
        }
    }
}
