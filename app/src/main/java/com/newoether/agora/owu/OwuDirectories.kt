package com.newoether.agora.owu

import kotlinx.serialization.json.*

data class OwuMachineDirectory(val cwd: String, val home: String, val root: String) {
    fun contains(path: String): Boolean {
        val boundary = root.replace('\\', '/').trimEnd('/')
        val candidate = path.replace('\\', '/').trimEnd('/')
        return boundary.isEmpty() || candidate == boundary || candidate.startsWith("$boundary/")
    }
    fun initialPath(preferred: String): String = listOf(preferred, cwd, home, root, "/")
        .first { it.isNotBlank() && contains(it) }
    fun parent(path: String): String? {
        val normalized = path.replace('\\', '/').trimEnd('/')
        if (normalized.isEmpty() || normalized == root.replace('\\', '/').trimEnd('/')) return null
        val rawParent = normalized.substringBeforeLast('/', "").ifEmpty { "/" }
        val parent = if (rawParent.endsWith(':')) "$rawParent/" else rawParent
        return parent.takeIf { it != normalized && contains(it) }
    }
    companion object {
        fun parse(raw: JsonObject) = OwuMachineDirectory(raw.string("cwd"), raw.string("home"),
            (raw["root"] as? JsonObject)?.string("path") ?: raw.string("root"))
    }
}

data class OwuDirectoryListing(val path: String, val directories: List<String>, val writable: Boolean?) {
    fun child(name: String): String = path.replace('\\', '/').trimEnd('/') + "/" + name
    companion object {
        fun parse(path: String, raw: JsonObject): OwuDirectoryListing {
            val entries = checkNotNull(raw["entries"] as? JsonArray) { "OpenWebUI 未返回终端目录列表" }
            return OwuDirectoryListing(path, entries.mapNotNull { it as? JsonObject }
                .filter { it.string("type") == "directory" }
                .map { it.string("name").replace('\\', '/').trimEnd('/').substringAfterLast('/') }
                .filter { it.isNotBlank() && it != "." && it != ".." }.distinct().sorted(),
                (raw["writable"] as? JsonPrimitive)?.booleanOrNull)
        }
    }
}
