package com.newoether.agora.ui.settings

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import kotlin.math.*

internal fun canvasNodes(data: JsonObject): List<JsonObject> = data.obj("nodes").mapNotNull { (id, raw) -> (raw as? JsonObject)?.let { JsonObject(it + mapOf("id" to id.j(), "_owu_original" to it)) } }
private data class CanvasViewport(val scale: Float, val origin: Offset) {
    fun point(x: Double, y: Double) = Offset(x.toFloat() * scale, y.toFloat() * scale) + origin
}
private fun canvasViewport(nodes: List<JsonObject>, size: Size, zoom: Float, pan: Offset): CanvasViewport {
    val x = nodes.minOfOrNull { it.number("x") } ?: 0.0
    val y = nodes.minOfOrNull { it.number("y") } ?: 0.0
    val width = ((nodes.maxOfOrNull { it.number("x") + it.number("width", 180.0) } ?: 300.0) - x).coerceAtLeast(100.0)
    val height = ((nodes.maxOfOrNull { it.number("y") + it.number("height", 100.0) } ?: 200.0) - y).coerceAtLeast(100.0)
    val scale = (min((size.width - 32) / width, (size.height - 32) / height).toFloat().coerceAtLeast(.01f)) * zoom
    return CanvasViewport(scale, Offset(16 - x.toFloat() * scale, 16 - y.toFloat() * scale) + pan)
}
private fun canvasColor(node: JsonObject, fallback: Color): Color = when (val color = node.string("color")) {
    "1" -> Color(0xFFE06C75); "2" -> Color(0xFFE5A260); "3" -> Color(0xFFCEB74D); "4" -> Color(0xFF69A87D); "5" -> Color(0xFF4BA4A8); "6" -> Color(0xFFB18AD1)
    else -> runCatching { Color(android.graphics.Color.parseColor(color)) }.getOrDefault(fallback)
}
@Composable
internal fun OwuCanvasPreview(data: JsonObject, modifier: Modifier, select: (JsonObject) -> Unit) {
    val nodes = canvasNodes(data)
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val ink = MaterialTheme.colorScheme.onSurface
    val fallback = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.surfaceContainer
    Canvas(modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp)).pointerInput(data, zoom, pan) { detectTapGestures { tap ->
        val viewport = canvasViewport(nodes, Size(size.width.toFloat(), size.height.toFloat()), zoom, pan)
        nodes.asReversed().firstOrNull { node ->
            val corner = viewport.point(node.number("x"), node.number("y"))
            tap.x >= corner.x && tap.y >= corner.y && tap.x <= corner.x + node.number("width", 180.0) * viewport.scale && tap.y <= corner.y + node.number("height", 100.0) * viewport.scale
        }?.let(select)
    } }.pointerInput(Unit) { detectTransformGestures { _, delta, scale, _ -> zoom = (zoom * scale).coerceIn(.3f, 8f); pan += delta } }) {
        drawRoundRect(background, cornerRadius = androidx.compose.ui.geometry.CornerRadius(24f))
        val viewport = canvasViewport(nodes, size, zoom, pan)
        data.obj("edges").values.mapNotNull { it as? JsonObject }.forEach { edge ->
            val from = nodes.firstOrNull { it.string("id") == edge.string("fromNode") }
            val to = nodes.firstOrNull { it.string("id") == edge.string("toNode") }
            if (from != null && to != null) {
                val a = viewport.point(from.number("x") + from.number("width", 180.0) / 2, from.number("y") + from.number("height", 100.0) / 2)
                val b = viewport.point(to.number("x") + to.number("width", 180.0) / 2, to.number("y") + to.number("height", 100.0) / 2)
                val color = canvasColor(edge, fallback); drawLine(color, a, b, 2f)
                if (edge.string("toEnd") == "arrow") {
                    val v = a - b; val length = v.getDistance().coerceAtLeast(1f); val unit = v / length
                    drawLine(color, b, b + unit * 12f + Offset(-unit.y, unit.x) * 6f, 2f)
                    drawLine(color, b, b + unit * 12f - Offset(-unit.y, unit.x) * 6f, 2f)
                }
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink.toArgb(); textSize = (14f * viewport.scale).coerceIn(10f, 24f) }
        nodes.forEach { node ->
            val pos = viewport.point(node.number("x"), node.number("y"))
            val width = (node.number("width", 180.0) * viewport.scale).toFloat().coerceAtLeast(4f)
            val height = (node.number("height", 100.0) * viewport.scale).toFloat().coerceAtLeast(4f)
            val color = canvasColor(node, fallback)
            if (node.string("type") in setOf("drawing", "line")) {
                val strokes = node["strokes"] as? JsonArray ?: JsonArray(listOf(node["points"] ?: JsonArray(emptyList())))
                strokes.forEach { stroke -> (stroke as? JsonArray)?.zipWithNext()?.forEach { (a, b) ->
                    val av = a as? JsonArray; val bv = b as? JsonArray
                    if (av != null && bv != null && av.size >= 2 && bv.size >= 2) {
                        fun number(value: JsonElement) = (value as? JsonPrimitive)?.doubleOrNull ?: 0.0
                        drawLine(color, viewport.point(node.number("x") + number(av[0]), node.number("y") + number(av[1])),
                            viewport.point(node.number("x") + number(bv[0]), node.number("y") + number(bv[1])), (node.number("strokeWidth", 2.0) * viewport.scale).toFloat().coerceAtLeast(1f))
                    }
                } }
            } else {
                if (node.string("shape") == "ellipse") drawOval(color.copy(alpha = .2f), pos, Size(width, height))
                else drawRoundRect(color.copy(alpha = .15f), pos, Size(width, height), androidx.compose.ui.geometry.CornerRadius(12f))
                drawRoundRect(color, pos, Size(width, height), androidx.compose.ui.geometry.CornerRadius(12f), style = Stroke(1.5f))
                val label = node.string("text").ifBlank { node.string("label") }.ifBlank { node.obj("ref").string("type") + " " + node.obj("ref").string("id") }.ifBlank { node.string("type") }
                label.lines().take((height / (paint.textSize + 3)).toInt().coerceIn(1, 8)).forEachIndexed { index, line ->
                    val chars = (width / (paint.textSize * .7f)).toInt().coerceAtLeast(1)
                    drawContext.canvas.nativeCanvas.drawText(line.take(chars), pos.x + 6, pos.y + paint.textSize * (index + 1) + 3, paint)
                }
            }
        }
    }
}
@Composable
internal fun OwuCanvasPage(owner: OwuCollaboration, initial: JsonObject, viewModel: ChatViewModel, close: () -> Unit) {
    var canvas by remember { mutableStateOf(initial) }
    var refs by remember { mutableStateOf(JsonObject(emptyMap())) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var action by remember { mutableStateOf<String?>(null) }
    val state = rememberWorkspaceState(owner)
    val context = LocalContext.current
    val id = initial.string("id")
    val document = remember(owner, id) { OwuCanvasDocument(context, owner, id) }
    val data by document.data.collectAsState()
    val ready by document.ready.collectAsState()
    val syncError by document.error.collectAsState()
    val connected by owner.socket.connected.collectAsState()
    suspend fun load() { canvas = owner.detail(OwuWorkspaceKind.CANVASES, id); refs = owner.request(owner.route(OwuWorkspaceKind.CANVASES, id, "/refs")).jsonObject }
    LaunchedEffect(Unit) { state.run { load() } }
    LaunchedEffect(document) { owner.socket.documents.collect { event ->
        if (event.string("document_id") == "canvas:$id") try { document.receive(event) } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { document.error.value = failure.message; document.ready.value = false }
    } }
    LaunchedEffect(connected) {
        document.ready.value = false
        if (connected) { try { document.join(); withTimeout(10000) { document.ready.first { it } } }
            catch (cancelled: CancellationException) { if (cancelled is TimeoutCancellationException) document.error.value = "画布未连接，请重试或检查权限" else throw cancelled }
            catch (failure: Exception) { document.error.value = failure.message } }
    }
    LaunchedEffect(owner, id) { owner.socket.collaborationEvents.collectLatest { event ->
        if (event.obj("data").string("type").startsWith("canvas:") && event.obj("data").obj("data").string("id") == id) { delay(250); state.refresh { load() } }
    } }
    DisposableEffect(document) { onDispose { document.close() } }
    CollapsingSettingsLazyScaffold(title = canvas.workspaceTitle(), onBack = close, actions = {
        IconButton(enabled = !state.busy, onClick = { state.run { load(); if (connected) document.join() } }) { Icon(Icons.Rounded.Refresh, "刷新") }
        IconButton(onClick = { action = "canvas" }) { Icon(Icons.Rounded.MoreVert, "画布操作") }
    }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OwuWorkspaceStatus(state)
            syncError?.let { OwuStatusCard(it, true) { state.run { load(); document.join() } } }
            Text(if (!connected) "实时连接已断开" else if (!ready) "正在连接画布" else if (canvas.flag("write_access")) "已连接 · 可编辑" else "已连接 · 只读", style = MaterialTheme.typography.labelLarge)
            OwuCanvasPreview(if (ready) data else canvas.obj("data"), Modifier.fillMaxWidth().height(360.dp)) { selected = it; action = "node" }
            if (canvas.flag("write_access")) OwuWorkspaceChips(listOf("text" to "文字", "drawing" to "绘画", "ref" to "关联内容", "edge" to "连线"), null, ready && !state.busy) { selected = null; action = it }
        } }
        items(canvasNodes(if (ready) data else canvas.obj("data")), key = { it.string("id") }) { node ->
            OwuValueRow(node.string("text").ifBlank { node.string("label") }.ifBlank { node.string("type") }, node.obj("ref").string("id"), true) { selected = node; action = "node" }
        }
        item { if (refs.isNotEmpty()) OwuFormSection("关联内容状态") { refs.forEach { (node, raw) ->
            val item = raw as? JsonObject
            if (item != null) Text(item.workspaceTitle() + " · " + item.string("status")) else Text("$node · 不可用")
        } } }
    }
    val writable = canvas.flag("write_access") && ready
    when (action) {
        "node" -> OwuChoiceSheet(selected!!.string("text").take(50).ifBlank { "画布元素" }, buildList {
            if (writable) { add("edit" to "编辑元素"); add("delete-node" to "删除元素") }
            if (selected!!.obj("ref").string("type") == "chat") add("open-chat" to "打开聊天")
        }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "node") action = null })
        "edit", "text", "ref" -> OwuCanvasNodeEditor(document, selected, action == "ref", { load() }) { action = null }
        "drawing" -> OwuCanvasDrawing(document, { load() }) { action = null }
        "edge" -> OwuCanvasEdgeEditor(document, data, { load() }) { action = null }
        "delete-node" -> OwuMachineAction("删除元素", emptyMap(), submit = { document.edit("nodes", selected!!.string("id"), null, selected!!.obj("_owu_original")); load(); null }, dismiss = { action = null })
        "open-chat" -> LaunchedEffect(selected) { state.run { val local = owner.bridge.openWorkspaceChat(owner.api, selected!!.obj("ref").string("id")); viewModel.selectConversation(local); action = null } }
        "canvas" -> OwuChoiceSheet("画布", buildList { if (canvas.flag("write_access")) { add("rename" to "重命名"); add("access" to "权限"); add("edges" to "管理连线") }; if (canvas.string("user_id") == owner.bridge.account.value?.id || owner.bridge.account.value?.role == "admin") add("delete" to "删除画布") }, emptySet(), onSelect = { action = it }, dismiss = { if (action == "canvas") action = null })
        "rename" -> OwuMachineAction("保存名称", mapOf("title" to canvas.workspaceTitle()), mapOf("title" to "名称"), submit = { owner.update(OwuWorkspaceKind.CANVASES, id, jsonObject("title" to it.getValue("title").j())); load(); null }, dismiss = { action = null })
        "access" -> OwuPermissionsSheet(owner, OwuWorkspaceKind.CANVASES, canvas, canvas.flag("write_access"), { load() }) { action = null }
        "edges" -> OwuChoiceSheet("删除连线", data.obj("edges").map { (id, raw) -> id to (raw as? JsonObject)?.string("label").orEmpty().ifBlank { id } }, emptySet(), onSelect = { edge -> state.run { document.edit("edges", edge, null, data.obj("edges")[edge] as? JsonObject); load(); action = null } }, dismiss = { action = null })
        "delete" -> OwuWorkspaceDelete("画布", state, { owner.delete(OwuWorkspaceKind.CANVASES, id); close() }) { action = null }
    }
}
