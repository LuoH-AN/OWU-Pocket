package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

@Composable
internal fun OwuResourceParameters(item: OwuResource, user: Boolean, viewModel: ChatViewModel, dismiss: () -> Unit) {
    var schema by remember { mutableStateOf<JsonObject?>(null) }
    var values by remember { mutableStateOf(JsonObject(emptyMap())) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf("{}") }
    val scroll = rememberScrollState()
    LaunchedEffect(item.id, user) {
        try {
            val client = checkNotNull(viewModel.openWebUi.api)
            val spec = client.resourceValves(item, user, true)
            val data = client.resourceValves(item, user)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            schema = spec as? JsonObject
            values = data as? JsonObject ?: JsonObject(emptyMap()); raw = values.toString(); loaded = true
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    }
    val parsed = if (advanced) runCatching { wireJson.parseToJsonElement(raw).jsonObject }.getOrNull() else values
    val commit = rememberOwuDirectSave(viewModel, "valves:${item.kind.route}:${item.id}:$user:$loaded", parsed, loaded && schema != null && parsed != null) { next ->
        val client = checkNotNull(viewModel.openWebUi.api); client.saveResourceValves(item, user, checkNotNull(next))
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
    }
    SmoothBottomSheet(onDismissRequest = { commit(); dismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Text(stringResource(if (user) R.string.owu_user_valves else R.string.owu_global_valves), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!loaded && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (loaded && schema == null) Text(stringResource(R.string.owu_no_valves))
            if (schema != null) {
                FilterChip(advanced, { if (!advanced) raw = values.toString() else parsed?.let { values = it }; advanced = !advanced }, label = { Text("JSON") })
                if (advanced) OutlinedTextField(raw, { raw = it }, minLines = 5, maxLines = 16, isError = parsed == null, modifier = Modifier.fillMaxWidth(),
                    supportingText = if (parsed == null) ({ Text(stringResource(R.string.owu_invalid_json)) }) else null)
                else schema!!.obj("properties").forEach { (key, element) ->
                    val spec = element as? JsonObject ?: return@forEach
                    val value = values[key] ?: spec["default"] ?: JsonNull
                    val label = spec.string("title").ifBlank { key }
                    val options = spec.array("enum")
                    fun change(next: JsonElement) { values = JsonObject(values + (key to next)) }
                    if (options.isNotEmpty()) {
                        var menu by remember(key) { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { menu = true }) { Text("$label: ${(value as? JsonPrimitive)?.content.orEmpty()}") }
                            AgoraDropdownMenu(menu, { menu = false }) { options.forEach { option -> AgoraDropdownMenuItem(text = { Text((option as? JsonPrimitive)?.content ?: option.toString()) }, onClick = { change(option); menu = false }) } }
                        }
                    } else if (spec.string("type") == "boolean") Row {
                        Text(label, Modifier.weight(1f)); Switch((value as? JsonPrimitive)?.booleanOrNull ?: false, { change(JsonPrimitive(it)) })
                    } else {
                        var text by remember(key, value) { mutableStateOf(if (value == JsonNull) "" else (value as? JsonPrimitive)?.content ?: value.toString()) }
                        val type = spec.string("type")
                        val secret = spec.string("format") == "password" || spec.flag("writeOnly") || key.contains("key", true) || key.contains("password", true) || key.contains("token", true)
                        OutlinedTextField(text, { entered -> text = entered
                            val next = when (type) { "integer" -> entered.toLongOrNull()?.let(::JsonPrimitive); "number" -> entered.toDoubleOrNull()?.takeIf(Double::isFinite)?.let(::JsonPrimitive)
                                "array", "object" -> runCatching { wireJson.parseToJsonElement(entered) }.getOrNull(); else -> entered.j() }
                            next?.let(::change)
                        }, label = { Text(label) }, singleLine = type !in listOf("array", "object"), modifier = Modifier.fillMaxWidth(),
                            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
                    }
                    spec.string("description").takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    })
}
