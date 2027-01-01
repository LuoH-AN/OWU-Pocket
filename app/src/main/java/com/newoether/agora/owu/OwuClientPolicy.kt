package com.newoether.agora.owu

/** Product surface of the OWU client; retained Agora internals are not native client features. */
object OwuClientPolicy {
    val settingsCategories = setOf("provider", "models", "prompts", "generation", "context", "voice",
        "interaction", "memory", "skills", "owutools", "functions", "knowledge", "appearance", "language", "diagnostics", "about")
    val nativeAutomation = false
    val nativeTools = false
}
