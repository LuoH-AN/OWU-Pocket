package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.newoether.agora.ui.components.SmoothBottomSheet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.SpeechRecognitionConfig
import com.newoether.agora.data.TextToSpeechConfig
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

/** The existing STT/TTS editors route only the optional server source here. */
@Composable
internal fun OwuSpeechSourceEditor(viewModel: ChatViewModel, stt: SpeechRecognitionConfig?, tts: TextToSpeechConfig?, back: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val audio = viewModel.openWebUi.audio
    val server = stt?.baseUrl ?: tts?.baseUrl.orEmpty()
    val accountId = stt?.accountId ?: tts?.accountId.orEmpty()
    val valid = audio.ready(server, accountId)
    var catalog by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(stt?.name ?: tts?.name.orEmpty()) }
    var language by remember { mutableStateOf(stt?.language.orEmpty()) }
    var model by remember { mutableStateOf(tts?.model.orEmpty()) }
    var voice by remember { mutableStateOf(tts?.voice.orEmpty()) }
    var picking by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var preferences by remember { mutableStateOf(false) }
    LaunchedEffect(account, retry) {
        catalog = null; error = null
        if (!valid) { error = "请登录此来源绑定的 OpenWebUI 账户，或返回后重新添加来源"; return@LaunchedEffect }
        try {
            val data = audio.catalog(tts != null)
            if (tts != null) check(data.obj("tts").string("engine").isNotBlank()) { "OpenWebUI 服务端尚未配置朗读引擎" }
            catalog = data
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    LaunchedEffect(name, language, model, voice, catalog, account) {
        if (!valid || catalog == null) return@LaunchedEffect
        delay(350)
        stt?.let { viewModel.speechInput.upsert(it.copy(name = name.ifBlank { "OpenWebUI" }, language = language.trim())) }
        tts?.let { viewModel.speechOutput.upsert(it.copy(name = name.ifBlank { "OpenWebUI" }, model = model, voice = voice)) }
        saved = true
    }
    val saveOnExit by rememberUpdatedState(if (valid && catalog != null) ({
        stt?.let { viewModel.speechInput.upsert(it.copy(name = name.ifBlank { "OpenWebUI" }, language = language.trim())) }
        tts?.let { viewModel.speechOutput.upsert(it.copy(name = name.ifBlank { "OpenWebUI" }, voice = voice)) }
    }) else null)
    DisposableEffect(stt?.id, tts?.id) { onDispose { saveOnExit?.invoke() } }
    CollapsingSettingsScaffold(title = stringResource(R.string.owu_speech_source), onBack = back) {
        SettingsGroupColumn {
            SettingsGroup(title = stringResource(R.string.provider_account), items = listOf({
                SettingsItem(headlineContent = { Text(account?.name?.takeIf { valid } ?: accountId) }, supportingContent = { Text(server) })
            }))
            error?.let { OwuStatusCard(it, true) { retry++ } }
            if (valid && catalog == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            catalog?.let { data ->
                val engine = data.obj(if (tts == null) "stt" else "tts").string("engine")
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(name.ifBlank { "OpenWebUI" }, style = MaterialTheme.typography.titleLarge)
                        Text(engine.ifBlank { "服务端默认引擎" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (tts != null) FilledTonalButton(onClick = { picking = "voices" }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(voice.ifBlank { data.obj("tts").string("voice").ifBlank { "选择声音" } })
                        }
                        if (stt != null) Text(language.ifBlank { "自动识别语言" }, style = MaterialTheme.typography.bodyLarge)
                        OutlinedButton(onClick = { preferences = true }, modifier = Modifier.fillMaxWidth()) { Text(if (stt != null) "名称与语言" else "来源名称") }
                    }
                }
                if (saved) Text(stringResource(R.string.owu_speech_saved), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (preferences) {
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { preferences = false }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader("来源设置", { preferences = false }) }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.owu_speech_name)) }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                if (stt != null) OutlinedTextField(language, { language = it }, label = { Text("语言（留空自动识别）") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            }
        })
    }
    picking?.let { kind ->
        val choices = catalog?.array(kind).orEmpty().mapNotNull { raw ->
            when (raw) {
                is JsonObject -> raw.string("id").takeIf(String::isNotBlank)?.let { it to raw.string("name").ifBlank { it } }
                is JsonPrimitive -> raw.contentOrNull?.let { it to it }
                else -> null
            }
        }
        OwuChoiceSheet(if (kind == "models") "模型" else "声音", listOf("" to "服务端默认") + choices,
            setOf(if (kind == "models") model else voice), onSelect = { if (kind == "models") model = it else { voice = it; tts?.let { config -> if (valid) viewModel.speechOutput.upsert(config.copy(name = name.ifBlank { "OpenWebUI" }, voice = it)) }; saved = true } }, dismiss = { picking = null })
    }
}
