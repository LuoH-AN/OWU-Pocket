package com.newoether.agora.owu

import android.content.Context
import com.newoether.agora.diagnostics.DiagnosticRedactor
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Always available in release builds. Credentials are removed before storage or sharing. */
internal object OwuDiagnostics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEntries = MutableStateFlow<List<String>>(emptyList())
    val entries = mutableEntries.asStateFlow()
    private var file: File? = null
    fun initialize(context: Context) {
        file = File(context.noBackupFilesDir, "owu-requests.log")
        scope.launch { runCatching {
            val previous = file?.takeIf(File::exists)?.readText()?.takeLast(512 * 1024).orEmpty()
            if (previous.isNotBlank()) mutableEntries.update { listOf(previous) + it }
        } }
    }
    fun record(kind: String, detail: String, credentials: Collection<String> = emptyList()) {
        val safe = DiagnosticRedactor.captureJson(detail, credentials.filter(String::isNotBlank)).value.take(16 * 1024)
        val entry = "${Instant.now()} [$kind]\n$safe\n"
        mutableEntries.update { (it + entry).takeLast(200) }
        scope.launch { synchronized(this@OwuDiagnostics) { runCatching {
            file?.let { target ->
                if (target.exists() && target.length() > 1024 * 1024) target.writeText(target.readText().takeLast(512 * 1024))
                target.appendText(entry)
            }
        } } }
    }
    fun error(kind: String, error: Throwable, credentials: Collection<String> = emptyList()) =
        record(kind, error.stackTraceToString(), credentials)
    fun clear() {
        mutableEntries.value = emptyList()
        scope.launch { synchronized(this@OwuDiagnostics) { runCatching { file?.writeText("") } } }
    }
    fun requestId(): String = UUID.randomUUID().toString().take(8)
    fun report(): String = "OpenWebUI Android diagnostics\n${mutableEntries.value.joinToString("\n")}"
}
