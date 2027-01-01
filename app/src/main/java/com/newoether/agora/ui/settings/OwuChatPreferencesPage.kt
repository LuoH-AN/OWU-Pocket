package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun OwuChatPreferencesPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    CollapsingSettingsScaffold(title = stringResource(R.string.owu_chat_preferences), onBack = onBack) {
        SettingsGroupColumn {
            OwuPreferenceGroup(viewModel, listOf(
                Triple("autoTags", R.string.owu_auto_tags, true),
                Triple("autoFollowUps", R.string.owu_auto_followups, true),
                Triple("collapseIntermediateSteps", R.string.owu_collapse_steps, true),
                Triple("scrollOnResponseGeneration", R.string.owu_scroll_response, true),
            ))
        }
    }
}

@Composable
private fun OwuPreferenceGroup(viewModel: ChatViewModel, fields: List<Triple<String, Int, Boolean>>) {
    val bridge = viewModel.openWebUi
    val account by bridge.account.collectAsState()
    val settings by bridge.accountSettings.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember(account?.server, account?.id) { mutableStateOf(false) }
    var loaded by remember(account?.server, account?.id) { mutableStateOf(false) }
    var error by remember(account?.server, account?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(account?.server, account?.id) {
        loaded = false
        try { bridge.refreshAccountSettings(); loaded = true }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    SettingsGroup(title = "", items = fields.map { (key, label, fallback) -> {
        val checked = if (key == "title") (settings.obj("ui").obj("title")["auto"] as? JsonPrimitive)?.booleanOrNull ?: fallback
            else (settings.obj("ui")[key] as? JsonPrimitive)?.booleanOrNull ?: fallback
        fun save(value: Boolean) {
            busy = true; error = null
            scope.launch {
                try {
                    bridge.saveAccountUi(key, if (key == "title") jsonObject("auto" to JsonPrimitive(value)) else JsonPrimitive(value))
                    if (key == "title") viewModel.settings.setTitleGenerationEnabled(value)
                    if (key == "scrollOnResponseGeneration") viewModel.settings.setStickToBottom(value)
                    if (key == "hapticFeedback") viewModel.settings.setHapticsEnabled(value)
                    if (key == "collapseIntermediateSteps") viewModel.settings.setToolCallDisplayMode(
                        if (value) com.newoether.agora.model.ToolCallDisplayModes.GROUPED_TIMELINE
                        else com.newoether.agora.model.ToolCallDisplayModes.TIMELINE)
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { busy = false }
            }
        }
        if (key == "title" && loaded) LaunchedEffect(checked) { viewModel.settings.setTitleGenerationEnabled(checked) }
        SettingsItem(headlineContent = { Text(stringResource(label)) },
            leadingContent = { Icon(when (key) {
                "autoTags" -> Icons.Rounded.Label
                "autoFollowUps" -> Icons.Rounded.TipsAndUpdates
                "collapseIntermediateSteps" -> Icons.Rounded.UnfoldLess
                "scrollOnResponseGeneration" -> Icons.Rounded.VerticalAlignBottom
                "title" -> Icons.Rounded.Title
                "hapticFeedback" -> Icons.Rounded.Vibration
                else -> Icons.Rounded.Settings
            }, null) },
            trailingContent = { Switch(checked, { save(it) }, enabled = loaded && !busy) },
            modifier = Modifier.clickable(enabled = loaded && !busy) { save(!checked) })
    } })
    if (busy || !loaded && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
internal fun OwuTitlePreference(viewModel: ChatViewModel) {
    OwuPreferenceGroup(viewModel, listOf(Triple("title", R.string.title_gen_auto, true)))
}

@Composable
internal fun OwuInteractionPreferences(viewModel: ChatViewModel) {
    OwuPreferenceGroup(viewModel, listOf(Triple("hapticFeedback", R.string.owu_haptic_feedback, true)))
}
