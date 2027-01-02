package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.ui.components.clearFocusOnTap
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import androidx.compose.ui.Alignment

/** The existing Skills file editor, shared by native files and OWU workspace resources. */
@Composable
internal fun SkillFileEditor(
    title: String, initialName: String, initialDescription: String, initialContent: String,
    busy: Boolean, error: String? = null, identifier: String? = null, readOnly: Boolean = false,
    onSave: (String, String, String, String?) -> Unit, onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }
    var content by remember { mutableStateOf(initialContent) }
    var id by remember { mutableStateOf(identifier.orEmpty()) }
    val validId = identifier == null || id.matches(Regex("[a-z_][a-z0-9_]*"))
    val scroll = rememberScrollState()
    SmoothBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() }, contentAtTop = { scroll.value == 0 },
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (!readOnly) TextButton(enabled = !busy && name.isNotBlank() && content.isNotBlank() && validId,
                    onClick = { onSave(name.trim(), description, content, id.takeIf { identifier != null }) }) {
                    Text(stringResource(R.string.save))
                }
            }
        },
        content = { Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()).clearFocusOnTap()) {
            if (identifier != null) {
                OutlinedTextField(id, { id = it }, label = { Text(stringResource(R.string.owu_resource_id)) },
                    singleLine = true, isError = id.isNotEmpty() && !validId, enabled = !busy && !readOnly,
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
            }
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.skills_name)) },
                singleLine = true, enabled = !busy && !readOnly, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(description, { description = it }, label = { Text(stringResource(R.string.skills_description)) },
                singleLine = true, enabled = !busy && !readOnly, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            if (content.isNotBlank() || !readOnly) {
            OutlinedTextField(content, { content = it }, label = { Text(stringResource(R.string.skills_content)) },
                readOnly = readOnly, enabled = !busy, shape = RoundedCornerShape(16.dp),
                minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
    )
}
