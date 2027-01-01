package com.newoether.agora.ui.chat.message

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight

private val ToolCodeTokens = Regex(
    """(?s)/\*.*?\*/|//[^\r\n]*|\#[^\r\n]*|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\b(?:val|var|fun|class|object|interface|import|package|private|public|internal|suspend|return|if|else|when|for|while|try|catch|finally|throw|in|is|as|null|true|false|def|from|async|await|const|let|function|export|new|select|where|ERROR|WARN|WARNING|INFO|DEBUG|TRACE|error|warning|failed|success|completed|running|gh|git|rg|curl|python|python3|bash|sh|cd|ls|cat|echo|fi|then|do|done)\b|\b\d+(?:\.\d+)?\b""",
)

/** Color only tokens; keep the source and the existing code/selection widgets intact. */
@Composable
internal fun toolCodeText(source: String): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return remember(source, colors.primary, colors.secondary, colors.tertiary, colors.error, colors.onSurfaceVariant) {
        AnnotatedString.Builder(source).apply {
            ToolCodeTokens.findAll(source).forEach { match ->
                val token = match.value
                val color = when {
                    token.lowercase() in setOf("error", "failed", "warn", "warning") -> colors.error
                    token.startsWith("//") || token.startsWith("/*") || token.startsWith('#') -> colors.onSurfaceVariant
                    token.startsWith('"') || token.startsWith('\'') -> colors.tertiary
                    token.first().isDigit() -> colors.secondary
                    else -> colors.primary
                }
                addStyle(SpanStyle(color = color, fontWeight = if (color == colors.primary) FontWeight.SemiBold else null),
                    match.range.first, match.range.last + 1)
            }
        }.toAnnotatedString()
    }
}
