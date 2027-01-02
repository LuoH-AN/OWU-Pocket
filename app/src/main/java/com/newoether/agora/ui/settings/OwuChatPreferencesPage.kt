package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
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
    val retry: () -> Unit,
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
    fun refresh() { scope.launch {
        ready = false; error = null
        try { bridge.refreshAccountSettings(); ready = true }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    } }
    LaunchedEffect(account?.server, account?.id) { if (account != null) refresh() }
    return OwuPreferenceEditor(settings.obj("ui"), ready, saving, error, save = { key, value ->
        if (!saving) {
            saving = true; error = null
            val target = account
            val client = bridge.api
            scope.launch {
                try { check(target?.id == bridge.account.value?.id && target?.server == bridge.account.value?.server) { "OpenWebUI 连接已切换" }; bridge.saveAccountUi(key, value, client) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { saving = false }
            }
        }
    }, retry = ::refresh)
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
                OwuPreferenceRow(editor, "expandDetails", R.string.owu_pref_expand_details, Icons.Rounded.UnfoldMore)
            }, {
                OwuPreferenceRow(editor, "scrollOnResponseGeneration", R.string.stick_to_bottom, Icons.Rounded.VerticalAlignBottom)
            }, {
                OwuPreferenceRow(editor, "temporaryChatByDefault", R.string.owu_pref_temporary_default, Icons.Rounded.Timer, false)
            }, {
                OwuPreferenceRow(editor, "renderMarkdownInUserMessages", R.string.owu_pref_user_markdown, Icons.Rounded.Code, false)
            }, {
                OwuPreferenceRow(editor, "renderMarkdownInAssistantMessages", R.string.owu_pref_assistant_markdown, Icons.Rounded.Code)
            }, {
                OwuPreferenceRow(editor, "collapseCodeBlocks", R.string.owu_pref_collapse_code, Icons.Rounded.UnfoldLess, false)
            }, {
                OwuPreferenceRow(editor, "responseAutoCopy", R.string.owu_pref_auto_copy, Icons.Rounded.ContentCopy, false)
            }))
            SettingsGroup(title = stringResource(R.string.owu_input_preferences), items = listOf({
                OwuPreferenceRow(editor, "ctrlEnterToSend", R.string.owu_pref_ctrl_enter, Icons.Rounded.Keyboard, false)
            }, {
                OwuPreferenceRow(editor, "showFormattingToolbar", R.string.owu_pref_format_toolbar, Icons.Rounded.FormatBold, false)
            }, {
                OwuPreferenceRow(editor, "enableMessageQueue", R.string.owu_pref_message_queue, Icons.Rounded.Queue)
            }, {
                OwuPreferenceRow(editor, "largeTextAsFile", R.string.owu_pref_large_text_file, Icons.Rounded.AttachFile, false)
            }, {
                OwuPreferenceRow(editor, "insertFollowUpPrompt", R.string.owu_pref_insert_followup, Icons.Rounded.Edit)
            }, {
                OwuPreferenceRow(editor, "keepFollowUpPrompts", R.string.owu_pref_keep_followup, Icons.Rounded.Chat, false)
            }))
            SettingsGroup(title = stringResource(R.string.owu_web_input_preferences), items = listOf(
                Triple("richTextInput", R.string.owu_pref_rich_input, true),
                Triple("showInputSelections", R.string.owu_pref_input_selections, true),
                Triple("insertPromptAsRichText", R.string.owu_pref_rich_prompt, false),
                Triple("promptAutocomplete", R.string.owu_pref_prompt_autocomplete, true),
                Triple("insertSuggestionPrompt", R.string.owu_pref_insert_suggestion, false),
                Triple("regenerateMenu", R.string.owu_pref_regenerate_menu, true),
                Triple("copyFormatted", R.string.owu_pref_copy_formatted, false)
            ).map { (key, label, fallback) -> { OwuPreferenceRow(editor, key, label, Icons.Rounded.Tune, fallback) } })
            SettingsGroup(title = stringResource(R.string.owu_web_display_preferences), items = listOf(
                Triple("displayMultiModelResponsesInTabs", R.string.owu_pref_model_tabs, false),
                Triple("chatFadeStreamingText", R.string.owu_pref_stream_fade, true),
                Triple("chatBubble", R.string.owu_pref_chat_bubble, true),
                Triple("widescreenMode", R.string.owu_pref_widescreen, false),
                Triple("showUsername", R.string.owu_pref_username, false),
                Triple("detectArtifacts", R.string.owu_pref_artifacts, true),
                Triple("chatHoverPreview", R.string.owu_pref_hover_preview, false),
                Triple("renderMarkdownInPreviews", R.string.owu_pref_preview_markdown, true),
                Triple("splitLargeChunks", R.string.owu_pref_split_chunks, false),
                Triple("scrollOnBranchChange", R.string.owu_pref_branch_scroll, true),
                Triple("showChatTitleInTab", R.string.owu_pref_tab_title, true),
                Triple("showFloatingActionButtons", R.string.owu_pref_floating_buttons, false),
                Triple("stylizedPdfExport", R.string.owu_pref_styled_pdf, false)
            ).map { (key, label, fallback) -> { OwuPreferenceRow(editor, key, label, Icons.Rounded.Tune, fallback) } })
            if (editor.saving || !editor.ready) LinearProgressIndicator(Modifier.fillMaxWidth())
            editor.error?.let { OwuStatusCard(it, true, editor.retry) }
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
