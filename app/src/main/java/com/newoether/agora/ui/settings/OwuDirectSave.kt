package com.newoether.agora.ui.settings

import androidx.compose.runtime.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.delay

/** Debounces edits, flushes on close, and uses the application-owned account-checked write queue. */
@Composable
internal fun <T> rememberOwuDirectSave(viewModel: ChatViewModel, key: String, value: T, enabled: Boolean,
    write: suspend (T) -> Unit): () -> Unit {
    val account by viewModel.openWebUi.account.collectAsState()
    var submitted by remember(key, account) { mutableStateOf<T?>(value) }
    val latestWrite by rememberUpdatedState(write)
    fun commit() {
        if (!enabled || value == submitted || account != viewModel.openWebUi.account.value) return
        val snapshot = value
        submitted = snapshot
        viewModel.openWebUi.autosave.submit(null, key, { message ->
            if (submitted == snapshot) submitted = null
            viewModel.emitSnackbar(message)
        }) { latestWrite(snapshot) }
    }
    val latestCommit by rememberUpdatedState(::commit)
    LaunchedEffect(value, enabled) { delay(500); commit() }
    DisposableEffect(key, account) { onDispose { latestCommit() } }
    return ::commit
}
