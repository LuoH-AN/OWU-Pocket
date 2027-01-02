package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.owu.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuAccessEditor(grants: JsonArray, enabled: Boolean, onChange: (JsonArray) -> Unit) {
    Text(stringResource(R.string.owu_access), style = MaterialTheme.typography.titleSmall)
    Row {
        Text(stringResource(R.string.owu_public_read), Modifier.weight(1f))
        Switch(checked = grants.any { (it as? JsonObject)?.let { grant -> grant.string("principal_id") == "*" && grant.string("permission") == "read" } == true },
            enabled = enabled, onCheckedChange = { public ->
                onChange(JsonArray(grants.filterNot { (it as? JsonObject)?.let { grant -> grant.string("principal_id") == "*" && grant.string("permission") == "read" } == true } +
                    if (public) listOf(jsonObject("principal_type" to "user".j(), "principal_id" to "*".j(), "permission" to "read".j())) else emptyList()))
            })
    }
    grants.mapNotNull { it as? JsonObject }.filter { it.string("principal_id") != "*" }.forEach { grant ->
        Row {
            Text("${grant.string("principal_type")}: ${grant.string("principal_id")} · ${grant.string("permission")}", Modifier.weight(1f))
            TextButton(enabled = enabled, onClick = { onChange(JsonArray(grants.filterNot { it == grant })) }) { Text(stringResource(R.string.delete)) }
        }
    }
    var principal by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(false) }
    var write by remember { mutableStateOf(false) }
    OutlinedTextField(principal, { principal = it }, enabled = enabled, singleLine = true,
        label = { Text(stringResource(if (group) R.string.owu_group_id else R.string.owu_user_id)) }, modifier = Modifier.fillMaxWidth())
    Row {
        FilterChip(group, { group = !group }, label = { Text(stringResource(R.string.owu_group)) }, enabled = enabled)
        FilterChip(write, { write = !write }, label = { Text(stringResource(R.string.owu_can_edit)) }, enabled = enabled)
        TextButton(enabled = enabled && principal.isNotBlank(), onClick = {
            val grant = jsonObject("principal_type" to (if (group) "group" else "user").j(), "principal_id" to principal.trim().j(), "permission" to (if (write) "write" else "read").j())
            onChange(JsonArray(grants + grant)); principal = ""
        }) { Text(stringResource(R.string.skills_add)) }
    }
}
