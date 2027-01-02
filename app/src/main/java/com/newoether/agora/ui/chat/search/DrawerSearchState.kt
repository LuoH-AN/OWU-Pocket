package com.newoether.agora.ui.chat.search

import androidx.compose.runtime.*
import com.newoether.agora.data.local.MessageEntity
import com.newoether.agora.data.settledSearchMethod
import com.newoether.agora.model.Participant
import com.newoether.agora.owu.OwuChatSearchPage
import com.newoether.agora.owu.string
import com.newoether.agora.util.Constants
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The original drawer searches OWU on the server; standalone Agora retains local search. */
internal class DrawerSearchState(private val viewModel: ChatViewModel) {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Pair<MessageEntity, Float>>>(emptyList())
        private set
    var titles by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var isActive by mutableStateOf(false)
        private set
    var isSearching by mutableStateOf(false)
        private set
    var isServerSearch by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var page = 0
    private var searchGeneration = 0
    private var activeQuery = ""
    private var method = Constants.SEARCH_METHOD_KEYWORD
    private val snippetRequests = Semaphore(4)
    private val loadedSnippets = mutableSetOf<String>()
    private val failedSnippets = mutableSetOf<String>()

    suspend fun runSearch(searchMethod: String, server: Boolean) {
        val generation = ++searchGeneration
        val text = query.trim()
        activeQuery = text
        method = searchMethod
        isServerSearch = server
        results = emptyList(); titles = emptyMap(); loadedSnippets.clear(); failedSnippets.clear()
        page = 0; hasMore = false; error = null
        isActive = text.isNotBlank()
        isSearching = isActive
        if (!isActive) return
        try {
            delay(200)
            if (server) {
                val response = viewModel.openWebUi.searchChatPage(text, 1)
                if (generation == searchGeneration) applyPage(response)
            } else {
                val found = if (searchMethod == Constants.SEARCH_METHOD_RAG) viewModel.semanticSearch(text)
                    else viewModel.searchMessages(text).map { it to 0f }
                if (generation == searchGeneration) results = found
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (generation == searchGeneration) error = failure.message ?: failure.toString() }
        finally { if (generation == searchGeneration) isSearching = false }
    }

    private fun applyPage(response: OwuChatSearchPage) {
        val messages = response.rows.map { row ->
            val snippet = row.raw.string("snippet")
            if (snippet.isNotBlank()) loadedSnippets += row.id
            MessageEntity(id = "owu-search:${row.id}", conversationId = row.id, text = snippet,
                participant = Participant.MODEL, timestamp = (row.raw["updated_at"] as? JsonPrimitive)?.longOrNull?.times(1000) ?: 0L,
                runId = "owu-search") to 0f
        }
        results = (results + messages).distinctBy { it.first.conversationId }
        titles = titles + response.rows.associate { it.id to it.name }
        page = response.page
        hasMore = response.hasMore
    }

    suspend fun retry() {
        if (isSearching) return
        if (failedSnippets.isNotEmpty()) {
            error = null
            failedSnippets.toList().forEach { loadSnippet(it) }
        } else if (page == 0) runSearch(method, isServerSearch) else loadMore()
    }

    suspend fun loadMore() {
        if (!isServerSearch || isSearching || !hasMore || activeQuery != query.trim()) return
        val generation = searchGeneration
        isSearching = true; error = null
        try {
            val response = viewModel.openWebUi.searchChatPage(activeQuery, page + 1)
            if (generation == searchGeneration) applyPage(response)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (generation == searchGeneration) error = failure.message ?: failure.toString() }
        finally { if (generation == searchGeneration) isSearching = false }
    }

    // This server exposes snippets separately. Fetch only rows composed on screen, with bounded concurrency.
    suspend fun loadSnippet(local: String) {
        if (!isServerSearch || local in loadedSnippets) return
        val generation = searchGeneration
        val text = activeQuery
        loadedSnippets += local
        try {
            val snippet = snippetRequests.withPermit { viewModel.openWebUi.searchChatSnippet(local, text) }
            if (generation == searchGeneration) {
                failedSnippets -= local
                results = results.map { (message, score) ->
                    (if (message.conversationId == local) message.copy(text = snippet) else message) to score
                }
            }
        } catch (cancelled: CancellationException) {
            if (generation == searchGeneration) loadedSnippets -= local
            throw cancelled
        } catch (failure: Exception) {
            if (generation == searchGeneration) {
                loadedSnippets -= local
                failedSnippets += local
                error = failure.message ?: failure.toString()
            }
        }
    }
}

@Composable
internal fun rememberDrawerSearchState(viewModel: ChatViewModel): DrawerSearchState {
    val state = remember(viewModel) { DrawerSearchState(viewModel) }
    val manualSearchMethod by viewModel.settings.manualSearchMethod.collectAsState()
    val activeEmbeddingModel by viewModel.ragManager.activeEmbeddingModel.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    LaunchedEffect(state.query, account?.id, account?.server, manualSearchMethod, activeEmbeddingModel != null) {
        state.runSearch(settledSearchMethod(manualSearchMethod, activeEmbeddingModel != null), account != null)
    }
    return state
}
