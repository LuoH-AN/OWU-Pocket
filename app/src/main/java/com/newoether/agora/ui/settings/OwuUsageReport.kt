package com.newoether.agora.ui.settings

import com.newoether.agora.data.UsageDay
import com.newoether.agora.data.UsageShare
import java.time.LocalDate
import kotlinx.serialization.json.*

/** Adapt server usage into the original statistics widgets, preserving the meaning of each count. */
internal data class OwuUsageReport(
    val totals: JsonObject,
    val days: Map<LocalDate, UsageDay>,
    val models: List<UsageShare>,
    val tools: List<UsageShare>,
) {
    fun total(key: String): Long = (totals[key] as? JsonPrimitive)?.longOrNull ?: 0L
}

internal fun owuUsageDays(value: JsonElement?): Map<LocalDate, UsageDay> {
    val rows = value as? JsonArray ?: error("OpenWebUI 未返回每日用量")
    return rows.associate { row ->
        val item = row.jsonObject
        LocalDate.parse(item["date"]!!.jsonPrimitive.content) to UsageDay(
            (item["tokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
            (item["messages"] as? JsonPrimitive)?.longOrNull ?: 0L,
        )
    }
}

internal fun owuUsageReport(value: JsonObject): OwuUsageReport = OwuUsageReport(
    value["totals"] as? JsonObject ?: error("OpenWebUI 未返回用量概览"),
    owuUsageDays(value["heatmap"]),
    (value["top_models"] as? JsonArray).orEmpty().map { row ->
        val item = row.jsonObject
        UsageShare(item["model_id"]!!.jsonPrimitive.content,
            (item["total_tokens"] as? JsonPrimitive)?.longOrNull ?: 0L,
            (item["messages"] as? JsonPrimitive)?.longOrNull ?: 0L)
    },
    (value["top_tools"] as? JsonArray).orEmpty().map { row ->
        val item = row.jsonObject
        UsageShare(item["name"]!!.jsonPrimitive.content, 0L,
            (item["count"] as? JsonPrimitive)?.longOrNull ?: 0L)
    },
)
