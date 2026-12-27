package io.github.luohan.owu.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.luohan.owu.data.*
import kotlinx.serialization.json.*

/** Native choices use OWU's answer schema, including the machine-agent question variant. */
@Composable
fun OwuQuestionDialog(payload: JsonObject, dismiss: () -> Unit, submit: (JsonObject) -> Unit) {
    val questions = remember(payload) { payload.array("questions").mapNotNull { it as? JsonObject } }
    var answers by remember(payload) { mutableStateOf(emptyMap<String, JsonElement>()) }
    val ready = questions.isNotEmpty() && questions.indices.all { index ->
        val key = questions[index].string("id").ifBlank { questions[index].string("header").ifBlank { "question_${index + 1}" } }
        answers[key]?.let { it is JsonObject && (it.string("label").isNotBlank() || it.string("text").isNotBlank()) } == true
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("OWU 需要你的回答") }, text = {
        LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            questions.forEachIndexed { index, question -> item {
                val key = question.string("id").ifBlank { question.string("header").ifBlank { "question_${index + 1}" } }
                Text(question.string("question").ifBlank { question.string("title") }, style = MaterialTheme.typography.titleSmall)
                question.array("options").forEach { option ->
                    val label = if (option is JsonObject) option.string("label") else contentText(option)
                    val description = (option as? JsonObject)?.string("description").orEmpty()
                    Row {
                        RadioButton(selected = (answers[key] as? JsonObject)?.string("label") == label, onClick = {
                            answers = answers + (key to jsonObject("type" to "option".j(), "label" to label.j()))
                        })
                        TextButton(onClick = { answers = answers + (key to jsonObject("type" to "option".j(), "label" to label.j())) }) {
                            Column { Text(label); if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                if (question["allow_other"] != JsonPrimitive(false) && payload["allow_other"] != JsonPrimitive(false) || question.array("options").isEmpty()) {
                    OutlinedTextField(value = (answers[key] as? JsonObject)?.string("text").orEmpty(), onValueChange = {
                        answers = answers + (key to jsonObject("type" to "other".j(), "text" to it.j()))
                    }, label = { Text("填写回答") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                }
            } }
            if (questions.isEmpty()) item { Text("这条请求暂时无法显示，请在 OWU 网页端回答。") }
        }
    }, confirmButton = { TextButton(onClick = { submit(JsonObject(answers)) }, enabled = ready) { Text("提交回答") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
