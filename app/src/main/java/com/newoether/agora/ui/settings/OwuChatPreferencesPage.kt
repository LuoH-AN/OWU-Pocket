package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

internal class OwuPreferenceEditor(
    val values: JsonObject,
    val ready: Boolean,
    val saving: Boolean,
    val error: String?,
    val save: (String, JsonElement) -> Unit,
) {
    fun checked(key: String, fallback: Boolean): Boolean = (if (key == "title")
        values.obj("title")["auto"] else values[key])?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: fallback
    fun toggle(key: String, checked: Boolean) = save(key,
        if (key == "title") jsonObject("auto" to JsonPrimitive(checked)) else JsonPrimitive(checked))
}

/** Data binding only: the native pages own their rows, grouping and labels. */
@Composable
internal fun rememberOwuPreferenceEditor(viewModel: ChatViewModel): OwuPreferenceEditor {
    val bridge = viewModel.openWebUi
    val account by bridge.account.collectAsState()
    val settings by bridge.accountSettings.collectAsState()
    val scope = rememberCoroutineScope()
    var saving by remember(account?.server, account?.id) { mutableStateOf(false) }
    var ready by remember(account?.server, account?.id) { mutableStateOf(false) }
    var error by remember(account?.server, account?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(account?.server, account?.id) {
        try { bridge.refreshAccountSettings(); ready = true }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    return OwuPreferenceEditor(settings.obj("ui"), ready, saving, error) { key, value ->
        if (!saving) {
            saving = true; error = null
            scope.launch {
                try { bridge.saveAccountUi(key, value) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { saving = false }
            }
        }
    }
}

@Composable
internal fun OwuPreferenceRow(editor: OwuPreferenceEditor, key: String, title: Int,
    icon: ImageVector, fallback: Boolean = true, description: Int? = null) {
    val checked = editor.checked(key, fallback)
    SettingsItem(headlineContent = { Text(stringResource(title)) },
        supportingContent = description?.let { { Text(stringResource(it)) } },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Switch(checked, { editor.toggle(key, it) }, enabled = editor.ready && !editor.saving) },
        modifier = Modifier.clickable(enabled = editor.ready && !editor.saving) { editor.toggle(key, !checked) })
}

@Composable
internal fun OwuChatPreferencesPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val editor = rememberOwuPreferenceEditor(viewModel)
    CollapsingSettingsScaffold(title = stringResource(R.string.owu_chat_preferences), onBack = onBack) {
        SettingsGroupColumn {
            SettingsGroup(title = stringResource(R.string.owu_chat_preferences), items = listOf({
                OwuPreferenceRow(editor, "autoTags", R.string.owu_auto_tags, Icons.Rounded.Label)
            }, {
                OwuPreferenceRow(editor, "autoFollowUps", R.string.owu_auto_followups, Icons.Rounded.TipsAndUpdates)
            }, {
                OwuPreferenceRow(editor, "collapseIntermediateSteps", R.string.owu_collapse_steps, Icons.Rounded.UnfoldLess)
            }, {
                OwuPreferenceRow(editor, "scrollOnResponseGeneration", R.string.stick_to_bottom, Icons.Rounded.VerticalAlignBottom,
                    description = R.string.stick_to_bottom_desc)
            }))
            editor.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
internal fun OwuInteractionPreferences(viewModel: ChatViewModel) {
    val editor = rememberOwuPreferenceEditor(viewModel)
    OwuPreferenceRow(editor, "hapticFeedback", R.string.haptic_feedback, Icons.Rounded.Vibration,
        description = R.string.haptic_feedback_desc)
    editor.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
