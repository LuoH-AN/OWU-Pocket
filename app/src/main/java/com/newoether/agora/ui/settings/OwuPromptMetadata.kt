package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuPromptMetadata(command: String, tags: String, grants: JsonArray,
    onCommand: (String) -> Unit, onTags: (String) -> Unit, onGrants: (JsonArray) -> Unit, content: String, variables: JsonObject, onVariables: (JsonObject) -> Unit) {
    var tagEditor by remember { mutableStateOf(false) }
    var variableEditor by remember { mutableStateOf(false) }
    val names = tags.split(',', '，').map(String::trim).filter(String::isNotBlank).distinct()
    val inputs = owuPromptInputs(content)
    SettingsGroupColumn(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        OutlinedTextField(command, onCommand, singleLine = true, prefix = { Text("/") }, label = { Text(stringResource(R.string.owu_prompt_command)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        SettingsGroup(title = "", items = buildList {
            add { OwuValueRow(stringResource(R.string.owu_prompt_tags), names.joinToString(" · ").ifBlank { stringResource(R.string.owu_none) }) { tagEditor = true } }
            if (inputs.isNotEmpty()) add { OwuValueRow(stringResource(R.string.owu_ui_variables), stringResource(R.string.owu_ui_variables_count, inputs.size)) { variableEditor = true } }
        })
        OwuAccessEditor(grants, true, onGrants)
    }
    if (tagEditor) {
        var text by remember { mutableStateOf(tags) }
        AlertDialog(onDismissRequest = { tagEditor = false }, title = { Text(stringResource(R.string.owu_prompt_tags)) }, text = {
            OutlinedTextField(text, { text = it; onTags(it) }, label = { Text(stringResource(R.string.owu_ui_tags_hint)) }, minLines = 2, maxLines = 4, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        }, confirmButton = { TextButton(onClick = { tagEditor = false }) { Text(stringResource(R.string.owu_close)) } })
    }
    if (variableEditor) {
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { variableEditor = false }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(stringResource(R.string.owu_ui_variables), { variableEditor = false }) }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                inputs.forEach { key -> OutlinedTextField(variables.string(key), { onVariables(JsonObject(variables + (key to it.j()))) }, label = { Text(key) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) }
            }
        })
    }
}
