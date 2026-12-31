package com.newoether.agora.owu

import android.content.Context
import com.newoether.agora.diagnostics.DiagnosticRedactor
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class OwuLogEntry(val id: String, val requestId: String?, val kind: String, val time: String,
    val summary: String, val truncated: Boolean) {
    fun display(): String = "$time [$kind]\n$summary" + if (truncated) "\n[摘要已截断，完整内容可通过此请求的报告导出]" else ""
}

/** Summaries stay small; the complete sanitized request is kept separately for report export. */
internal object OwuDiagnostics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEntries = MutableStateFlow<List<OwuLogEntry>>(emptyList())
    val entries = mutableEntries.asStateFlow()
    private val conflicts = ConcurrentHashMap.newKeySet<String>()
    private var directory: File? = null
    fun initialize(context: Context) {
        directory = File(context.noBackupFilesDir, "owu-logs").also { it.mkdirs() }
        scope.launch { synchronized(this@OwuDiagnostics) { runCatching {
            val previous = File(directory, "index.json").takeIf(File::exists)?.readText()?.let {
                wireJson.decodeFromString<List<OwuLogEntry>>(it)
            }.orEmpty()
            mutableEntries.update { (previous + it).distinctBy { entry -> entry.id }.takeLast(200) }
        } } }
    }
    fun record(kind: String, detail: String, credentials: Collection<String> = emptyList()) {
        val safe = DiagnosticRedactor.sanitizeCompleteText(detail, credentials.filter(String::isNotBlank))
        val id = UUID.randomUUID().toString()
        val request = Regex("\\b[a-f0-9]{8}\\b").find(kind)?.value
        val entry = OwuLogEntry(id, request, kind, Instant.now().toString(), safe.take(4096), safe.length > 4096)
        mutableEntries.update { (it + entry).takeLast(200) }
        scope.launch { synchronized(this@OwuDiagnostics) { runCatching {
            directory?.let { dir ->
                File(dir, "$id.txt").writeText("${entry.time} [$kind]\n$safe\n")
                val files = dir.listFiles().orEmpty().filter { it.extension == "txt" }.sortedBy(File::lastModified)
                var bytes = files.sumOf(File::length)
                val retained = mutableEntries.value.map { it.id }.toSet()
                files.forEach { file ->
                    if (file.nameWithoutExtension !in retained || bytes > 32L * 1024 * 1024) {
                        bytes -= file.length(); file.delete()
                    }
                }
                File(dir, "index.json").writeText(wireJson.encodeToString(mutableEntries.value))
            }
        } } }
    }
    fun error(kind: String, error: Throwable, credentials: Collection<String> = emptyList()) = record(kind, error.stackTraceToString(), credentials)
    fun conflict(messageId: String, states: List<String>) {
        if (conflicts.size > 1024) conflicts.clear()
        if (conflicts.add("$messageId:$states")) record("STATE CONFLICT", "message=$messageId; outer=finished; items=$states; using outer completion state")
    }
    fun clear() {
        mutableEntries.value = emptyList()
        scope.launch { synchronized(this@OwuDiagnostics) { directory?.listFiles()?.forEach(File::delete) } }
    }
    fun requestId(): String = UUID.randomUUID().toString().take(8)
    fun report(): String = "OpenWebUI Android diagnostics\n" + mutableEntries.value.joinToString("\n\n") { it.display() }
    fun export(context: Context, selected: OwuLogEntry? = null): File {
        val included = mutableEntries.value.filter { selected == null || it.id == selected.id || selected.requestId != null && it.requestId == selected.requestId }
        val file = File(context.cacheDir, "shared/owu-report-${selected?.requestId ?: "all"}.txt")
        file.parentFile?.mkdirs()
        file.bufferedWriter().use { writer ->
            writer.append("OpenWebUI Android diagnostics\n")
            included.forEach { entry ->
                val complete = directory?.let { File(it, "${entry.id}.txt") }?.takeIf(File::exists)
                if (complete != null) complete.bufferedReader().use { it.copyTo(writer) }
                else writer.append(entry.display()).append("\n[完整内容已过期或尚未写入]\n")
                writer.append("\n")
            }
        }
        return file
    }
}
