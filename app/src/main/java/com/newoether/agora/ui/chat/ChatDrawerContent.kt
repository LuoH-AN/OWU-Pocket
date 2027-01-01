package com.newoether.agora.ui.chat

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.ui.motion.MotionAwareCircularProgressIndicator as CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.model.ChatConversation
import com.newoether.agora.data.replaceCustomProviderIdsForDisplay
import com.newoether.agora.ui.chat.search.DrawerSearchBar
import com.newoether.agora.ui.chat.search.SearchResultItem
import com.newoether.agora.ui.chat.search.rememberDrawerSearchState
import com.newoether.agora.ui.components.clearFocusOnTap
import com.newoether.agora.ui.common.LocalAgoraHaptics
import com.newoether.agora.ui.motion.LocalAgoraMotionPolicy
import com.newoether.agora.ui.theme.ChatType
import com.newoether.agora.util.verticalEdgeFade
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal val DrawerEdgeFadeTolerance = 2.dp

/** Tonal elevation of the drawer sheet; the header gradient starts from the same colour. */
private val DrawerTonalElevation = 1.dp
private const val DrawerPlacementDuration = 240

/** 12 dp above the bar, then the 56 dp search bar itself. */
private val DrawerHeaderTopPadding = 12.dp
private val DrawerHeaderBarHeight = 56.dp
private val DrawerHeaderContentTop = DrawerHeaderTopPadding + DrawerHeaderBarHeight

/** How far the gradient fades the list once the list has scrolled away from its top. */
private val DrawerHeaderFadeHeight = 40.dp

/** How far the floating header paints; the list scrolls under it and fades out inside it. */
private val DrawerHeaderScrimHeight = DrawerHeaderContentTop + DrawerHeaderFadeHeight

/** 8 dp of breathing room below the bar before the first row. */
private val DrawerListTopInset = DrawerHeaderBarHeight + 8.dp

/** Tasks / Remote / New Chat own the first list row, so every list index moves by this much. */
private const val DrawerActionRows = 1

internal fun isDrawerListAtTop(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffsetPx: Int,
    tolerancePx: Int,
): Boolean =
    firstVisibleItemIndex == 0 &&
        firstVisibleItemScrollOffsetPx <= tolerancePx.coerceAtLeast(0)

internal fun isDrawerListAtBottom(
    totalItemsCount: Int,
    lastVisibleItemIndex: Int?,
    lastVisibleItemEndOffsetPx: Int?,
    viewportEndOffsetPx: Int,
    tolerancePx: Int,
): Boolean {
    if (totalItemsCount == 0) return true
    return lastVisibleItemIndex == totalItemsCount - 1 &&
        lastVisibleItemEndOffsetPx != null &&
        lastVisibleItemEndOffsetPx <= viewportEndOffsetPx + tolerancePx.coerceAtLeast(0)
}

/**
 * The conversation navigation drawer: search box, new-chat button, conversation list with
 * per-item context menu, and the settings button. Reads its own flows from [viewModel];
 * shared host state (drawer slide progress, settings-button position, dialog requests) is
 * written back through callbacks so [ChatApp] keeps owning it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ChatDrawerContent(
    viewModel: ChatViewModel,
    drawerWidth: Dp,
    scope: CoroutineScope,
    inputFocusRequester: FocusRequester,
    drawerVisible: Boolean,
    onRequestClose: suspend () -> Unit,
    onSettingsButtonTop: (Float) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenRemote: () -> Unit,
    onRequestRename: (String, String) -> Unit,
    onRequestDelete: (String) -> Unit,
) {
    val haptics = LocalAgoraHaptics.current
    val motionPolicy = LocalAgoraMotionPolicy.current
    val placementSpec = remember(motionPolicy.allowSpatialTransitions) {
        if (motionPolicy.allowSpatialTransitions) tween<androidx.compose.ui.unit.IntOffset>(DrawerPlacementDuration) else null
    }
    val rowEnterSpec = remember(motionPolicy.allowSpatialTransitions) {
        tween<Float>(120, delayMillis = if (motionPolicy.allowSpatialTransitions) DrawerPlacementDuration else 0)
    }
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height.toFloat()

    val conversationList by viewModel.conversations.collectAsState()
    val peer = rememberDrawerPeer(false)
    val peerStatuses = peer?.chatStatuses?.collectAsState()
    val peerReady = peer?.state?.collectAsState()?.value?.paired == true && peer.pairId != null
    var peerDetails by remember { mutableStateOf<String?>(null) }
    if (peerReady) peerDetails?.let { id ->
        PeerChatDetails(viewModel, peer, id) { peerDetails = null }
    }
    val archivedChats by viewModel.openWebUi.archivedChats.collectAsState()
    val conversations = conversationList.orEmpty().filter { it.id !in archivedChats }
    val folderState by viewModel.openWebUi.folders.collectAsState()
    val folderPages by viewModel.openWebUi.folderPages.collectAsState()
    var folderEditor by remember { mutableStateOf<OwuFolderEditor?>(null) }
    var movingChat by remember { mutableStateOf<String?>(null) }
    var tagsChat by remember { mutableStateOf<String?>(null) }
    var sharingChat by remember { mutableStateOf<String?>(null) }
    var deletingFolder by remember { mutableStateOf<com.newoether.agora.owu.OwuFolder?>(null) }
    tagsChat?.let { OwuChatTagsSheet(it, viewModel) { tagsChat = null } }
    sharingChat?.let { OwuChatShareSheet(it, viewModel) { sharingChat = null } }
    folderEditor?.let { OwuFolderEditorDialog(it, viewModel) { folderEditor = null } }
    movingChat?.let { OwuMoveChatDialog(it, folderState, viewModel) { movingChat = null } }
    deletingFolder?.let { OwuDeleteFolderDialog(it, viewModel) { deletingFolder = null } }
    val folderTree = remember(folderState.folders) { folderState.tree() }
    val foldersById = remember(folderTree) { folderTree.associate { it.first.id to it } }
    val conversationKeys = remember(conversations, folderState, folderPages) {
        folderState.drawerKeys(conversations.map { it.id }, conversations.filter { it.isPinned }.map { it.id }.toSet(),
            folderPages.filterValues { it.page > 0 || it.error != null }.keys,
            folderPages.mapValues { it.value.ids.toSet() }, folderTree)
    }
    val conversationsByKey = remember(conversations) {
        conversations.associateBy { "conversation:${it.id}" }
    }
    val isConversationListLoading = conversationList == null
    val currentConversationId by viewModel.currentConversationId.collectAsState()
    val selectedConversation by viewModel.currentConversation.collectAsState()
    val drawerConversationId = selectedConversation?.takeIf { it.id == currentConversationId }
        ?.parentConversationId ?: currentConversationId
    val isSwitching by viewModel.isSwitching.collectAsState()
    val generatingConversationIds by viewModel.generatingConversationIds.collectAsState()
    val drawerInteractions by viewModel.drawerInteractions.collectAsState()
    val customProviders by viewModel.settings.customProviders.collectAsState()
    val search = rememberDrawerSearchState(viewModel)

    // What the sheet actually paints: surface raised by its tonal elevation. The header gradient uses
    // the same value, so its solid end matches the list background without changing the drawer tone.
    val drawerSurface = MaterialTheme.colorScheme.surfaceColorAtElevation(DrawerTonalElevation)

    ModalDrawerSheet(
        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        drawerTonalElevation = DrawerTonalElevation,
        modifier = Modifier
            .width(drawerWidth)
            .graphicsLayer {
                clip = true
            }
    ) {
        val conversationListState = rememberLazyListState()
        val searchListState = rememberLazyListState()
        val activeListState = if (search.isActive) searchListState else conversationListState
        val edgeFadeTolerancePx = with(density) { DrawerEdgeFadeTolerance.roundToPx() }
        val latestConversations by rememberUpdatedState(conversations)
        val latestConversationKeys by rememberUpdatedState(conversationKeys)
        val latestMotionPolicy by rememberUpdatedState(motionPolicy)
        val submittingConversationIds by viewModel.conversationComposerSubmission
            .activeOwnerIds
            .collectAsState()
        LaunchedEffect(viewModel, conversationListState) {
            viewModel.firstMessageCommitted.collect { conversationId ->
                if (viewModel.currentConversationId.value != conversationId) return@collect
                snapshotFlow {
                    val currentConversations = latestConversations
                    currentConversations.firstOrNull()?.id == conversationId &&
                        conversationListState.layoutInfo.totalItemsCount ==
                            latestConversationKeys.size + DrawerActionRows
                }.first { ready -> ready }
                if (viewModel.currentConversationId.value != conversationId) return@collect
                if (latestMotionPolicy.allowProgrammaticScrollMotion) {
                    conversationListState.animateToAbsoluteTop(
                        estimatedItemSizePx = with(density) { 44.dp.toPx() },
                        minimumStepPx = with(density) { 2.dp.toPx() },
                        feedbackSpec = SendFeedbackScrollSpec,
                    )
                } else {
                    conversationListState.scrollToItem(0)
                }
            }
        }
        val requestPinScroll = rememberDrawerPinScroll(
            listState = conversationListState,
            conversations = conversations,
            itemCount = conversationKeys.size + DrawerActionRows,
            searchActive = search.isActive,
        )
        SideEffect {
            val firstVisibleIndex = conversationListState.firstVisibleItemIndex
            val firstVisibleConversationId = conversationListState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == firstVisibleIndex }
                ?.key
                ?.toString()
            val indexedConversationId = conversationKeys.getOrNull(firstVisibleIndex - DrawerActionRows)
            if (
                !search.isActive &&
                conversationListState.layoutInfo.totalItemsCount == conversationKeys.size + DrawerActionRows &&
                firstVisibleConversationId != null &&
                indexedConversationId != null &&
                indexedConversationId != firstVisibleConversationId &&
                firstVisibleConversationId in conversationKeys
            ) {
                conversationListState.requestScrollToItem(
                    firstVisibleIndex,
                    conversationListState.firstVisibleItemScrollOffset,
                )
            }
        }
        val atTop by remember(activeListState, edgeFadeTolerancePx) {
            derivedStateOf {
                isDrawerListAtTop(
                    firstVisibleItemIndex = activeListState.firstVisibleItemIndex,
                    firstVisibleItemScrollOffsetPx =
                        activeListState.firstVisibleItemScrollOffset,
                    tolerancePx = edgeFadeTolerancePx,
                )
            }
        }
        val atBottom by remember(activeListState, edgeFadeTolerancePx) {
            derivedStateOf {
                val layoutInfo = activeListState.layoutInfo
                val lastVisibleItem = layoutInfo.visibleItemsInfo.maxByOrNull { it.index }
                isDrawerListAtBottom(
                    totalItemsCount = layoutInfo.totalItemsCount,
                    lastVisibleItemIndex = lastVisibleItem?.index,
                    lastVisibleItemEndOffsetPx = lastVisibleItem?.let { it.offset + it.size },
                    viewportEndOffsetPx = layoutInfo.viewportEndOffset,
                    tolerancePx = edgeFadeTolerancePx,
                )
            }
        }
        val stw by animateFloatAsState(if (atTop) 0f else 1f, tween(200))
        val sbw by animateFloatAsState(if (atBottom) 0f else 1f, tween(200))
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .imePadding()
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = DrawerHeaderTopPadding,
                    bottom = 20.dp,
                )
                .clearFocusOnTap()
        ) {
            Crossfade(
                targetState = search.isActive,
                animationSpec = tween(180),
                label = "DrawerConversationContentTransition",
                modifier = Modifier.weight(1f),
            ) { searchActive ->
                val targetResults = search.results.takeIf { searchActive }?.let { results ->
                    if (search.isServerSearch) results else results.filter { "conversation:${it.first.conversationId}" in conversationsByKey }
                }
                if (targetResults == null) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f)) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = !isConversationListLoading,
                                modifier = Modifier.fillMaxSize(),
                                enter = fadeIn(tween(180)),
                                exit = fadeOut(tween(180)),
                            ) {
                                LazyColumn(
                                    state = conversationListState,
                                    contentPadding = PaddingValues(top = DrawerListTopInset),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalEdgeFade(
                                        edgeFadeDp = 40f,
                                        topWeight = stw,
                                        bottomWeight = sbw,
                                    ),
                            ) {
                                item(key = "drawer:actions", contentType = "actions") {
                                    DrawerPrimaryActions(
                                        isSwitching = isSwitching,
                                        onNewChat = {
                                            if (!isSwitching) {
                                                viewModel.createNewChat()
                                                scope.launch {
                                                    onRequestClose()
                                                    inputFocusRequester.requestFocus()
                                                }
                                            }
                                        },
                                    )
                                    OwuNewFolderButton(enabled = !isSwitching) { folderEditor = OwuFolderEditor() }
                                }
                                items(
                                    conversationKeys,
                                    key = { it },
                                    contentType = { it.substringBefore(':') },
                                ) { key ->
                                    // Every row, including section labels, follows the same placement.
                                    // New contents appear after travel; collapsed contents leave immediately.
                                    val rowMotion = Modifier.animateItem(
                                        fadeInSpec = rowEnterSpec,
                                        placementSpec = placementSpec,
                                        fadeOutSpec = null,
                                    )
                                    if (key.startsWith("folder-page:")) {
                                        val id = key.removePrefix("folder-page:")
                                        Box(rowMotion) { OwuFolderPageControls(id, folderPages[id], !isSwitching, viewModel) }
                                        return@items
                                    }
                                    if (key.startsWith("folder:")) {
                                        val (folder, depth) = foldersById.getValue(key.removePrefix("folder:"))
                                        OwuDrawerFolder(folder, depth, folderState.isExpanded(folder.id), !isSwitching, viewModel,
                                            onEdit = { folderEditor = it }, onDelete = { deletingFolder = it },
                                            onNewChat = {
                                                viewModel.createNewChatInFolder(folder.id) {
                                                    scope.launch { onRequestClose(); inputFocusRequester.requestFocus() }
                                                }
                                            },
                                            modifier = rowMotion)
                                        return@items
                                    }
                                    if (key.startsWith("section:")) {
                                        Text(
                                            stringResource(if (key == "section:pinned") {
                                                R.string.pinned_conversations
                                            } else {
                                                R.string.owu_ungrouped
                                            }),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = rowMotion
                                                .fillMaxWidth()
                                                // Extra top space separates Conversations from the Pinned group.
                                                .padding(
                                                    start = 16.dp,
                                                    end = 16.dp,
                                                    top = if (key == "section:pinned") 8.dp else 12.dp,
                                                    bottom = 8.dp,
                                                )
                                                .semantics { heading() },
                                        )
                                        return@items
                                    }
                                    val conversation = conversationsByKey.getValue(key)
                                    val folderDepth = if (conversation.isPinned) 0 else folderState.chatFolders[conversation.id]
                                        ?.let { foldersById[it]?.second?.plus(1) } ?: 0
                                    val isSelected = conversation.id == drawerConversationId
                                    val visibleConversationTitle = replaceCustomProviderIdsForDisplay(
                                        conversation.title,
                                        customProviders,
                                    )
                                    val isGenerating = conversation.id in generatingConversationIds
                                    val indicator = resolveDrawerConversationIndicator(
                                        isGenerating = isGenerating,
                                        isSelected = isSelected,
                                        hasUnreadGeneration = conversation.hasUnreadGeneration,
                                        interaction = drawerInteractions.drawerInteraction(conversation.id),
                                    )
                                    val menuEnabled = !isSwitching
                                    val deleteEnabled = menuEnabled &&
                                        conversation.id !in submittingConversationIds
                                    var showMenu by remember { mutableStateOf(false) }
                                    var pressOffset by remember { mutableStateOf(DpOffset.Zero) }
                                    var lastPosition by remember {
                                        mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
                                    }
                                    val density = LocalDensity.current
                                    val selectionContainerColor by animateColorAsState(
                                        targetValue = if (isSelected) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            Color.Transparent
                                        },
                                        animationSpec = tween(durationMillis = 250),
                                        label = "drawerConversationSelectionContainer",
                                    )
                                    val selectionContentColor by animateColorAsState(
                                        targetValue = if (isSelected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        animationSpec = tween(durationMillis = 250),
                                        label = "drawerConversationSelectionContent",
                                    )
                                    val selectionIndicatorColor by animateColorAsState(
                                        targetValue = if (isSelected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        animationSpec = tween(durationMillis = 250),
                                        label = "drawerConversationSelectionIndicator",
                                    )

                                    Box(
                                        modifier = rowMotion,
                                    ) {
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = (folderDepth.coerceAtMost(8) * 12).dp)
                                                .height(44.dp)
                                                .padding(vertical = 2.dp)
                                                .clip(CircleShape)
                                                .pointerInput(showMenu) {
                                                    if (!showMenu) {
                                                        awaitPointerEventScope {
                                                            while (true) {
                                                                val event = awaitPointerEvent(
                                                                    PointerEventPass.Initial,
                                                                )
                                                                lastPosition =
                                                                    event.changes.first().position
                                                            }
                                                        }
                                                    }
                                                }
                                                .combinedClickable(
                                                    enabled = !isSwitching,
                                                    hapticFeedbackEnabled = false,
                                                    onClick = {
                                                        if (!isSelected) viewModel.selectConversation(conversation.id)
                                                        scope.launch {
                                                            onRequestClose()
                                                        }
                                                    },
                                                    onLongClick = {
                                                        haptics.longPress()
                                                        pressOffset = with(density) {
                                                            val x = lastPosition.x
                                                                .toDp()
                                                                .coerceIn(16.dp, 200.dp)
                                                            DpOffset(
                                                                x,
                                                                lastPosition.y.toDp() - 28.dp,
                                                            )
                                                        }
                                                        showMenu = true
                                                    }
                                                ),
                                            color = selectionContainerColor,
                                            shape = CircleShape
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Crossfade(
                                                    targetState = visibleConversationTitle,
                                                    animationSpec = tween(
                                                        durationMillis = 200,
                                                        easing = FastOutSlowInEasing,
                                                    ),
                                                    modifier = Modifier.weight(1f),
                                                    label = "DrawerConversationTitleCrossfade",
                                                ) { title ->
                                                    Text(
                                                        text = title,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = selectionContentColor,
                                                    )
                                                }
                                                DrawerTrailingStatus(
                                                    peerStatuses?.value?.get(conversation.id), indicator, selectionIndicatorColor,
                                                )
                                            }
                                        }

                                        AgoraDropdownMenu(
                                            containerColor =
                                                MaterialTheme.colorScheme.surfaceContainer,
                                            tonalElevation = 16.dp,
                                            expanded = showMenu,
                                            onDismissRequest = { showMenu = false },
                                            offset = pressOffset
                                        ) {
                                            val remoteMenuEnabled = menuEnabled && viewModel.openWebUi.canMoveChat(conversation.id)
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.owu_mark_unread)) },
                                                leadingIcon = { Icon(Icons.Rounded.MarkChatUnread, null) },
                                                enabled = remoteMenuEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    scope.launch {
                                                        try {
                                                            viewModel.openWebUi.messageSync.markUnread(conversation.id)
                                                            if (viewModel.currentConversationId.value == conversation.id) viewModel.createNewChat()
                                                        }
                                                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                                        catch (failure: Exception) { viewModel.emitSnackbar(failure.message.orEmpty()) }
                                                    }
                                                },
                                            )
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.owu_chat_tags)) },
                                                leadingIcon = { Icon(Icons.Rounded.Label, null) },
                                                enabled = remoteMenuEnabled,
                                                onClick = { showMenu = false; tagsChat = conversation.id },
                                            )
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.owu_share_link)) },
                                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                                enabled = remoteMenuEnabled,
                                                onClick = { showMenu = false; sharingChat = conversation.id },
                                            )
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.owu_archive_chat)) },
                                                leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                                                enabled = remoteMenuEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    scope.launch {
                                                        try { viewModel.archiveConversation(conversation.id) }
                                                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                                        catch (failure: Exception) { viewModel.emitSnackbar(failure.message.orEmpty()) }
                                                    }
                                                },
                                            )
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.owu_move_to_folder)) },
                                                leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                                                enabled = menuEnabled && viewModel.openWebUi.canMoveChat(conversation.id),
                                                onClick = { showMenu = false; movingChat = conversation.id },
                                            )
                                            if (folderState.chatFolders[conversation.id] != null) AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.owu_remove_from_folder)) },
                                                enabled = menuEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    scope.launch {
                                                        try { viewModel.openWebUi.moveChat(conversation.id, null) }
                                                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                                        catch (error: Exception) { viewModel.emitSnackbar(error.message.orEmpty()) }
                                                    }
                                                },
                                            )
                                            if (peerReady) DrawerPeerActions(
                                                viewModel, peer, conversation.id,
                                                peerStatuses?.value?.containsKey(conversation.id) == true,
                                                enabled = menuEnabled,
                                                details = { peerDetails = conversation.id },
                                                dismiss = { showMenu = false },
                                            )
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(if (conversation.isPinned) {
                                                    R.string.unpin_conversation
                                                } else {
                                                    R.string.pin_conversation
                                                })) },
                                                leadingIcon = {
                                                    Icon(
                                                        if (conversation.isPinned) Icons.Outlined.PushPin
                                                        else Icons.Rounded.PushPin,
                                                        contentDescription = null,
                                                    )
                                                },
                                                enabled = menuEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    if (!conversation.isPinned) {
                                                        requestPinScroll(conversation.id)
                                                    }
                                                    viewModel.setConversationPinned(
                                                        conversation.id, !conversation.isPinned,
                                                    )
                                                },
                                            )
                                            AgoraDropdownMenuItem(
                                                text = {
                                                    Text(stringResource(R.string.generate_title))
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.Refresh,
                                                        contentDescription = null,
                                                    )
                                                },
                                                enabled = menuEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    viewModel.generateTitle(conversation.id)
                                                }
                                            )
                                            AgoraDropdownMenuItem(
                                                text = { Text(stringResource(R.string.rename)) },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.Edit,
                                                        contentDescription = null,
                                                    )
                                                },
                                                enabled = menuEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    onRequestRename(
                                                        conversation.id,
                                                        conversation.title,
                                                    )
                                                }
                                            )
                                            AgoraDropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (peerReady && peerStatuses?.value?.containsKey(conversation.id) == true)
                                                                R.string.peer_trash_action else R.string.delete,
                                                        ),
                                                        color = if (deleteEnabled) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.error.copy(
                                                                alpha = 0.5f,
                                                            )
                                                        },
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.Delete,
                                                        contentDescription = null,
                                                        tint = if (deleteEnabled) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.error.copy(
                                                                alpha = 0.5f,
                                                            )
                                                        },
                                                    )
                                                },
                                                enabled = deleteEnabled,
                                                onClick = {
                                                    showMenu = false
                                                    onRequestDelete(conversation.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = isConversationListLoading,
                                modifier = Modifier.fillMaxSize(),
                                enter = fadeIn(tween(180)),
                                exit = fadeOut(tween(180)),
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(36.dp),
                                        strokeWidth = 4.dp,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val grouped = targetResults.groupBy { it.first.conversationId }
                    val titleMap = conversations.associate { it.id to it.title } + search.titles
                    LazyColumn(
                        state = searchListState,
                        contentPadding = PaddingValues(top = DrawerListTopInset),
                        modifier = Modifier.fillMaxSize().verticalEdgeFade(
                            edgeFadeDp = 40f, topWeight = stw, bottomWeight = sbw,
                        ),
                    ) {
                        items(grouped.entries.toList(), key = { "search:${it.key}" }) { (convId, entries) ->
                            if (search.isServerSearch) LaunchedEffect(search.query, convId) { search.loadSnippet(convId) }
                            SearchResultItem(
                                title = titleMap[convId]?.let { title ->
                                    val path = folderState.path(folderState.chatFolders[convId])
                                    if (path.isBlank()) title else "$path · $title"
                                } ?: stringResource(R.string.unknown),
                                messages = entries.map { it.first },
                                score = entries.maxOfOrNull { it.second } ?: 0f,
                                query = search.query,
                                customProviders = customProviders,
                                serverResult = search.isServerSearch,
                                onClick = {
                                    if (convId != drawerConversationId) viewModel.selectConversation(convId)
                                    scope.launch { onRequestClose() }
                                },
                            )
                        }
                        if (targetResults.isEmpty() && !search.isSearching && search.error == null) item {
                            Text(stringResource(R.string.search_no_results), modifier = Modifier.padding(12.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                        search.error?.let { message -> item {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(enabled = !search.isSearching, onClick = { scope.launch { search.retry() } }) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        } }
                        if (search.hasMore && search.error == null) item {
                            TextButton(modifier = Modifier.fillMaxWidth(), enabled = !search.isSearching,
                                onClick = { scope.launch { search.loadMore() } }) {
                                if (search.isSearching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                else Text(stringResource(R.string.owu_load_more))
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            FilledTonalButton(
                onClick = {
                    focusManager.clearFocus()
                    onOpenSettings()
                    scope.launch { onRequestClose() }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .onGloballyPositioned { coords ->
                        val buttonTopPx = coords.positionInWindow().y
                        onSettingsButtonTop((windowHeightPx - buttonTopPx) / density.density)
                    },
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Settings, null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.settings), style = ChatType.drawerButton)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(DrawerHeaderScrimHeight)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DrawerHeaderContentTop)
                    .background(drawerSurface)
            ) {
                Spacer(modifier = Modifier.height(DrawerHeaderTopPadding))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    DrawerSearchBar(
                        query = search.query,
                        onQueryChange = { search.query = it },
                        searching = search.isSearching,
                        drawerVisible = drawerVisible,
                    )
                }
            }
            // Only once the content has scrolled up under the bar does the fade band appear.
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DrawerHeaderFadeHeight)
                    .background(
                        Brush.verticalGradient(
                            0f to drawerSurface.copy(alpha = stw),
                            1f to drawerSurface.copy(alpha = 0f),
                        )
                    )
            )
        }
        }
    }
}
