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
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import kotlinx.serialization.json.*

@Composable
internal fun OwuAccessEditor(grants: JsonArray, enabled: Boolean, onChange: (JsonArray) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val public = grants.any { (it as? JsonObject)?.let { row -> row.string("principal_id") == "*" && row.string("permission") == "read" } == true }
    val people = grants.mapNotNull { it as? JsonObject }.filter { it.string("principal_id") != "*" }
    val summary = if (public) stringResource(R.string.owu_public_read) else if (people.isEmpty()) stringResource(R.string.owu_ui_private) else stringResource(R.string.owu_ui_grants_count, people.size)
    SettingsGroup(title = "", items = listOf({ OwuValueRow(stringResource(R.string.owu_access), summary) { open = true } }))
    if (open) {
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { open = false }, contentAtTop = { scroll.value == 0 }, header = {
            OwuSheetHeader(stringResource(R.string.owu_access), { open = false }) {
                if (enabled) IconButton(onClick = { adding = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.skills_add)) }
            }
        }, content = {
            SettingsGroupColumn(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding())) {
                SettingsGroup(title = "", items = listOf({ OwuToggleRow(stringResource(R.string.owu_public_read), public, enabled) { selected ->
                    onChange(JsonArray(grants.filterNot { (it as? JsonObject)?.let { row -> row.string("principal_id") == "*" && row.string("permission") == "read" } == true } +
                        if (selected) listOf(jsonObject("principal_type" to "user".j(), "principal_id" to "*".j(), "permission" to "read".j())) else emptyList()))
                } }))
                val entries: List<@Composable () -> Unit> = buildList {
                    people.forEach { grant -> add {
                    SettingsItem(headlineContent = { Text(if (grant.string("principal_type") == "team") "团队" else stringResource(if (grant.string("principal_type") == "group") R.string.owu_group else R.string.owu_ui_user)) },
                        supportingContent = { Text(grant.string("principal_id"), maxLines = 2) }, trailingContent = {
                            Row {
                                Switch(grant.string("permission") == "write", enabled = enabled, onCheckedChange = { write ->
                                    onChange(JsonArray(grants.map { if (it == grant) JsonObject(grant + ("permission" to (if (write) "write" else "read").j())) else it }))
                                })
                                IconButton(enabled = enabled, onClick = { onChange(JsonArray(grants.filterNot { it == grant })) }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete)) }
                            }
                        })
                    } }
                    if (enabled) add { SettingsAddItem(stringResource(R.string.skills_add), { adding = true }) }
                }
                SettingsGroup(title = stringResource(R.string.owu_ui_people_groups), items = entries)
                if (people.isNotEmpty()) Text(stringResource(R.string.owu_ui_write_switch), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        })
    }
    if (adding) {
        var principal by remember { mutableStateOf("") }
        var principalType by remember { mutableStateOf("user") }
        var write by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { adding = false }, title = { Text(stringResource(R.string.owu_ui_add_grant)) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(principalType == "user", { principalType = "user" }, label = { Text(stringResource(R.string.owu_ui_user)) })
                    FilterChip(principalType == "group", { principalType = "group" }, label = { Text(stringResource(R.string.owu_group)) })
                    FilterChip(principalType == "team", { principalType = "team" }, label = { Text("团队") })
                }
                OutlinedTextField(principal, { principal = it }, singleLine = true, label = { Text(if (principalType == "team") "团队 ID" else stringResource(if (principalType == "group") R.string.owu_group_id else R.string.owu_user_id)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OwuToggleRow(stringResource(R.string.owu_can_edit), write) { write = it }
            }
        }, confirmButton = { TextButton(enabled = enabled && principal.trim().isNotBlank() && principal.trim() != "*", onClick = {
            val type = principalType
            val id = principal.trim()
            val previous = people.firstOrNull { it.string("principal_type") == type && it.string("principal_id") == id }
            val grant = JsonObject(previous.orEmpty() + mapOf("principal_type" to type.j(), "principal_id" to id.j(), "permission" to (if (write) "write" else "read").j()))
            onChange(JsonArray(grants.filterNot { it == previous } + grant)); adding = false
        }) { Text(stringResource(R.string.skills_add)) } }, dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.cancel)) } })
    }
}
