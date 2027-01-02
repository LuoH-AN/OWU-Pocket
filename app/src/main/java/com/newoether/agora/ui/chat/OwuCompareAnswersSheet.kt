package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.modelDisplayName
import com.newoether.agora.data.modelProviderNameShown
import com.newoether.agora.owu.*
import com.newoether.agora.ui.chat.bottombar.ComposerModelMenuItem
import com.newoether.agora.ui.chat.message.MessageItem
import com.newoether.agora.ui.chat.message.SegmentAppearanceRegistry
import com.newoether.agora.ui.common.LocalAgoraHaptics
import com.newoether.agora.ui.components.*
import com.newoether.agora.ui.settings.SettingsSelectionPill
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun OwuCompareAnswersSheet(viewModel: ChatViewModel, owner: String, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val revision by viewModel.openWebUi.messageSync.revision.collectAsState()
    val snapshots by viewModel.openWebUi.messageSync.snapshots.collectAsState()
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    val providerNames by viewModel.settings.modelProviderNames.collectAsState()
    val scope = rememberCoroutineScope()
    val leftScroll = rememberScrollState()
    val rightScroll = rememberScrollState()
    val registry = remember { SegmentAppearanceRegistry() }
    val haptics = LocalAgoraHaptics.current
    var error by remember(owner, account?.id, account?.server) { mutableStateOf<String?>(null) }
    var busy by remember(owner, account?.id, account?.server) { mutableStateOf(false) }
    val saved = remember(owner, account?.id, account?.server) { viewModel.openWebUi.messageSync.comparison(owner) }
    var questionId by remember(owner, account?.id, account?.server) { mutableStateOf(saved.question) }
    var questionMenu by remember { mutableStateOf(false) }
    var single by remember(owner, account?.id, account?.server) { mutableStateOf(saved.single) }
    var leftId by remember(questionId) { mutableStateOf(saved.first.takeIf { questionId == saved.question }) }
    var rightId by remember(questionId) { mutableStateOf(saved.second.takeIf { questionId == saved.question }) }
    fun load() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { viewModel.openWebUi.load(owner) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(owner, account?.id, account?.server) { load() }
    val chat = remember(owner, revision, snapshots) { snapshots[owner] ?: viewModel.openWebUi.remoteChats[owner] }
    val questions = chat?.messages?.values?.filter { it.string("role") == "user" }
        ?.sortedWith(compareBy<JsonObject> { it.string("timestamp").toLongOrNull() ?: 0L }.thenBy { it.string("id") }).orEmpty()
    LaunchedEffect(questions.map { it.string("id") }) {
        if (questions.isEmpty()) return@LaunchedEffect
        if (questions.none { it.string("id") == questionId }) questionId = chat?.branch()?.lastOrNull { it.string("role") == "user" }?.string("id")
            ?: questions.lastOrNull()?.string("id")
    }
    val question = questions.firstOrNull { it.string("id") == questionId }
    val answers = chat?.messages?.values?.filter { it.string("role") == "assistant" && it.string("parentId") == questionId }
        ?.sortedWith(compareBy<JsonObject> { it.string("timestamp").toLongOrNull() ?: 0L }.thenBy { it.string("id") }).orEmpty()
    val left = answers.firstOrNull { it.string("id") == leftId }
        ?: answers.firstOrNull { it.string("id") == chat?.currentId } ?: answers.firstOrNull()
    val right = answers.firstOrNull { it.string("id") == rightId && it !== left } ?: answers.firstOrNull { it !== left }
    fun persist(question: String? = questionId, first: String? = left?.string("id"), second: String? = right?.string("id"), mode: Boolean = single) {
        if (account?.id == viewModel.openWebUi.account.value?.id && account?.server == viewModel.openWebUi.account.value?.server)
            viewModel.openWebUi.messageSync.saveComparison(owner, OwuComparisonSettings(question, first, second, mode))
    }
    LaunchedEffect(questionId, answers.map { it.string("id") }) {
        if (answers.isEmpty()) return@LaunchedEffect
        leftId = left?.string("id"); rightId = right?.string("id"); persist()
        leftScroll.scrollTo(0); rightScroll.scrollTo(0)
    }
    fun modelLabel(answer: JsonObject): String {
        val model = answer.string("selectedModelId").ifBlank { answer.string("model") }
        val id = "$OPEN_WEB_UI_ID:$model"
        return modelDisplayName(id, aliases, providers, modelProviderNameShown(id, providerNames))
    }
    val labels = answers.associate { answer ->
        val name = modelLabel(answer)
        val sameModel = answers.filter { modelLabel(it) == name }
        answer.string("id") to if (sameModel.size > 1) "$name · ${sameModel.indexOf(answer) + 1}" else name
    }
    val comparing = !single && right != null
    SmoothBottomSheet(state = rememberSmoothBottomSheetState(SmoothBottomSheetValue.Expanded), onDismissRequest = onDismiss,
        contentAtTop = { leftScroll.value == 0 && (!comparing || rightScroll.value == 0) }, header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.owu_compare_answers), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(enabled = answers.size > 1, onClick = { single = !single; persist(mode = single); haptics.selection() }) {
                    Icon(if (comparing) Icons.Rounded.ViewAgenda else Icons.Rounded.ViewColumn,
                        stringResource(if (comparing) R.string.owu_switch_answers else R.string.owu_compare_two))
                }
            }
            if (questions.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                TextButton(onClick = { questionMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                        Text(stringResource(R.string.owu_compare_question, questions.indexOfFirst { it === question } + 1, questions.size),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(plainOwuUserText(contentText(question?.get("content"))), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Rounded.KeyboardArrowDown, null)
                }
                AgoraDropdownMenu(questionMenu, { questionMenu = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    questions.forEachIndexed { index, candidate ->
                        ComposerModelMenuItem("${index + 1}. ${plainOwuUserText(contentText(candidate["content"]))}", candidate === question,
                            onClick = { questionId = candidate.string("id"); persist(question = questionId, first = null, second = null); questionMenu = false; haptics.selection() })
                    }
                }
            }

        }, content = {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { message -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = ::load, enabled = !busy) { Text(stringResource(R.string.retry)) }
                } }
                if (!busy && error == null && answers.isEmpty()) Text(stringResource(R.string.owu_no_answers), Modifier.padding(8.dp))
                if (left != null) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val chooseLeft: (String) -> Unit = { id ->
                        if (id == right?.string("id")) rightId = left.string("id")
                        leftId = id; persist(first = id, second = rightId); haptics.selection(); scope.launch { leftScroll.scrollTo(0) }
                    }
                    val chooseRight: (String) -> Unit = { id ->
                        if (id == left.string("id")) leftId = right?.string("id")
                        rightId = id; persist(first = leftId, second = id); haptics.selection(); scope.launch { rightScroll.scrollTo(0) }
                    }
                    if (comparing && right != null && maxWidth >= 600.dp) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OwuCompareAnswerPane(left, answers, labels, registry, leftScroll, chooseLeft, Modifier.weight(1f).fillMaxHeight())
                        VerticalDivider()
                        OwuCompareAnswerPane(right, answers, labels, registry, rightScroll, chooseRight, Modifier.weight(1f).fillMaxHeight())
                    } else if (comparing && right != null) Column(Modifier.fillMaxSize()) {
                        OwuCompareAnswerPane(left, answers, labels, registry, leftScroll, chooseLeft, Modifier.weight(1f).fillMaxWidth())
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        OwuCompareAnswerPane(right, answers, labels, registry, rightScroll, chooseRight, Modifier.weight(1f).fillMaxWidth())
                    } else OwuCompareAnswerPane(left, answers, labels, registry, leftScroll, chooseLeft, Modifier.fillMaxSize())
                }
            }
        })
}

@Suppress("DEPRECATION")
@Composable
private fun OwuCompareAnswerPane(answer: JsonObject, answers: List<JsonObject>, labels: Map<String, String>, registry: SegmentAppearanceRegistry,
    scroll: androidx.compose.foundation.ScrollState, onChoose: (String) -> Unit, modifier: Modifier) {
    val clipboard = LocalClipboardManager.current
    val haptics = LocalAgoraHaptics.current
    var menu by remember { mutableStateOf(false) }
    val message = agoraMessage(answer)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { if (answers.size > 1) menu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(labels[answer.string("id")].orEmpty(), modifier = Modifier.weight(1f))
                    if (answers.size > 1) Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp))
                }
                AgoraDropdownMenu(menu, { menu = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    answers.forEach { candidate -> ComposerModelMenuItem(labels[candidate.string("id")].orEmpty(), candidate === answer,
                        onClick = { menu = false; onChoose(candidate.string("id")) }) }
                }
            }
            IconButton(onClick = { clipboard.setText(AnnotatedString(message.text)); haptics.confirm() }, enabled = message.text.isNotEmpty(), modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy), Modifier.size(16.dp))
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = smoothSheetBottomPadding())) {
            owuErrorText(answer["error"]).takeIf(String::isNotBlank)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
            }
            MessageItem(message = message, onEdit = { _, _ -> }, segmentAppearanceRegistry = registry,
                isStreaming = answer["done"] == JsonPrimitive(false), isLoading = answer["done"] == JsonPrimitive(false),
                showActions = false, readOnlyActions = true, showBranchSelector = false)
        }
    }
}
