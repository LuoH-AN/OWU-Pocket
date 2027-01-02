package com.newoether.agora.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun OwuCanvasNodeEditor(document: OwuCanvasDocument, initial: JsonObject?, reference: Boolean, changed: suspend () -> Unit, dismiss: () -> Unit) {
    val original = remember(initial) { initial?.obj("_owu_original") }
    val id = remember { initial?.string("id") ?: java.util.UUID.randomUUID().toString() }
    var text by remember { mutableStateOf(initial?.string("text").orEmpty()) }
    var label by remember { mutableStateOf(initial?.string("label").orEmpty()) }
    var refType by remember { mutableStateOf(initial?.obj("ref")?.string("type")?.takeIf(String::isNotBlank) ?: "note") }
    var refId by remember { mutableStateOf(initial?.obj("ref")?.string("id").orEmpty()) }
    var options by remember { mutableStateOf(false) }
    var fields by remember { mutableStateOf(listOf("x", "y", "width", "height").associateWith { initial?.string(it)?.takeIf(String::isNotBlank) ?: if (it == "width") "180" else if (it == "height") "100" else "0" }) }
    var color by remember { mutableStateOf(initial?.string("color").orEmpty()) }
    val isRef = reference || initial?.string("type") == "ref"
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { scroll.value == 0 }, header = { OwuSheetHeader(if (initial != null) "编辑元素" else "添加元素", dismiss, !busy) }, content = {
        Column(Modifier.verticalScroll(scroll).padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(if (isRef) label else text, { if (isRef) label = it else text = it }, label = { Text(if (isRef) "标题" else "文字") }, minLines = 3, enabled = !busy, modifier = Modifier.fillMaxWidth())
            if (isRef) {
                OwuWorkspaceChips(listOf("note" to "笔记", "chat" to "聊天", "task" to "任务", "user" to "用户"), refType, !busy) { refType = it }
                OutlinedTextField(refId, { refId = it }, label = { Text("关联内容 ID") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
            }
            TextButton(onClick = { options = !options }) { Text("位置与颜色") }
            if (options) OwuFormSection("") {
                fields.forEach { (key, value) -> OutlinedTextField(value, { fields = fields + (key to it) }, singleLine = true, label = { Text(when (key) { "width" -> "宽度"; "height" -> "高度"; else -> key.uppercase() }) }, modifier = Modifier.fillMaxWidth()) }
                OwuWorkspaceChips(listOf("" to "默认", "1" to "红", "2" to "橙", "3" to "黄", "4" to "绿", "5" to "青", "6" to "紫"), color, !busy) { color = it }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { OwuStatusCard(it, true) }
            Button(enabled = !busy && (!isRef || refId.isNotBlank()), onClick = { busy = true; error = null; scope.launch {
                try {
                    val node = JsonObject(original.orEmpty() + buildMap {
                        put("type", (initial?.string("type") ?: if (isRef) "ref" else "text").j()); put("text", text.j()); put("label", label.j())
                        fields.forEach { (key, value) -> val number = requireNotNull(value.toDoubleOrNull()?.takeIf(Double::isFinite)) { "${key.uppercase()} 需要有限数字" }; if (key in setOf("width", "height")) require(number > 0) { "宽高必须大于零" }; put(key, JsonPrimitive(number)) }
                        put("color", color.takeIf(String::isNotBlank)?.j() ?: JsonNull)
                        if (isRef) put("ref", jsonObject("type" to refType.j(), "id" to refId.trim().j()))
                    })
                    document.edit("nodes", id, node, original); changed(); dismiss()
                } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { busy = false }
            } }, modifier = Modifier.fillMaxWidth()) { Text("保存元素") }
        }
    })
}
@Composable
internal fun OwuCanvasDrawing(document: OwuCanvasDocument, changed: suspend () -> Unit, dismiss: () -> Unit) {
    var strokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val color = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val id = remember { java.util.UUID.randomUUID().toString() }
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { true }, header = { OwuSheetHeader("绘画", dismiss, !busy) }, content = {
        Column(Modifier.padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Canvas(Modifier.fillMaxWidth().height(300.dp).pointerInput(busy) { if (!busy) detectDragGestures(
                    onDragStart = { current = listOf(it) }, onDragEnd = { if (current.size > 1) strokes = strokes + listOf(current); current = emptyList() }, onDragCancel = { current = emptyList() }
                ) { change, _ -> change.consume(); current = current + change.position } }) {
                    (strokes + listOf(current)).forEach { stroke -> stroke.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 3f) } }
                }
            }
            TextButton(enabled = !busy, onClick = { strokes = emptyList() }) { Text("清除") }
            error?.let { OwuStatusCard(it, true) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !busy && strokes.isNotEmpty(), onClick = { busy = true; error = null; scope.launch {
                try {
                    val width = strokes.flatten().maxOf { it.x }.coerceAtLeast(10f); val height = strokes.flatten().maxOf { it.y }.coerceAtLeast(10f)
                    document.edit("nodes", id, jsonObject("type" to "drawing".j(), "x" to JsonPrimitive(0), "y" to JsonPrimitive(0), "width" to JsonPrimitive(width), "height" to JsonPrimitive(height), "strokeWidth" to JsonPrimitive(3),
                        "strokes" to JsonArray(strokes.map { JsonArray(it.map { JsonArray(listOf(JsonPrimitive(it.x), JsonPrimitive(it.y))) }) })), null)
                    changed(); dismiss()
                } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { busy = false }
            } }, modifier = Modifier.fillMaxWidth()) { Text("保存绘画") }
        }
    })
}
@Composable
internal fun OwuCanvasEdgeEditor(document: OwuCanvasDocument, data: JsonObject, changed: suspend () -> Unit, dismiss: () -> Unit) {
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var choose by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val nodes = canvasNodes(data)
    val id = remember { java.util.UUID.randomUUID().toString() }
    SmoothBottomSheet(onDismissRequest = { if (!busy) dismiss() }, contentAtTop = { true }, header = { OwuSheetHeader("添加连线", dismiss, !busy) }, content = {
        Column(Modifier.padding(16.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OwuValueRow("起点", nodes.firstOrNull { it.string("id") == from }?.string("text") ?: "选择元素", !busy) { choose = "from" }
            OwuValueRow("终点", nodes.firstOrNull { it.string("id") == to }?.string("text") ?: "选择元素", !busy) { choose = "to" }
            OutlinedTextField(label, { label = it }, label = { Text("说明") }, modifier = Modifier.fillMaxWidth())
            error?.let { OwuStatusCard(it, true) }; if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !busy && from.isNotBlank() && to.isNotBlank() && from != to, onClick = { busy = true; error = null; scope.launch {
                try { document.edit("edges", id, jsonObject("fromNode" to from.j(), "toNode" to to.j(), "label" to label.j(), "toEnd" to "arrow".j()), null); changed(); dismiss() }
                catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { busy = false }
            } }, modifier = Modifier.fillMaxWidth()) { Text("保存连线") }
        }
    })
    choose?.let { field -> OwuChoiceSheet("选择元素", nodes.map { it.string("id") to it.string("text").ifBlank { it.string("type") } }, setOf(if (field == "from") from else to), onSelect = { if (field == "from") from = it else to = it }, dismiss = { choose = null }) }
}
