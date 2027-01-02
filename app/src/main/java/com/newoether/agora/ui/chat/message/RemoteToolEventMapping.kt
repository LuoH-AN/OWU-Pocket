package com.newoether.agora.ui.chat.message

import kotlinx.serialization.json.*

/** OWU forwards terminal events as tool calls; their arguments already contain the result. */
internal fun remoteToolEventKind(name: String?): ToolKind? = when (
    name?.removePrefix("functions/")?.removePrefix("functions.")?.replace("_", "")?.lowercase()
) {
    "commandexecution" -> ToolKind.SHELL_EXECUTE
    "filechange" -> ToolKind.FILE_EDIT
    else -> null
}

/** Event type is authoritative even when history calls it Bash, Edit or a command title. */
internal fun remoteToolEventName(name: String?, rawArguments: String?): String? =
    rawArguments?.remoteObject()?.remoteString("type")?.takeIf { remoteToolEventKind(it) != null }
        ?: name?.takeIf { remoteToolEventKind(it) != null }

internal fun mapRemoteToolEventDetail(
    name: String?, arguments: JsonObject, rawResult: String?,
): ToolDetailPresentation? {
    val kind = remoteToolEventKind(name) ?: return null
    val result = rawResult?.remoteResultObject()
    val body: ToolDetailBody
    var code: ToolDetailCodeArgument? = null
    when (kind) {
        ToolKind.SHELL_EXECUTE -> {
            val command = arguments.remoteString("command") ?: arguments.remoteString("cmd")
                ?: result?.remoteString("command")
                ?: (arguments["commandActions"] as? JsonArray)?.mapNotNull {
                    (it as? JsonObject)?.remoteString("command")
                }?.joinToString("\n")?.takeIf(String::isNotBlank)
                ?: (arguments["command"] as? JsonArray)?.joinToString(" ") { it.remoteText() ?: it.toString() }
            if (command != null) {
                val unwrapped = Regex("""^(?:\S*/)?(?:sh|bash|zsh)\s+-[a-z]*c\s+(['"])([\s\S]*)\1$""").matchEntire(command)?.groupValues?.get(2) ?: command
                code = ToolDetailCodeArgument("command", unwrapped, null, "sh")
            }
            val exit = (arguments["exitCode"] as? JsonPrimitive)?.intOrNull
                ?: (arguments["exit_code"] as? JsonPrimitive)?.intOrNull
                ?: (result?.get("exitCode") as? JsonPrimitive)?.intOrNull
                ?: (result?.get("exit_code") as? JsonPrimitive)?.intOrNull
            val output = listOfNotNull(result, arguments).firstNotNullOfOrNull { fields ->
                listOf("aggregatedOutput", "aggregated_output", "output").firstNotNullOfOrNull { key ->
                    fields[key]?.takeUnless { it is JsonNull }?.let { it.remoteText() ?: it.toString() }
                } ?: listOf("stdout", "stderr", "error").mapNotNull { key ->
                    fields[key]?.takeUnless { it is JsonNull }?.let { it.remoteText() ?: it.toString() }
                }.distinct().joinToString("\n").takeIf(String::isNotBlank)
            } ?: rawResult?.takeUnless { result != null }?.let { it.remoteElement()?.remoteText() ?: it }
            body = ToolDetailBody.Shell(exit?.toString().orEmpty(), "", null, output)
        }
        ToolKind.FILE_EDIT -> {
            val changes = result?.get("changes") as? JsonArray ?: arguments["changes"] as? JsonArray ?: return null
            body = remoteFileChanges(changes) ?: return null
        }
        else -> return null
    }
    return ToolDetailPresentation(kind, null, "", "", null, body, code)
}
