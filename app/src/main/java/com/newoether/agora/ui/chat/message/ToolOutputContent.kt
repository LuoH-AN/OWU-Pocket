package com.newoether.agora.ui.chat.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.ui.theme.ChatType
import kotlinx.serialization.json.*

/** One disclosure/copy boundary for every textual result, regardless of tool or transport. */
@Composable
internal fun ToolOutputFrame(
    source: String,
    messageKey: String,
    label: String? = null,
    initiallyCollapsed: Boolean = source.length > 800 || source.count { it == '\n' } > 8,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(messageKey) { mutableStateOf(!initiallyCollapsed) }
    var userToggled by rememberSaveable(messageKey) { mutableStateOf(false) }
    LaunchedEffect(initiallyCollapsed) { if (initiallyCollapsed && !userToggled) expanded = false }
    val toggle = { userToggled = true; expanded = !expanded }
    val clipboard = LocalClipboardManager.current
    val foldable = true
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = foldable) { toggle() },
            verticalAlignment = Alignment.CenterVertically) {
            Text(label ?: stringResource(R.string.result_label), style = ChatType.meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = { clipboard.setText(AnnotatedString(source)) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy), modifier = Modifier.size(16.dp))
            }
            if (foldable) IconButton(onClick = { toggle() }, modifier = Modifier.size(40.dp)) {
                Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    stringResource(if (expanded) R.string.collapse else R.string.expand), modifier = Modifier.size(18.dp))
            }
        }
        if (expanded) content()
    }
}

@Composable
internal fun ToolOutputText(source: String, messageKey: String, language: String? = null) {
    val formatted = remember(source) {
        val value = source.remoteElement()
        when (value) {
            is JsonObject, is JsonArray -> Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), value)
            is JsonPrimitive -> if (value.isString) value.content else source
            else -> source
        }
    }
    ToolOutputFrame(source, messageKey, initiallyCollapsed = formatted.length > 800 || formatted.count { it == '\n' } > 8) {
        ChatMarkdownCodeBlock(formatted, autoWrap = false, showHeader = false,
            language = language ?: if (formatted.trimStart().firstOrNull() in setOf('{', '[')) "json" else "text")
    }
}

internal val ToolDetailPath.full: String get() = directory?.let { "$it/$name" } ?: name
internal fun diffSource(hunks: List<ToolDetailDiffHunk>): String = hunks.joinToString("\n") { hunk ->
    hunk.lines.joinToString("\n") { line ->
        (when (line.kind) { ToolDetailDiffKind.ADDED -> "+"; ToolDetailDiffKind.REMOVED -> "-"; else -> " " }) + line.text
    }
}
