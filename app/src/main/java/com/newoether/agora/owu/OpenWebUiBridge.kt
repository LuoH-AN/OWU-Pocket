package com.newoether.agora.owu

import android.content.Context
import com.newoether.agora.api.HttpClient
import com.newoether.agora.api.LlmProvider
import com.newoether.agora.data.*
import com.newoether.agora.data.local.ChatEntity
import com.newoether.agora.data.local.MessageEntity
import com.newoether.agora.data.local.RunEntity
import com.newoether.agora.data.repository.ConversationRepository
import com.newoether.agora.data.repository.SettingsRepository
import com.newoether.agora.model.*
import com.newoether.agora.viewmodel.AskUserController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** OWU owns remote data; Room provides the native conversation projection. */
class OpenWebUiBridge(
    private val context: Context,
    internal val settings: SettingsRepository,
    internal val conversations: ConversationRepository,
    internal val askUser: AskUserController,
    private val memory: MemoryManager,
    private val skills: SkillManager,
    internal val scope: CoroutineScope,
) {
    internal var api: OwuApi? = null
    val messageSync = OwuConversationSync(context, this)
    val audio = OwuAudio(this)
    val media = OwuMedia(context, this)
    val autosave = OwuSettingsAutosave(this)
    private val nativeAuth = OwuNativeAuth(context)
    val savedAccounts = nativeAuth.accounts
    private val mutableAccount = MutableStateFlow<OwuAccount?>(null)
    val account = mutableAccount.asStateFlow()
    private val mutableConnectionError = MutableStateFlow<String?>(null)
    val connectionError = mutableConnectionError.asStateFlow()
    internal fun accountConnected(client: OwuApi, user: JsonObject) {
        audio.connected(client, user.string("id"))
        mutableAccount.value = OwuAccount(
            id = user.string("id"),
            name = user.string("name"),
            email = user.string("email"),
            avatar = user.string("profile_image_url"),
            server = client.endpoint.root,
            role = user.string("role"),
            timezone = user.string("timezone").ifBlank { "UTC" },
            profile = user,
            permissions = user.obj("permissions"),
            bio = user.string("bio"),
            statusEmoji = user.string("status_emoji"),
            statusMessage = user.string("status_message"),
        )
        mutableConnectionError.value = null
    }
    fun preference(key: String, default: Boolean = true): Boolean = indexPrefs.getBoolean("$identity:ui:$key", default)
    fun setPreference(key: String, value: Boolean) { indexPrefs.edit().putBoolean("$identity:ui:$key", value).apply() }
    private var configuredKey = ""
    internal val socket = OwuSocket()
    internal val remoteChats = ConcurrentHashMap<String, OwuChat>()
    internal val appContexts = ConcurrentHashMap<String, Map<String, JsonObject>>()
    private val indexPrefs = context.getSharedPreferences("owu-projection", Context.MODE_PRIVATE)
    private val projectionOwners = ConcurrentHashMap<String, String>().apply {
        indexPrefs.all.forEach { (key, value) ->
            if (key.endsWith(":chats") && value is String) runCatching {
                wireJson.decodeFromString<Map<String, String>>(value).keys.forEach { put(it, key.removeSuffix(":chats")) }
            }
        }
    }
    fun accountCanOpen(local: String): Boolean {
        val owner = projectionOwners[local] ?: return true
        val current = account.value ?: return false
        return owner == current.server + "|" + current.id
    }
    internal fun requireChatAccount(local: String) {
        check(accountCanOpen(local)) { "此聊天属于其他 OpenWebUI 账户，请切换账户后继续" }
    }
    private val folderStore = OpenWebUiFolders(indexPrefs)
    val folders: StateFlow<OwuFolderState> = folderStore.state
    private val mutableFolderPages = MutableStateFlow<Map<String, OwuFolderPage>>(emptyMap())
    val folderPages = mutableFolderPages.asStateFlow()
    private val folderLoads = ConcurrentHashMap<String, Mutex>()
    private val folderWatches = ConcurrentHashMap.newKeySet<String>()
    private val chatRefresh = Mutex()
    @Volatile private var observedChat: String? = null
    private val mutableMemories = MutableStateFlow<List<OwuMemory>>(emptyList())
    val memories = mutableMemories.asStateFlow()
    private val mutableMemoryError = MutableStateFlow<String?>(null)
    val memoryError = mutableMemoryError.asStateFlow()
    private var memoryFolderId: String? = null
    private val chatIds = ConcurrentHashMap<String, String>()
    private val messageIds = ConcurrentHashMap<String, String>()
    private val libraryNames = ConcurrentHashMap<String, String>()
    internal val owned = ConcurrentHashMap.newKeySet<String>()
    private val mutableArchived = MutableStateFlow<Set<String>>(emptySet())
    val archivedChats = mutableArchived.asStateFlow()
    private val chatManagementWrites = Mutex()
    private val archiveRevision = java.util.concurrent.atomic.AtomicLong()
    private val mutableActive = MutableStateFlow<Set<String>>(emptySet())
    val active: StateFlow<Set<String>> = mutableActive.asStateFlow()
    private var fingerprint = ""
    private var identity = ""
    private val mutableUserSettings = MutableStateFlow(JsonObject(emptyMap()))
    val accountSettings = mutableUserSettings.asStateFlow()
    internal var userSettings: JsonObject
        get() = mutableUserSettings.value
        set(value) {
            mutableUserSettings.value = value
            val ui = value.obj("ui")
            (ui.obj("title")["auto"] as? JsonPrimitive)?.booleanOrNull?.let(settings::setTitleGenerationEnabled)
            (ui["scrollOnResponseGeneration"] as? JsonPrimitive)?.booleanOrNull?.let(settings::setStickToBottom)
            (ui["hapticFeedback"] as? JsonPrimitive)?.booleanOrNull?.let(settings::setHapticsEnabled)
            (ui["temporaryChatByDefault"] as? JsonPrimitive)?.booleanOrNull?.let { messageSync.temporary.value = it }
            (ui["expandDetails"] as? JsonPrimitive)?.booleanOrNull?.let(settings::setAutoExpandActiveGroup)
            (ui["collapseIntermediateSteps"] as? JsonPrimitive)?.booleanOrNull?.let {
                settings.setToolCallDisplayMode(if (it) ToolCallDisplayModes.GROUPED_TIMELINE else ToolCallDisplayModes.TIMELINE)
            }
        }
    internal val accountWrites = Mutex()
    internal val promptWrites = Mutex()
    internal val mutableLibraryError = MutableStateFlow<String?>(null)
    val libraryError = mutableLibraryError.asStateFlow()
    internal val promptRecords = ConcurrentHashMap<String, JsonObject>()
    private val mutableContextMessages = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val contextMessages = mutableContextMessages.asStateFlow()
    private val mutableContextUsage = MutableStateFlow<Map<String, OwuContextUsage>>(emptyMap())
    val contextUsage = mutableContextUsage.asStateFlow()
    private val mutableTools = MutableStateFlow<List<OwuChoice>>(emptyList())
    val tools = mutableTools.asStateFlow()
    internal var toolCatalog: List<OwuChoice>
        get() = mutableTools.value
        set(value) { mutableTools.value = value }
    private val mutableMachines = MutableStateFlow<List<OwuChoice>>(emptyList())
    val machines = mutableMachines.asStateFlow()
    private val mutableExecutionRevision = MutableStateFlow(0L)
    val executionRevision = mutableExecutionRevision.asStateFlow()
    private val modelWrites = Mutex()
    private val mutableModelDetails = MutableStateFlow<Map<String, OwuChoice>>(emptyMap())
    val modelDetails = mutableModelDetails.asStateFlow()
    private val mutableKnowledge = MutableStateFlow<List<OwuChoice>>(emptyList())
    val knowledge = mutableKnowledge.asStateFlow()
    internal var knowledgeCatalog: List<OwuChoice>
        get() = mutableKnowledge.value
        set(value) { mutableKnowledge.value = value }
    private var syncJob: Job? = null
    private var started = false
    fun start() {
        if (started) return
        started = true
        scope.launch { messageSync.removePreviousSessions() }
        scope.launch {
            settings.awaitInitialLoad()
            combine(settings.customProviders, settings.providerBaseUrls, settings.apiKeys, settings.activeApiKeyIds, nativeAuth.revision) { customs, urls, _, _, revision ->
                val config = customs.firstOrNull { it.id == OPEN_WEB_UI_ID }
                Pair(Triple(config, config?.let { urls[it.name] }.orEmpty(), config?.let { settings.resolveActiveKey(it.name) }.orEmpty()), revision)
            }.collect { (configuration, revision) ->
                val (config, url, key) = configuration
                val current = "${config?.id}|$url|$key|$revision"
                if (fingerprint == current) return@collect
                fingerprint = current
                audio.clearAccount(); media.clearAccount()
                messageSync.accountChanged()
                syncJob?.cancel(); socket.close(); api = null; mutableArchived.value = emptySet(); userSettings = JsonObject(emptyMap()); mutableAccount.value = null; appContexts.clear(); remoteChats.clear(); mutableContextUsage.value = emptyMap(); mutableContextMessages.value = emptyMap(); promptRecords.clear(); mutableLibraryError.value = null; mutableActive.value = emptySet()
                mutableMachines.value = emptyList(); mutableKnowledge.value = emptyList(); mutableTools.value = emptyList(); mutableModelDetails.value = emptyMap()
                mutableExecutionRevision.update { it + 1 }
                folderStore.reset()
                mutableFolderPages.value = emptyMap(); folderWatches.clear(); observedChat = null
                mutableMemories.value = emptyList(); mutableMemoryError.value = null
                chatIds.clear(); messageIds.clear(); libraryNames.clear()
                if (config == null) return@collect
                syncJob = scope.launch {
                    try {
                        val access = nativeAuth.connect(createClient(url, key), interactive = false)
                        val connected = access.api
                        val user = access.user
                        configuredKey = key
                        identity = connected.endpoint.root + "|" + user.string("id")
                        folderStore.selectIdentity(identity)
                        mutableArchived.value = indexPrefs.getStringSet("$identity:archived", emptySet()).orEmpty().toSet()
                        chatIds.clear(); messageIds.clear(); libraryNames.clear()
                        runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":chats", "{}")!!) }.getOrNull()?.let(chatIds::putAll)
                        runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":messages", "{}")!!) }.getOrNull()?.let(messageIds::putAll)
                        runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":libraries", "{}")!!) }.getOrNull()?.let(libraryNames::putAll)
                        api = connected
                        accountConnected(connected, user)
                        toolCatalog = runCatching { connected.tools() }.getOrDefault(emptyList())
                        knowledgeCatalog = runCatching { connected.knowledge() }.getOrDefault(emptyList())
                        socket.connect(OwuSession(connected.endpoint, connected.token, user))
                        val loadedSettings = runCatching { connected.json("api/v1/users/user/settings").jsonObject }.getOrDefault(JsonObject(emptyMap()))
                        if (api === connected) userSettings = loadedSettings
                        refreshModels(connected, config.name)
                        while (isActive) {
                            if (!keepSession(url, key, connected)) break
                            try { refreshChats() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { delay(5000) }
                            runCatching { refreshMemories() }
                            runCatching { refreshPrompts() }.onFailure { error -> if (error is CancellationException) throw error; mutableLibraryError.value = error.message; OwuDiagnostics.error("PROMPT SYNC", error) }
                            delay(if (mutableActive.value.isNotEmpty() || owned.isNotEmpty()) 2000 else 10000)
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { mutableConnectionError.value = error.message; OwuDiagnostics.error("SYNC ERROR", error, listOf(key)) }
                }
            }
        }
        scope.launch { socket.interactions.collect { request -> scope.launch { answerInteraction(request) } } }
    }
    fun provider(name: String, baseUrl: String): LlmProvider = OpenWebUiProvider(name, baseUrl, this)
    private fun createClient(baseUrl: String, key: String) = OwuApi(
        OwuEndpoint.parse(baseUrl.ifBlank { OwuEndpoint.LOCAL }), key,
        HttpClient.client.newBuilder().retryOnConnectionFailure(false).build(),
    )
    internal fun discovery(baseUrl: String, key: String): OwuApi = createClient(baseUrl, key)
    internal suspend fun connection(baseUrl: String, key: String, interactive: Boolean = false): OwuApi {
        if (interactive && api == null) syncJob?.cancel()
        val access = nativeAuth.connect(createClient(baseUrl, key), interactive)
        val connected = access.api
        api?.takeIf { it.token == connected.token && configuredKey == key && it.endpoint == connected.endpoint &&
            syncJob?.isActive == true && socket.connected.value }?.let {
            if (interactive) accountConnected(it, access.user)
            return it
        }
        syncJob?.cancel()
        val user = access.user
        val nextIdentity = connected.endpoint.root + "|" + user.string("id")
        if (identity != nextIdentity) {
            audio.clearAccount(); media.clearAccount()
            messageSync.accountChanged()
            identity = nextIdentity
            promptRecords.clear(); mutableContextUsage.value = emptyMap(); mutableContextMessages.value = emptyMap(); mutableKnowledge.value = emptyList(); mutableTools.value = emptyList(); mutableModelDetails.value = emptyMap()
            mutableFolderPages.value = emptyMap(); folderWatches.clear(); observedChat = null; remoteChats.clear()
            folderStore.selectIdentity(identity)
            mutableArchived.value = indexPrefs.getStringSet("$identity:archived", emptySet()).orEmpty().toSet()
            chatIds.clear(); messageIds.clear(); libraryNames.clear()
            runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":chats", "{}")!!) }.getOrNull()?.let(chatIds::putAll)
            runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":messages", "{}")!!) }.getOrNull()?.let(messageIds::putAll)
            runCatching { wireJson.decodeFromString<Map<String,String>>(indexPrefs.getString(identity + ":libraries", "{}")!!) }.getOrNull()?.let(libraryNames::putAll)
        }
        folderStore.selectIdentity(identity)
        api = connected; configuredKey = key
        mutableExecutionRevision.update { it + 1 }
        accountConnected(connected, user)
        socket.connect(OwuSession(connected.endpoint, connected.token, user))
        syncJob = scope.launch {
            toolCatalog = runCatching { connected.tools() }.getOrDefault(emptyList())
            knowledgeCatalog = runCatching { connected.knowledge() }.getOrDefault(emptyList())
            val loadedSettings = runCatching { connected.json("api/v1/users/user/settings").jsonObject }.getOrDefault(JsonObject(emptyMap()))
            if (api === connected) userSettings = loadedSettings
            mutableExecutionRevision.update { it + 1 }
            refreshModels(connected, OPEN_WEB_UI_NAME)
            while (isActive && api === connected) {
                if (!keepSession(baseUrl, key, connected)) break
                runCatching { refreshChats() }
                runCatching { refreshMemories() }
                runCatching { refreshPrompts() }.onFailure { error -> if (error is CancellationException) throw error; mutableLibraryError.value = error.message; OwuDiagnostics.error("PROMPT SYNC", error) }
                delay(if (mutableActive.value.isNotEmpty() || owned.isNotEmpty()) 2000 else 10000)
            }
        }
        return connected
    }
    private suspend fun keepSession(baseUrl: String, key: String, current: OwuApi): Boolean {
        val next = nativeAuth.connect(createClient(baseUrl, key), interactive = false)
        if (next.api.token == current.token) return true
        scope.launch { connection(baseUrl, key) }
        return false
    }
    internal fun bindChat(local: String, remote: String) { requireChatAccount(local); chatIds[local] = remote; projectionOwners[local] = identity; saveIndex() }
    internal fun remoteChat(local: String): String? = chatIds[local]
    internal suspend fun openWorkspaceChat(client: OwuApi, remote: String): String {
        check(api === client) { "OpenWebUI 连接已切换" }
        val chat = client.chat(remote)
        check(api === client) { "OpenWebUI 连接已切换" }
        val local = localChat(remote)
        project(local, chat)
        check(api === client) { "OpenWebUI 连接已切换" }
        rememberChat(local, chat)
        return local
    }
    internal fun bindMessage(chat: String, local: String, remote: String) { messageIds["$chat|$local"] = remote; saveIndex() }
    internal fun remoteMessage(chat: String, local: String): String = messageIds["$chat|$local"] ?: local
    private fun localChat(remote: String): String = chatIds.entries.firstOrNull { it.value == remote }?.key
        ?: stable("chat:$remote").also { bindChat(it, remote) }
    internal fun localMessage(chat: String, remote: String): String = messageIds.entries.firstOrNull { it.key.startsWith("$chat|") && it.value == remote }?.key?.substringAfter('|')
        ?: stable("message:$chat:$remote").also { bindMessage(chat, it, remote) }
    private fun stable(value: String): String = UUID.nameUUIDFromBytes(("$identity|$value").toByteArray()).toString()
    private fun saveIndex() { indexPrefs.edit().putString(identity + ":chats", wireJson.encodeToString(chatIds.toMap()))
        .putString(identity + ":messages", wireJson.encodeToString(messageIds.toMap()))
        .putString(identity + ":libraries", wireJson.encodeToString(libraryNames.toMap())).apply() }
    internal suspend fun refreshWorkspaceModels() {
        val client = checkNotNull(api)
        refreshModels(client, settings.customProviders.value.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME)
    }
    internal suspend fun forgetWorkspaceModel(id: String) = modelWrites.withLock {
        val nativeId = "$OPEN_WEB_UI_ID:$id"
        mutableModelDetails.update { it - id }
        settings.setEnabledModels(settings.enabledModels.value - nativeId)
        settings.availableModels.value.forEach { (provider, models) ->
            if (nativeId in models) settings.saveAvailableModels(provider, models - nativeId)
        }
        mutableExecutionRevision.update { it + 1 }
    }
    private suspend fun refreshModels(client: OwuApi, provider: String) {
        val models = client.models().filter { it.availableForMachine("") }
        val availableMachines = runCatching { client.machines() }.getOrDefault(emptyList())
        if (client !== api) return
        mutableMachines.value = availableMachines
        registerModels(models, provider)
        mutableExecutionRevision.update { it + 1 }
    }
    private suspend fun registerModels(models: List<OwuChoice>, provider: String) = modelWrites.withLock {
        settings.awaitInitialLoad()
        val unique = models.distinctBy { it.id }
        mutableModelDetails.update { it + unique.associateBy { model -> model.id } }
        val ids = unique.map { "$OPEN_WEB_UI_ID:${it.id}" }
        val known = settings.availableModels.value[provider].orEmpty()
        settings.saveAvailableModels(provider, (known + ids).distinct())
        settings.setEnabledModels(settings.enabledModels.value + (ids - known.toSet()))
        settings.synchronizeOwuModelNames(unique.associate { "$OPEN_WEB_UI_ID:${it.id}" to it.displayName() }, unique.associate { "$OPEN_WEB_UI_ID:${it.id}" to it.name })
        if (settings.selectedModel.value == com.newoether.agora.util.Constants.EXAMPLE_MODEL_ID && ids.isNotEmpty()) settings.setSelectedModel(ids.first())
    }
    private suspend fun publishTitles(client: OwuApi, rows: List<OwuChoice>, folderId: String? = null,
        pinnedIds: Set<String>? = null, archiveVersion: Long = archiveRevision.get()) {
        if (client !== api) return
        if (archiveVersion == archiveRevision.get()) rows.forEach { row ->
            if ("archived" in row.raw) recordArchived(localChat(row.id), row.raw.flag("archived"))
        }
        val memberships = linkedMapOf<String, String?>()
        val entries = rows.distinctBy { it.id }.map { row ->
            val local = localChat(row.id)
            val metadata = row.raw.takeIf { "folder_id" in it } ?: remoteChats[local]?.raw?.takeIf { "folder_id" in it }
            if (folderId != null) memberships[local] = folderId
            else metadata?.let { memberships[local] = it.string("folder_id").takeIf(String::isNotBlank) }
            val stamp = (row.raw["updated_at"] as? JsonPrimitive)?.longOrNull?.times(1000) ?: 0L
            val pinned = when {
                pinnedIds != null -> row.id in pinnedIds
                "pinned" in row.raw -> row.raw.flag("pinned")
                else -> false
            }
            ChatEntity(local, row.name, lastUpdated = stamp, isPinned = pinned)
        }
        // The page reaches Room in one transaction; opening the drawer never fetches message bodies.
        folderStore.recordChats(memberships)
        conversations.upsertExternalConversationTitles(entries, updatePinned = pinnedIds != null || rows.any { "pinned" in it.raw })
        rows.forEach { row ->
            if ("last_read_at" in row.raw && "updated_at" in row.raw) {
                val unread = !row.raw.flag("active") && !row.raw.flag("pending_approval") &&
                    ((row.raw["updated_at"] as? JsonPrimitive)?.longOrNull ?: 0L) >
                    ((row.raw["last_read_at"] as? JsonPrimitive)?.longOrNull ?: 0L)
                conversations.setConversationUnreadGeneration(localChat(row.id), unread)
            }
        }
    }
    suspend fun refreshChats() = chatRefresh.withLock {
        val client = api ?: return@withLock
        val archiveVersion = archiveRevision.get()
        val rows = client.allChats(includeFolders = false)
        val pinnedRows = runCatching { client.pinnedChats() }.getOrNull()
        if (client !== api) return@withLock
        val pinnedIds = pinnedRows?.map { it.id }?.toSet()
        runCatching { client.archivedChatTitles() }.onSuccess { archived ->
            if (client === api && archiveVersion == archiveRevision.get()) replaceArchived(archived)
        }.onFailure { if (it is CancellationException) throw it }
        publishTitles(client, rows + pinnedRows.orEmpty(), pinnedIds = pinnedIds, archiveVersion = archiveVersion)
        folderStore.refresh(client, emptyMap()) { client === api }
        for ((folder, _) in folderStore.state.value.tree()) {
            if (folderStore.state.value.isExpanded(folder.id) && mutableFolderPages.value[folder.id]?.page == null)
                runCatching { loadFolderChats(folder.id) }
        }
        val remoteActive = rows.filter { it.raw.flag("active") }.map { localChat(it.id) }.toMutableSet()
        val watched = rows.filter { it.raw.flag("active") || it.raw.flag("pending_approval") }.map { localChat(it.id) } +
            mutableActive.value + folderWatches + listOfNotNull(observedChat)
        for (local in watched.distinct()) {
            if (client !== api) return@withLock
            if (local in owned || conversations.getLiveRun(local) != null) continue
            val id = remoteChat(local) ?: continue
            if (messageSync.isTemporary(local)) continue
            val row = rows.firstOrNull { it.id == id }
            val cached = remoteChats[local]
            if (cached != null) {
                val unchanged = row == null || cached.raw["updated_at"] == row.raw["updated_at"]
                val active = row?.raw?.flag("active") == true || cached.active
                val pending = row?.raw?.flag("pending_approval") == true ||
                    pendingCalls(cached.messages[cached.currentId] ?: JsonObject(emptyMap())).isNotEmpty()
                // OWU saves machine/directory changes without changing the chat's activity time.
                if (unchanged && !active && !pending && local != observedChat) continue
            }
            val chat = client.chat(id)
            if (client !== api) return@withLock
            if (remoteChats[local] !== cached) continue
            rememberChat(local, chat)
            if ("folder_id" in chat.raw) folderStore.recordChat(local, chat.raw.string("folder_id").takeIf(String::isNotBlank))
            val calls = pendingCalls(chat.messages[chat.currentId] ?: JsonObject(emptyMap()))
            val running = chat.active || calls.isNotEmpty()
            if (running) remoteActive += local else remoteActive -= local
            if (local in folderWatches && !running) folderWatches.remove(local)
            project(local, chat)
            calls.forEach { call -> handlePending(local, chat, call) }
        }
        mutableActive.value = remoteActive + owned
    }
    internal suspend fun project(local: String, remote: OwuChat) {
        if (local in owned || conversations.getLiveRun(local) != null) return
        val stamp = (remote.raw["updated_at"] as? JsonPrimitive)?.longOrNull?.times(1000) ?: System.currentTimeMillis()
        if ("archived" in remote.raw) recordArchived(local, remote.raw.flag("archived"))
        val old = conversations.getConversation(local)
        val ordered = mutableListOf<Pair<String, JsonObject>>()
        val seen = mutableSetOf<String>()
        fun visit(id: String) {
            if (!seen.add(id)) return
            val raw = remote.messages[id] ?: return
            raw.string("parentId").takeIf(String::isNotBlank)?.let(::visit)
            ordered += id to raw
        }
        remote.messages.keys.forEach(::visit)
        val nativeMessages = mutableListOf<MessageEntity>()
        val runs = mutableListOf<RunEntity>()
        ordered.forEach { (id, raw) ->
            val localId = localMessage(local, id)
            val previous = conversations.getMessage(localId)
            val model = agoraMessage(if (!remote.active) JsonObject(raw + ("done" to JsonPrimitive(true))) else raw)
            val segments = model.segments.orEmpty()
            val attachments = remoteAttachments(checkNotNull(api), raw, context)
            val parent = raw.string("parentId").takeIf { it in remote.messages }?.let { localMessage(local, it) }
            val root = previous?.runId ?: stable("run:$local:$id")
            val parentRun = parent?.let { parentId -> nativeMessages.firstOrNull { it.id == parentId }?.runId ?: conversations.getMessage(parentId)?.runId }
            if (previous == null) runs += RunEntity(root, local, parentRun, RunStatus.COMPLETED, null, stamp, stamp,
                endedAt = stamp, endReason = RunEndReason.MODEL_COMPLETED)
            nativeMessages += (previous ?: MessageEntity(id = localId, conversationId = local,
                parentId = parent,
                text = model.text, participant = model.participant,
                timestamp = (raw["timestamp"] as? JsonPrimitive)?.longOrNull?.times(1000) ?: stamp,
                runId = root, runSequence = if (model.participant == Participant.USER) 0 else 1, consumedAtPass = if (model.participant == Participant.USER) 0 else null)).copy(
                parentId = parent,
                text = model.text, thoughts = model.thoughts,
                images = attachments.first,
                attachmentMeta = wireJson.encodeToString(attachments.second),
                status = model.status,
                modelName = raw.string("model").takeIf(String::isNotBlank)?.let { "$OPEN_WEB_UI_ID:$it" },
                toolCallJson = wireJson.encodeToString(segments),
            )
        }
        val selections = remote.branch().associate { raw ->
            (raw.string("parentId").takeIf(String::isNotBlank)?.let { localMessage(local, it) } ?: "null") to localMessage(local, raw.string("id"))
        }
        val runSelections = linkedMapOf<String, String>()
        remote.branch().forEach { raw ->
            val row = nativeMessages.firstOrNull { it.id == localMessage(local, raw.string("id")) } ?: return@forEach
            val parentRun = row.parentId?.let { parentId -> nativeMessages.firstOrNull { it.id == parentId }?.runId }
            if (parentRun != row.runId) runSelections[parentRun ?: "null"] = row.runId
        }
        val conversation = (old ?: ChatEntity(local, remote.title)).copy(title = remote.title, lastUpdated = stamp, dataChangedAt = stamp,
            modelId = remote.modelId.takeIf(String::isNotBlank)?.let { "$OPEN_WEB_UI_ID:$it" },
            isPinned = remote.raw.flag("pinned"), selectedBranchesJson = wireJson.encodeToString(selections),
            selectedRunBranchesJson = wireJson.encodeToString(runSelections))
        conversations.importExternalConversationGraph(listOf(conversation), runs, nativeMessages, replace = false)
    }
    internal suspend fun load(local: String): OwuChat? {
        val client = api ?: return null
        val id = remoteChat(local) ?: return null
        val previous = remoteChats[local]
        val chat = if (messageSync.isTemporary(local)) remoteChats[local] ?: return null else client.chat(id)
        if (api !== client) return null
        if (remoteChats[local] !== previous) return remoteChats[local]
        if (local !in owned && conversations.getLiveRun(local) == null) {
            project(local, chat)
            rememberChat(local, chat)
            if ("folder_id" in chat.raw) folderStore.recordChat(local, chat.raw.string("folder_id").takeIf(String::isNotBlank))
        }
        return chat
    }
    fun open(local: String) {
        observedChat = local
        scope.launch { runCatching { load(local); remoteChat(local)?.takeUnless { messageSync.isTemporary(local) }?.let(socket::join) } }
    }
    suspend fun createChatInFolder(folderId: String, model: String): String {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val execution = executionSettings(null)
        val remote = client.createChat(ModelId.parse(model).modelName, execution.machineId)
        val placed = client.moveChat(remote.id, folderId)
        val chat = client.updateChat(placed.id, JsonObject(execution.patch() + ("params" to generationParams(null))))
        check(client === api) { "OpenWebUI 连接已切换" }
        val local = localChat(chat.id)
        project(local, chat)
        rememberChat(local, chat)
        folderStore.recordChat(local, folderId)
        folderStore.setExpanded(folderId, true)
        mutableFolderPages.update { pages ->
            val previous = pages[folderId] ?: OwuFolderPage()
            pages + (folderId to previous.copy(ids = (listOf(local) + previous.ids).distinct()))
        }
        return local
    }
    suspend fun createFolder(name: String, parentId: String?) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        folderStore.create(client, name, parentId) { api === client }
    }
    internal fun requireAccountIdle() {
        check(owned.isEmpty() && mutableActive.value.isEmpty() && audio.busy.value == 0 && !media.busy.value) { "请等待当前回复、语音或媒体操作完成" }
    }
    private suspend fun activateAccess(access: OwuNativeAuth.Access) {
        val name = settings.customProviders.value.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
        settings.setProviderBaseUrl(name, access.api.endpoint.root).join()
        connection(access.api.endpoint.root, "", interactive = false)
    }
    suspend fun browserLogin(baseUrl: String) {
        requireAccountIdle()
        activateAccess(nativeAuth.browser(createClient(baseUrl, "")))
    }
    suspend fun nativeLogin(baseUrl: String, name: String?, email: String, password: String): JsonObject {
        requireAccountIdle()
        val client = createClient(baseUrl, "")
        val result = client.json(if (name == null) "api/v1/auths/signin" else "api/v1/auths/signup",
            JsonObject(mapOf("email" to email.trim().j(), "password" to password.j()) +
                (name?.let { mapOf("name" to it.trim().j()) } ?: emptyMap()))).jsonObject
        if (result.string("next_step").isBlank()) activateAccess(nativeAuth.adopt(client, result))
        return result
    }
    suspend fun finishNativeLogin(baseUrl: String, result: JsonObject) {
        requireAccountIdle(); activateAccess(nativeAuth.adopt(createClient(baseUrl, ""), result))
    }
    suspend fun selectAccount(saved: OwuSavedAccount) {
        requireAccountIdle()
        nativeAuth.choose(saved.key)
        val name = settings.customProviders.value.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
        settings.setProviderBaseUrl(name, saved.server).join()
        connection(saved.server, "")
    }
    suspend fun forgetAccount(saved: OwuSavedAccount) {
        requireAccountIdle()
        if (account.value?.let { it.id == saved.id && it.server == saved.server } == true) logoutAccount()
        else nativeAuth.forget(createClient(saved.server, ""), saved.key)
    }
    suspend fun logoutAccount(revoke: Boolean = true) {
        requireAccountIdle()
        val provider = settings.customProviders.value.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
        val client = api ?: createClient(settings.providerBaseUrls.value[provider].orEmpty(), "")
        syncJob?.cancel(); socket.close()
        try {
            if (revoke) client.json("api/v1/auths/signout", JsonObject(emptyMap()))
        } finally {
            withContext(NonCancellable) {
            nativeAuth.forget(client)
            api = null; mutableAccount.value = null; userSettings = JsonObject(emptyMap())
            audio.clearAccount(); media.clearAccount()
            messageSync.accountChanged(); remoteChats.clear(); appContexts.clear(); promptRecords.clear()
            mutableContextUsage.value = emptyMap(); mutableContextMessages.value = emptyMap()
            mutableTools.value = emptyList(); mutableKnowledge.value = emptyList(); mutableModelDetails.value = emptyMap()
            mutableMachines.value = emptyList(); mutableMemories.value = emptyList(); mutableActive.value = emptySet()
            mutableArchived.value = emptySet(); folderStore.reset(); mutableFolderPages.value = emptyMap()
            folderWatches.clear(); observedChat = null; chatIds.clear(); messageIds.clear(); libraryNames.clear()
            mutableExecutionRevision.update { it + 1 }
            val name = settings.customProviders.value.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME
            settings.clearOwuCredentials(name)
            }
        }
    }
    fun executionSettings(local: String?): OwuExecutionSettings {
        local?.let { remoteChats[it]?.raw?.obj("chat") }?.let { stored ->
            return OwuExecutionSettings.fromChat(stored, userSettings.obj("ui"))
        }
        val raw = indexPrefs.getString("$identity:execution:${local ?: "new"}", null)
            ?: if (local != null && remoteChat(local) == null) indexPrefs.getString("$identity:execution:new", null) else null
        if (raw != null) return runCatching { wireJson.decodeFromString<OwuExecutionSettings>(raw) }.getOrDefault(OwuExecutionSettings())
        return OwuExecutionSettings(toolIds = userSettings.obj("ui").array("tool_ids").map { it.jsonPrimitive.content })
    }
    suspend fun saveExecutionSettings(local: String?, value: OwuExecutionSettings) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        var saved = if (value.machineId.isBlank()) value.copy(directory = "") else value
        local?.let { owner -> remoteChat(owner)?.let { remote ->
                if (messageSync.isTemporary(owner)) {
                    remoteChats[owner]?.let { old -> rememberChat(owner, old.copy(raw = JsonObject(old.raw + ("chat" to JsonObject(old.raw.obj("chat") + saved.patch(old.raw.obj("chat").array("files"))))))) }
                    return@let
                }
                if (saved.machineId.isNotBlank() && saved.directory.isNotBlank()) {
                    val location = client.setMachineDirectory(saved.machineId, saved.directory, remote)
                    check(location.cwd.isNotBlank()) { "OpenWebUI 未确认工作目录" }
                    saved = saved.copy(directory = location.cwd)
                }
                val files = if (saved.knowledgeIds == null) JsonArray(emptyList()) else client.chat(remote).raw.obj("chat").array("files")
                val chat = client.updateChat(remote, saved.patch(files))
                check(client === api) { "OpenWebUI 连接已切换" }
                rememberChat(owner, chat)
            }
        }
        check(client === api) { "OpenWebUI 连接已切换" }
        indexPrefs.edit().putString("$identity:execution:${local ?: "new"}", wireJson.encodeToString(saved)).apply()
        mutableExecutionRevision.update { it + 1 }
    }
    internal fun rememberChat(local: String, chat: OwuChat) {
        mutableContextMessages.update { it + (local to chat.contextMessageIds().mapTo(linkedSetOf()) { id -> localMessage(local, id) }) }
        val usage = OwuContextUsage.parse(chat.raw.obj("context_usage"))
        mutableContextUsage.update { if (usage == null) it - local else it + (local to usage) }
        val previous = remoteChats.put(local, chat)
        val defaults = userSettings.obj("ui")
        if (previous == null || OwuExecutionSettings.fromChat(previous.raw.obj("chat"), defaults) !=
            OwuExecutionSettings.fromChat(chat.raw.obj("chat"), defaults) || previous.raw.obj("chat").obj("params") != chat.raw.obj("chat").obj("params")) mutableExecutionRevision.update { it + 1 }
        messageSync.revision.update { it + 1 }
    }
    internal suspend fun chatModels(local: String?): List<OwuChoice> {
        val client = api ?: return emptyList()
        if (local != null && remoteChat(local) != null && remoteChats[local] == null) load(local)
        val execution = executionSettings(local)
        val remote = local?.takeUnless { messageSync.isTemporary(it) }?.let(::remoteChat)
        val models = client.models(execution.machineId, remote, execution.directory.takeIf { remote == null }.orEmpty())
            .filter { it.availableForMachine(execution.machineId) }.distinctBy { it.id }
        check(client === api && execution == executionSettings(local)) { "OpenWebUI 会话配置已切换" }
        registerModels(models, settings.customProviders.value.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name ?: OPEN_WEB_UI_NAME)
        return models
    }
    fun generationParams(local: String?): JsonObject {
        local?.let { remoteChats[it]?.raw?.obj("chat") }?.let { return it.obj("params") }
        val raw = indexPrefs.getString("$identity:params:${local ?: "new"}", null)
            ?: if (local != null && remoteChat(local) == null) indexPrefs.getString("$identity:params:new", null) else null
        return raw?.let { runCatching { wireJson.parseToJsonElement(it).jsonObject }.getOrNull() } ?: JsonObject(emptyMap())
    }
    internal fun saveDraftGenerationParams(local: String?, patch: JsonObject) {
        val params = JsonObject(generationParams(local) + patch)
        indexPrefs.edit().putString("$identity:params:${local ?: "new"}", params.toString()).apply()
        mutableExecutionRevision.update { it + 1 }
    }
    suspend fun saveGenerationParam(local: String?, key: String, value: JsonElement) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        var params = JsonObject(generationParams(local) + (key to value))
        local?.let { owner -> remoteChat(owner)?.let { remote ->
            val current = client.chat(remote)
            params = JsonObject(current.raw.obj("chat").obj("params") + (key to value))
            val chat = client.updateChat(remote, jsonObject("params" to params))
            check(client === api) { "OpenWebUI 连接已切换" }
            rememberChat(owner, chat)
        } }
        check(client === api) { "OpenWebUI 连接已切换" }
        indexPrefs.edit().putString("$identity:params:${local ?: "new"}", params.toString()).apply()
        mutableExecutionRevision.update { it + 1 }
    }
    suspend fun refreshKnowledge() {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val rows = linkedMapOf<String, OwuChoice>()
        var page = 1
        while (true) {
            val next = client.knowledge(page++).filter { it.id !in rows }
            if (next.isEmpty()) break
            next.forEach { rows[it.id] = it }
        }
        check(client === api) { "OpenWebUI 连接已切换" }
        knowledgeCatalog = rows.values.toList()
    }
    suspend fun refreshTools() {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val rows = client.tools()
        check(client === api) { "OpenWebUI 连接已切换" }
        toolCatalog = rows
    }
    suspend fun refreshMemories(folderId: String? = memoryFolderId) {
        memoryFolderId = folderId
        val client = api ?: return
        try {
            val suffix = folderId?.let { "?folder_id=$it" }.orEmpty()
            val value = client.json("api/v1/memories/$suffix")
            val rows = OwuApi.choices(value).map { OwuMemory.parse(it.raw) }
            if (api === client && memoryFolderId == folderId) {
                mutableMemories.value = rows
                mutableMemoryError.value = null
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { mutableMemoryError.value = error.message; throw error }
    }
    suspend fun saveMemory(original: OwuMemory?, content: String, type: String, path: String, folderId: String?) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val body = JsonObject(buildMap {
            put("content", content.j()); put("type", type.j()); put("path", path.j())
            if (original == null && folderId != null) put("folder_id", folderId.j())
        })
        val result = client.json(if (original == null) "api/v1/memories/add" else "api/v1/memories/${owuResourceId(original.id)}/update", body)
        check(result is JsonObject && result.string("id").isNotBlank()) { "OpenWebUI 未确认记忆保存结果" }
        check(api === client) { "OpenWebUI 连接已切换" }
        refreshMemories(folderId)
    }
    suspend fun deleteMemory(memory: OwuMemory) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        check(client.json("api/v1/memories/${owuResourceId(memory.id)}", method = "DELETE") == JsonPrimitive(true)) { "OpenWebUI 未确认记忆删除结果" }
        check(api === client) { "OpenWebUI 连接已切换" }
        refreshMemories()
    }
    suspend fun renameFolder(id: String, name: String) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        folderStore.rename(client, id, name) { api === client }
    }
    fun expandFolder(id: String, expanded: Boolean) {
        folderStore.setExpanded(id, expanded)
        val client = api ?: return
        if (expanded && mutableFolderPages.value[id]?.page == null) {
            scope.launch {
                try { loadFolderChats(id) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* The page retains its error and retry action. */ }
            }
        }
        scope.launch {
            try { folderStore.persistExpanded(client, id, expanded) { api === client } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { OwuDiagnostics.error("FOLDER EXPANSION ERROR", error) }
        }
    }
    suspend fun loadFolderChats(id: String, refresh: Boolean = false) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val archiveVersion = archiveRevision.get()
        val lock = folderLoads.getOrPut(id) { Mutex() }
        if (!lock.tryLock()) return
        try {
            val previous = mutableFolderPages.value[id] ?: OwuFolderPage()
            if (!refresh && !previous.hasMore) return
            val page = if (refresh) 1 else previous.page + 1
            mutableFolderPages.update { it + (id to previous.copy(loading = true, error = null, refresh = refresh)) }
            val shared = folderStore.state.value.folders.firstOrNull { it.id == id }?.ownerId
                ?.let { it != mutableAccount.value?.id } == true
            val rows = client.folderChats(id, shared, page)
            if (client !== api || folderStore.state.value.folders.none { it.id == id }) return
            publishTitles(client, rows, id, archiveVersion = archiveVersion)
            if (client !== api) return
            val ids = rows.map { localChat(it.id) }.distinct()
            val combined = if (refresh) ids else (previous.ids + ids).distinct()
            mutableFolderPages.update { it + (id to OwuFolderPage(page, combined,
                hasMore = rows.size >= 10 && (refresh || ids.any { it !in previous.ids }), refresh = false)) }
            val running = rows.filter { it.raw.flag("active") || it.raw.flag("pending_approval") }.map { localChat(it.id) }
            folderWatches += running
            mutableActive.update { active -> active + running }
        } catch (cancelled: CancellationException) {
            if (client === api) mutableFolderPages.update { pages -> pages[id]?.let { pages + (id to it.copy(loading = false)) } ?: pages }
            throw cancelled
        } catch (error: Exception) {
            if (client === api) mutableFolderPages.update { pages -> pages + (id to (pages[id] ?: OwuFolderPage()).copy(loading = false, error = error.message)) }
            OwuDiagnostics.error("FOLDER PAGE ERROR $id", error)
            throw error
        } finally { lock.unlock() }
    }
    suspend fun refreshMachines() {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val available = client.machines()
        if (client === api) mutableMachines.value = available
    }
    suspend fun machineDirectory(machine: String, local: String?): OwuMachineDirectory =
        checkNotNull(api) { "请先连接 OpenWebUI" }.machineDirectory(machine, local?.let(::remoteChat))
    suspend fun machineDirectories(machine: String, path: String, local: String?): OwuDirectoryListing =
        checkNotNull(api) { "请先连接 OpenWebUI" }.machineDirectories(machine, path, local?.let(::remoteChat))
    suspend fun deleteFolder(id: String) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        folderStore.delete(client, id) { api === client }
        mutableFolderPages.update { pages -> pages.filterKeys { key -> folderStore.state.value.folders.any { it.id == key } } }
    }
    fun canMoveChat(local: String): Boolean = remoteChat(local) != null
    suspend fun moveChat(local: String, folderId: String?) {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(remoteChat(local)) { "请先发送消息，将会话保存到 OpenWebUI" }
        val remote = client.moveChat(id, folderId)
        check(client === api) { "OpenWebUI 连接已切换，请重新操作" }
        folderStore.recordChat(local, remote.raw.string("folder_id").takeIf(String::isNotBlank))
        rememberChat(local, remote)
    }
    fun rename(local: String, title: String) { scope.launch { remoteChat(local)?.let { api?.updateChat(it, jsonObject("title" to title.j())) } } }
    fun pin(local: String, pinned: Boolean) { scope.launch { remoteChat(local)?.let { id ->
        val remote = api?.chat(id) ?: return@launch
        if (remote.raw.flag("pinned") != pinned) api?.pin(id)
    } } }
    internal fun replaceArchived(rows: List<OwuChoice>) {
        mutableArchived.value = rows.mapTo(linkedSetOf()) { localChat(it.id) }
        indexPrefs.edit().putStringSet("$identity:archived", mutableArchived.value).apply()
    }
    private fun recordArchived(local: String, archived: Boolean) {
        mutableArchived.update { if (archived) it + local else it - local }
        indexPrefs.edit().putStringSet("$identity:archived", mutableArchived.value).apply()
    }
    suspend fun setChatArchived(local: String, archived: Boolean) = chatManagementWrites.withLock {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(remoteChat(local)) { "请先将会话保存到 OpenWebUI" }
        val saved = client.setChatArchived(id, archived)
        check(client === api) { "OpenWebUI 连接已切换" }
        archiveRevision.incrementAndGet()
        recordArchived(local, archived)
        rememberChat(local, saved)
        project(local, saved)
    }
    internal suspend fun restoreArchivedChat(client: OwuApi, remote: String) {
        check(client === api) { "OpenWebUI 连接已切换" }
        setChatArchived(localChat(remote), false)
    }
    internal suspend fun searchChatPage(text: String, page: Int): OwuChatSearchPage {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val archiveVersion = archiveRevision.get()
        val result = client.searchChats(text, page)
        check(client === api) { "OpenWebUI 连接已切换" }
        publishTitles(client, result.rows, archiveVersion = archiveVersion)
        check(client === api) { "OpenWebUI 连接已切换" }
        return result.copy(rows = result.rows.map { it.copy(id = localChat(it.id)) })
    }
    internal suspend fun searchChatSnippet(local: String, text: String): String {
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(remoteChat(local)) { "OpenWebUI 未找到会话" }
        val snippet = client.chatSearchSnippet(id, text)
        check(client === api) { "OpenWebUI 连接已切换" }
        return snippet
    }
    suspend fun forkChat(local: String, message: String?): String = chatManagementWrites.withLock {
        check(local !in owned && conversations.getLiveRun(local) == null) { "请等待回复完成后再分叉" }
        val client = checkNotNull(api) { "请先连接 OpenWebUI" }
        val id = checkNotNull(remoteChat(local)) { "请先将会话保存到 OpenWebUI" }
        val fork = client.forkChat(id, message?.let { remoteMessage(local, it) })
        check(client === api) { "OpenWebUI 连接已切换" }
        val destination = localChat(fork.id)
        project(destination, fork)
        rememberChat(destination, fork)
        val folder = fork.raw.string("folder_id").takeIf(String::isNotBlank)
        folderStore.recordChat(destination, folder)
        if (folder != null) mutableFolderPages.update { pages ->
            val previous = pages[folder] ?: OwuFolderPage()
            pages + (folder to previous.copy(ids = (listOf(destination) + previous.ids).distinct()))
        }
        destination
    }
    fun delete(local: String) { scope.launch { remoteChat(local)?.let { api?.json("api/v1/chats/$it", method = "DELETE") } } }
    fun deleteMessage(local: String?, message: String) { if (local != null) scope.launch { remoteChat(local)?.let {
        api?.json("api/v1/chats/$it/messages/${remoteMessage(local, message)}", method = "DELETE")
    } } }
    fun messageDeletionCallback(local: String?, message: String, callback: ((Boolean) -> Unit)?): (Boolean) -> Unit = { success ->
        if (success) deleteMessage(local, message)
        callback?.invoke(success)
    }
    fun stop(local: String?) { if (local != null) scope.launch { remoteChat(local)?.let { api?.cancel(it) }; owned.remove(local); folderWatches.remove(local); mutableActive.update { it - local }; load(local) } }
    private val pending = ConcurrentHashMap.newKeySet<String>()
    internal fun handlePending(local: String, chat: OwuChat, call: JsonObject) {
        val messageId = chat.currentId ?: return
        val callId = call.string("call_id").ifBlank { call.string("id") }
        if (!pending.add("${chat.id}|$messageId|$callId")) return
        scope.launch {
            try {
                val payload = runCatching { wireJson.parseToJsonElement(call.string("arguments")).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                val isQuestion = call.string("name") == "ask_user"
                val answer = if (isQuestion) ask(local, payload) else {
                    val request = askUser.open(local, "OpenWebUI 请求执行 ${call.string("name")}：\n${call.string("arguments")}", listOf("允许", "拒绝"), false, true)
                    val result = askUser.awaitAnswers(listOf(request), 240000).firstOrNull()
                    JsonPrimitive(result?.choices?.contains("允许") == true)
                }
                if (isQuestion) api?.resolve(chat.id, messageId, callId, "answer", answer.objOrEmpty().obj("answers"))
                else api?.resolve(chat.id, messageId, callId, if ((answer as? JsonPrimitive)?.booleanOrNull == true) "approve" else "reject")
            } finally { pending.remove("${chat.id}|$messageId|$callId") }
        }
    }
    private fun JsonElement.objOrEmpty() = this as? JsonObject ?: JsonObject(emptyMap())
    private suspend fun answerInteraction(interaction: OwuInteraction) {
        val remote = interaction.payload.string("chat_id")
        val local = chatIds.entries.firstOrNull { it.value == remote }?.key ?: owned.firstOrNull().orEmpty()
        val answer = if (interaction.kind == "request:user_input") ask(local, interaction.payload) else {
            val request = askUser.open(local, interaction.payload.obj("tool_call").string("name").ifBlank { interaction.payload.string("message") }, listOf("允许", "拒绝"), false, true)
            JsonPrimitive(askUser.awaitAnswers(listOf(request), 240000).firstOrNull()?.choices?.contains("允许") == true)
        }
        interaction.respond(answer)
    }
    private suspend fun ask(local: String, payload: JsonObject): JsonObject {
        val questions = payload.array("questions").mapNotNull { it as? JsonObject }
        val set = if (questions.size > 1) askUser.newSetId() else null
        val requests = questions.map { q -> askUser.open(local, q.string("question").ifBlank { q.string("title") },
            q.array("options").map { if (it is JsonObject) it.string("label") else contentText(it) }, false, true, set) }
        val answers = askUser.awaitAnswers(requests, 240000)
        return jsonObject("status" to "answered".j(), "answers" to JsonObject(questions.mapIndexed { i, q ->
            q.string("id").ifBlank { q.string("header") } to (answers.getOrNull(i)?.let { answer ->
                if (!answer.text.isNullOrBlank()) jsonObject("type" to "other".j(), "text" to answer.text.j())
                else jsonObject("type" to "option".j(), "label" to answer.choices.joinToString(", ").j())
            } ?: JsonObject(emptyMap()))
        }.toMap()))
    }
}
