package com.newoether.agora.ui.settings

import com.newoether.agora.data.UsageDay
import com.newoether.agora.data.UsageShare
import com.newoether.agora.data.UsagePeriod
import com.newoether.agora.data.UsagePeriodSummary
import com.newoether.agora.data.UsageBar
import java.time.LocalDate
import kotlinx.serialization.json.*

/** Adapt server usage into the original statistics widgets, preserving the meaning of each count. */
internal data class OwuUsageReport(
    val totals: JsonObject,
    val days: Map<LocalDate, UsageDay>,
    val models: List<UsageShare>,
    val tools: List<UsageShare>,
    val firstMessageAt: Long?,
    val modelInputTokens: Long,
    val modelOutputTokens: Long,
) {
    fun total(key: String): Long = (totals[key] as? JsonPrimitive)?.longOrNull ?: 0L
    private val periodTokens: Long get() = days.values.sumOf { it.tokens }
    fun periodInputTokens(period: UsagePeriod): Long? = if (period == UsagePeriod.ALL) total("input_tokens")
        else modelInputTokens.takeIf { models.sumOf { it.tokens } == periodTokens }
    fun periodOutputTokens(period: UsagePeriod): Long? = if (period == UsagePeriod.ALL) total("output_tokens")
        else modelOutputTokens.takeIf { models.sumOf { it.tokens } == periodTokens }
    fun summary(period: UsagePeriod, today: LocalDate, from: LocalDate? = null, until: LocalDate = today, custom: Boolean = false): UsagePeriodSummary {
        val first = from ?: period.days?.let { today.minusDays(it - 1) } ?: days.keys.minOrNull() ?: today
        val bars = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(until) }
            .map { UsageBar(it, days[it]?.tokens ?: 0L) }.toList()
        val missing = (periodTokens - models.sumOf { it.tokens }).coerceAtLeast(0L)
        val shares = models + if (missing > 0) listOf(UsageShare("", missing, 0)) else emptyList()
        val tokenPeriod = if (custom) UsagePeriod.WEEK else period
        return UsagePeriodSummary(periodTokens, periodInputTokens(tokenPeriod) ?: 0L, 0L,
            periodOutputTokens(tokenPeriod) ?: 0L, null, bars, shares)
    }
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
    (value["first_message_at"] as? JsonPrimitive)?.longOrNull,
    (value["top_models"] as? JsonArray).orEmpty().sumOf { ((it as? JsonObject)?.get("input_tokens") as? JsonPrimitive)?.longOrNull ?: 0L },
    (value["top_models"] as? JsonArray).orEmpty().sumOf { ((it as? JsonObject)?.get("output_tokens") as? JsonPrimitive)?.longOrNull ?: 0L },
)
