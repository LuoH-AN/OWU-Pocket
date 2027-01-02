package com.newoether.agora.owu

/** Product surface of the OWU client; retained Agora internals are not native client features. */
object OwuClientPolicy {
    val settingsCategories = setOf("provider", "models", "prompts", "generation", "context", "voice", "imagegen",
        "interaction", "chatprefs", "titlegen", "datacontrol", "usage", "memory", "skills", "owutools", "functions", "mcp", "knowledge", "appearance", "language", "diagnostics", "machines", "collaboration", "shell", "about")
    val nativeAutomation = false
    val nativeTools = false
}
