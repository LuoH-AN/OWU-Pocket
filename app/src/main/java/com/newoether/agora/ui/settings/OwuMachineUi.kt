package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** Fields are scoped to the action; large lists and maintenance settings stay off the overview. */
@Composable
internal fun OwuMachineAction(title: String, initial: Map<String, String>, labels: Map<String, String> = emptyMap(),
    warning: String? = null, secrets: Set<String> = emptySet(), submit: suspend (Map<String, String>) -> String?, dismiss: () -> Unit) {
    var fields by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        OwuSheetHeader(title, dismiss, !busy)
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            warning?.let { OwuStatusCard(it) }
            fields.forEach { (key, value) ->
                OutlinedTextField(value, { fields = fields + (key to it) }, label = { Text(labels[key] ?: key) },
                    singleLine = key !in setOf("content", "private_key", "data"), minLines = if (key in setOf("content", "data", "private_key")) 3 else 1,
                    visualTransformation = if (key in secrets) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    enabled = !busy, modifier = Modifier.fillMaxWidth())
            }
            error?.let { OwuStatusCard(it, true) }
            result?.let { OwuStatusCard(it) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (result != null) OutlinedButton(onClick = dismiss, modifier = Modifier.fillMaxWidth()) { Text("完成") }
            else Button(enabled = !busy, onClick = { busy = true; error = null; result = null
                scope.launch { try { result = submit(fields); if (result == null) dismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "操作失败" }
                    finally { busy = false } }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(title) }
        }
    })
}

@Composable
internal fun OwuMachineLogs(title: String, load: suspend ((String) -> Unit) -> Unit, dismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) { error = null; text = ""
        try { load { text = (text + it + "\n").takeLast(128 * 1024) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(title, dismiss) }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            error?.let { OwuStatusCard(it, true) { retry++ } }
            if (text.isEmpty() && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            SelectionContainer { Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }
    })
}

internal fun machineFields(fields: Map<String, String>, ints: Set<String> = emptySet()): JsonObject = buildJsonObject {
    fields.forEach { (key, value) -> if (key in ints) put(key, requireNotNull(value.toIntOrNull()) { "$key 需要整数" }) else put(key, value.trim()) }
}
internal fun machineStatus(row: JsonObject): String = listOf(row.string("status"), row.string("version"), row.string("error"))
    .filter(String::isNotBlank).joinToString(" · ")
