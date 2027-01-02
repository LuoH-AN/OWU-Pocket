package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuPromptMetadata(command: String, tags: String, grants: JsonArray,
    onCommand: (String) -> Unit, onTags: (String) -> Unit, onGrants: (JsonArray) -> Unit, content: String, variables: JsonObject, onVariables: (JsonObject) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(command, onCommand, singleLine = true, label = { Text(stringResource(R.string.owu_prompt_command)) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(tags, onTags, singleLine = true, label = { Text(stringResource(R.string.owu_prompt_tags)) }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.owu_prompt_variables_hint), style = MaterialTheme.typography.bodySmall)
        owuPromptInputs(content).forEach { key -> OutlinedTextField(variables.string(key), { onVariables(JsonObject(variables + (key to it.j()))) }, label = { Text(key) }, modifier = Modifier.fillMaxWidth()) }
        OwuAccessEditor(grants, true, onGrants)
    }
}
