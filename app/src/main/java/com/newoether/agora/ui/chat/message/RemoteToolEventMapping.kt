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

internal fun mapRemoteToolEventDetail(
    name: String?, arguments: JsonObject, rawResult: String?,
): ToolDetailPresentation? {
    val kind = remoteToolEventKind(name) ?: return null
    val result = rawResult?.remoteObject()
    val body: ToolDetailBody
    var code: ToolDetailCodeArgument? = null
    when (kind) {
        ToolKind.SHELL_EXECUTE -> {
            val command = arguments.remoteString("command") ?: arguments.remoteString("cmd") ?: return null
            val exit = (arguments["exitCode"] as? JsonPrimitive)?.intOrNull
                ?: (arguments["exit_code"] as? JsonPrimitive)?.intOrNull
                ?: (result?.get("exitCode") as? JsonPrimitive)?.intOrNull
                ?: (result?.get("exit_code") as? JsonPrimitive)?.intOrNull
            val output = arguments["aggregatedOutput"]?.remoteText()
                ?: arguments["aggregated_output"]?.remoteText()
                ?: arguments["output"]?.remoteText()
                ?: result?.get("aggregatedOutput")?.remoteText()
                ?: result?.get("output")?.remoteText()
                ?: rawResult?.takeUnless { result != null }?.let { it.remoteElement()?.remoteText() ?: it }
            body = ToolDetailBody.Shell(exit?.toString().orEmpty(), "", null, output)
            val unwrapped = Regex("""^(?:\S*/)?(?:sh|bash|zsh)\s+-[a-z]*c\s+(['"])([\s\S]*)\1$""").matchEntire(command)?.groupValues?.get(2) ?: command
            code = ToolDetailCodeArgument("command", unwrapped, null, "sh")
        }
        ToolKind.FILE_EDIT -> {
            val changes = arguments["changes"] as? JsonArray ?: result?.get("changes") as? JsonArray ?: return null
            body = remoteFileChanges(changes) ?: return null
        }
        else -> return null
    }
    return ToolDetailPresentation(kind, null, "", "", null, body, code)
}
