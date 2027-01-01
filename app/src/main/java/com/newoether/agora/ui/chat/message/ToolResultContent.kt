package com.newoether.agora.ui.chat.message

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.newoether.agora.ui.motion.MotionAwareCircularProgressIndicator as CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.model.MessageSegment
import com.newoether.agora.model.ToolImageAttachment
import com.newoether.agora.ui.chat.MEDIA_LOADING_INDICATOR_STROKE_WIDTH
import com.newoether.agora.ui.chat.MEDIA_STATE_CROSSFADE_MILLIS
import com.newoether.agora.ui.chat.MediaLoadPresentation
import com.newoether.agora.ui.theme.ChatType
import com.newoether.agora.ui.theme.MonoFamily
import com.newoether.agora.util.NoAutoScrollSelectionContainer

internal val LocalToolImageLoader =
    staticCompositionLocalOf<(suspend (String, String) -> ToolImageAttachment)?> { null }

@Composable
internal fun ResolvedToolDetailContent(
    segment: MessageSegment,
    onMediaClick: (List<String>, Int) -> Unit,
) {
    val presentation = currentResources().toolDetailPresentation(segment)
    val body = presentation.body
    val state = ToolPresentationResolver.resolve(segment)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (body !is ToolDetailBody.Shell && body !is ToolDetailBody.Active) MetaPill(currentResources().remoteEventStatus(state))
        presentation.codeArgument?.let { ToolOutputText(it.text, "command:${segment.toolCallId}", it.language) }
        if (segment.toolImages.isNotEmpty() || segment.toolImageRequestKey != null) {
            ToolImageResults(segment.toolImages, segment.isImageGenerationSegment(), onMediaClick,
                segment.toolCallId, segment.toolImageRequestKey)
        }
        when (body) {
            is ToolDetailBody.Active -> ToolActiveContent(body.text, body.output, body.progress)
            is ToolDetailBody.Failed -> {
                ToolOutputText(body.text, "error:${segment.toolCallId}")
                body.output?.takeIf { it.isNotBlank() && it != body.text }?.let { ToolOutputText(it, "output:${segment.toolCallId}") }
            }
            is ToolDetailBody.Stopped -> ToolOutputText(body.text, "stopped:${segment.toolCallId}")
            is ToolDetailBody.Muted -> if (body.text != currentResources().toolSummary(state)) ToolOutputText(body.text, "result:${segment.toolCallId}")
            is ToolDetailBody.JsonContent -> body.values.distinct().forEachIndexed { index, value ->
                ToolOutputText(value, "result:${segment.toolCallId}:$index")
            }
            is ToolDetailBody.Shell -> ShellResult(body, segment.toolCallId)
            is ToolDetailBody.Paths -> ToolOutputFrame(body.values.joinToString("\n") { it.full }, "paths:${segment.toolCallId}") { FileGlobResult(body) }
            is ToolDetailBody.Grep -> ToolOutputFrame(body.groups.joinToString("\n") { group ->
                group.path.full + "\n" + group.rows.joinToString("\n") { (it as? ToolDetailCodeRow.Line)?.text ?: "…" }
            }, "grep:${segment.toolCallId}") { FileGrepResult(body) }
            is ToolDetailBody.FileContent -> ToolOutputFrame(body.content, "file:${segment.toolCallId}") { FileReadResult(body) }
            is ToolDetailBody.Edit -> FileEditResult(body)
            is ToolDetailBody.Search -> ToolOutputFrame(body.results.joinToString("\n\n") {
                listOfNotNull(it.title, it.url, it.snippet).joinToString("\n")
            }, "search:${segment.toolCallId}") { WebSearchResult(body) }
        }
        // Protocol fields and supplemental evidence never appear in the main result.
        val raw = listOfNotNull(segment.toolArgs, segment.toolResult, segment.toolProgress,
            segment.toolResultText, segment.toolStructuredResult, (body as? ToolDetailBody.Shell)?.metadata).plus(presentation.supplemental)
            .filter(String::isNotBlank).distinct()
        if (raw.isNotEmpty()) {
            ToolOutputFrame(raw.joinToString("\n\n"), "raw:${segment.toolCallId}",
                label = stringResource(R.string.owu_tool_show_raw), initiallyCollapsed = true) {
                raw.forEachIndexed { index, value -> ToolOutputText(value, "raw:${segment.toolCallId}:$index") }
            }
        }
    }
}

internal fun toolDetailHorizontalPadding(segment: MessageSegment): Dp =
    when (ToolPresentationResolver.resolve(segment).kind) {
        ToolKind.WEB_SEARCH -> 16.dp
        else -> 24.dp
    }

internal fun projectToolImageOccurrences(
    images: List<ToolImageAttachment>,
): StoredMediaOccurrenceProjection {
    val paths = mutableListOf<String>()
    val indices = images.map { image ->
        if (image.unavailable || image.path.isBlank()) null else {
            paths += image.path
            paths.lastIndex
        }
    }
    return StoredMediaOccurrenceProjection(paths, indices)
}

@Composable
private fun ToolImageResults(
    images: List<ToolImageAttachment>,
    squareCrop: Boolean,
    onMediaClick: (List<String>, Int) -> Unit,
    toolCallId: String?,
    requestKey: String?,
) {
    val displayImages = remember(images) {
        images.filter { it.path.isNotBlank() || it.unavailable }
    }
    val mediaProjection = remember(displayImages) {
        projectToolImageOccurrences(displayImages)
    }
    val paths = mediaProjection.urls
    val loader = LocalToolImageLoader.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (requestKey != null && toolCallId != null && displayImages.isEmpty()) {
            key(toolCallId, requestKey) {
                ToolImagePreview(image = null, squareCrop = false,
                    loadImage = { checkNotNull(loader).invoke(toolCallId, requestKey) },
                    onClick = { onMediaClick(listOf(it.path), 0) })
            }
        }
        displayImages.forEachIndexed { index, image ->
            key(index, image.path) {
                ToolImagePreview(
                    image = image,
                    squareCrop = squareCrop,
                    onClick = {
                        mediaProjection.indexByDisplayItem[index]?.let { mediaIndex ->
                            onMediaClick(paths, mediaIndex)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ToolImagePreview(
    image: ToolImageAttachment?,
    squareCrop: Boolean,
    loadImage: (suspend () -> ToolImageAttachment)? = null,
    onClick: (ToolImageAttachment) -> Unit,
) {
    var attachment by remember(image) { mutableStateOf(image) }
    val aspectRatio = remember(image?.width, image?.height) {
        val width = image?.width?.takeIf { it > 0 }
        val height = image?.height?.takeIf { it > 0 }
        if (width == null || height == null) {
            1f
        } else {
            (width.toFloat() / height.toFloat()).coerceIn(0.55f, 2.2f)
        }
    }
    val initialState = if (image?.unavailable == true) {
        MediaLoadPresentation.FAILED
    } else MediaLoadPresentation.LOADING
    var loadState by remember(image) { mutableStateOf(initialState) }
    var presentedState by remember(image) { mutableStateOf(initialState) }
    val targetState = if (attachment?.unavailable == true) {
        MediaLoadPresentation.FAILED
    } else loadState
    LaunchedEffect(targetState) {
        presentedState = targetState
    }
    LaunchedEffect(image) {
        if (image?.unavailable != true && loadImage != null) {
            try { attachment = loadImage() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { loadState = MediaLoadPresentation.FAILED }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val previewHeight = if (squareCrop) {
            maxWidth
        } else if (loadImage != null) {
            maxWidth
        } else {
            (maxWidth / aspectRatio).coerceIn(140.dp, 420.dp)
        }
        val previewModifier = Modifier.fillMaxWidth().height(previewHeight)
        Box(
            modifier = previewModifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                )
                .clickable(
                    enabled = attachment?.unavailable == false &&
                        presentedState == MediaLoadPresentation.LOADED,
                    onClick = { attachment?.takeUnless { it.unavailable }?.let(onClick) },
                ),
            contentAlignment = Alignment.Center,
        ) {
            val displayedImage = attachment
            if (displayedImage != null && !displayedImage.unavailable) coil.compose.AsyncImage(
                model = displayedImage.path,
                contentDescription = stringResource(R.string.tool_view_image),
                contentScale = if (squareCrop) ContentScale.Crop else ContentScale.Fit,
                alignment = Alignment.Center,
                onLoading = { loadState = MediaLoadPresentation.LOADING },
                onSuccess = { loadState = MediaLoadPresentation.LOADED },
                onError = { loadState = MediaLoadPresentation.FAILED },
                modifier = previewModifier,
            )
            Crossfade(
                targetState = presentedState,
                animationSpec = tween(MEDIA_STATE_CROSSFADE_MILLIS),
                label = "toolImagePreview",
                modifier = Modifier.fillMaxSize(),
            ) { state ->
                when (state) {
                    MediaLoadPresentation.LOADING -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = MEDIA_LOADING_INDICATOR_STROKE_WIDTH,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    MediaLoadPresentation.LOADED -> Spacer(Modifier.fillMaxSize())
                    MediaLoadPresentation.FAILED -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BrokenImage,
                            contentDescription = stringResource(R.string.attachment_copy_failed_image),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                .copy(alpha = 0.55f),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolSectionLabel(text: String) {
    Text(
        text = text,
        style = ChatType.meta,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun ToolActiveContent(text: String, output: String?, progress: Float?) {
    Text(
        text = text,
        style = ChatType.metaNormal,
        color = MaterialTheme.colorScheme.primary,
    )
    if (progress != null) {
        val clamped = progress.coerceIn(0f, 1f)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { clamped },
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "${(clamped * 100).toInt()}%",
                style = ChatType.meta.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (!output.isNullOrBlank()) {
        Spacer(Modifier.height(8.dp))
        ToolOutputText(output, "active-output")
    }
}

@Composable
private fun ToolErrorContent(message: String) {
    GenerationTerminalText(
        text = message,
        selectable = true,
        fillWidth = true,
    )
}

@Composable
internal fun ToolMutedContent(message: String) {
    Text(
        text = message,
        style = ChatType.metaNormal,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}


@Composable
private fun ShellResult(body: ToolDetailBody.Shell, callId: String?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetaPill(text = body.status, emphasized = true)
        MetaPill(body.device)
    }
    body.error?.let {
        Spacer(Modifier.height(8.dp))
        ToolOutputText(it, "shell-error:$callId")
    }
    body.output?.let {
        Spacer(Modifier.height(8.dp))
        ToolOutputText(it, "tool-output:$callId")
    }

}

@Composable
private fun WebSearchResult(
    body: ToolDetailBody.Search,
) {
    val uriHandler = LocalUriHandler.current
    val resultShape = RoundedCornerShape(12.dp)
    Column {
        body.results.forEachIndexed { index, item ->
            val title = item.title
            val url = item.url
            val safeUrl = item.safeUrl
            val snippet = item.snippet
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(resultShape)
                    .clickable(
                        enabled = safeUrl != null,
                        onClick = {
                            safeUrl?.let { destination ->
                                runCatching { uriHandler.openUri(destination) }
                            }
                        },
                    )
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                Text(
                    text = title,
                    style = ChatType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!snippet.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = snippet,
                        style = ChatType.thoughtBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!url.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = url,
                        style = ChatType.micro,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (index < body.results.lastIndex) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )
            }
        }
    }
}

@Composable
internal fun TerminalOutput(output: String) {
    ToolOutputText(output, "terminal-output")
}

@Composable
internal fun MetaPill(
    text: String,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (emphasized) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val contentColor = if (emphasized) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = ChatType.meta,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
