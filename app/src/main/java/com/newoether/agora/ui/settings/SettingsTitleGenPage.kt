package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.modelAliasDisplayName
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel

@Composable
fun SettingsTitleGenPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val editor = rememberOwuPreferenceEditor(viewModel)
    val enabled by viewModel.settings.titleGenerationEnabled.collectAsState()
    val model by viewModel.settings.titleGenerationModel.collectAsState()
    val prompt by viewModel.settings.titleGenerationPrompt.collectAsState()
    val notifications by viewModel.settings.titleGenerationNotificationsEnabled.collectAsState()
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    val models by viewModel.settings.enabledModels.collectAsState()
    var modelMenu by remember { mutableStateOf(false) }
    var editingPrompt by remember { mutableStateOf(false) }
    val titleGenEnabled = editor.checked("title", enabled)
    CollapsingSettingsScaffold(title = stringResource(R.string.settings_title_gen), onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = stringResource(R.string.settings_title_gen), items = buildList {
                add { OwuPreferenceRow(editor, "title", R.string.title_gen_auto, Icons.Rounded.Title,
                    fallback = enabled, description = R.string.title_gen_auto_desc) }
                if (titleGenEnabled) add {
                Box {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.title_gen_model)) },
                        supportingContent = { Text(model?.let { modelAliasDisplayName(it, aliases, providers) } ?: stringResource(R.string.title_gen_current_model), maxLines = 1) },
                        leadingContent = { Icon(Icons.Rounded.Layers, null) }, modifier = Modifier.clickable { modelMenu = true })
                    AgoraDropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.title_gen_current_model)) }, leadingIcon = { if (model == null) Icon(Icons.Rounded.Check, null) },
                            onClick = { viewModel.settings.setTitleGenerationModel(null); modelMenu = false })
                        models.forEach { id ->
                            AgoraDropdownMenuItem(text = { Text(modelAliasDisplayName(id, aliases, providers)) }, leadingIcon = { if (model == id) Icon(Icons.Rounded.Check, null) },
                                onClick = { viewModel.settings.setTitleGenerationModel(id); modelMenu = false })
                        }
                    }
                }
                }
                add {
                SettingsItem(headlineContent = { Text(stringResource(R.string.title_gen_notifications)) },
                    supportingContent = { Text(stringResource(R.string.title_gen_notifications_desc)) }, leadingContent = { Icon(Icons.Rounded.Notifications, null) },
                    trailingContent = { Switch(notifications, viewModel.settings::setTitleGenerationNotificationsEnabled) },
                    modifier = Modifier.clickable { viewModel.settings.setTitleGenerationNotificationsEnabled(!notifications) })
                }
            })
            SettingsGroup(title = stringResource(R.string.advanced_title), items = listOf {
                PromptSettingItem(title = stringResource(R.string.title_gen_prompt),
                    description = stringResource(R.string.title_gen_prompt_desc), prompt = prompt,
                    onClick = { editingPrompt = true })
            })
            editor.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    if (editingPrompt) PromptEditDialog(title = stringResource(R.string.title_gen_prompt), initialPrompt = prompt,
        onDismiss = { editingPrompt = false }, onSave = viewModel.settings::setTitleGenerationPrompt)
}
