package com.newoether.agora.ui.settings

import android.icu.text.CompactDecimalFormat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.data.*
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** OpenWebUI supplies the original Agora statistics widgets, including custom calendar dates. */
@Composable
internal fun OwuUsagePage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    var period by rememberSaveable { mutableStateOf(UsagePeriod.WEEK) }
    var metric by rememberSaveable { mutableStateOf(UsageMetric.TOKENS) }
    var from by rememberSaveable(account?.id, account?.server) { mutableStateOf<String?>(null) }
    var until by rememberSaveable(account?.id, account?.server) { mutableStateOf<String?>(null) }
    var raw by remember(account?.id, account?.server, period, from, until) { mutableStateOf<JsonObject?>(null) }
    var activity by remember(account?.id, account?.server) { mutableStateOf<Map<LocalDate, UsageDay>?>(null) }
    var currentStreak by remember(account?.id, account?.server) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(account?.id, account?.server) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var detail by remember(account?.id, account?.server, period, from, until) { mutableStateOf<Pair<String, Boolean>?>(null) }
    val zone = remember(account?.timezone) { runCatching { ZoneId.of(account?.timezone ?: "UTC") }.getOrDefault(ZoneId.of("UTC")) }
    val today = LocalDate.now(zone)
    val custom = from != null && until != null
    val start = from?.let(LocalDate::parse) ?: period.days?.let { today.minusDays(it - 1) }
        ?: raw?.get("first_message_at")?.jsonPrimitive?.longOrNull?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() } ?: today.minusDays(731)
    val end = until?.let(LocalDate::parse) ?: today
    LaunchedEffect(account?.id, account?.server, period, from, until, attempt) {
        busy = true; error = null
        try {
            val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
            if (activity == null || attempt > 0) {
                val response = client.json("api/v1/users/usage/daily").jsonObject
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                activity = owuUsageDays(response["heatmap"])
                currentStreak = response["current_streak"]?.jsonPrimitive?.intOrNull ?: 0
            }
            val first = if (!custom && period == UsagePeriod.ALL)
                client.json("api/v1/users/usage?days=30").jsonObject["first_message_at"]?.jsonPrimitive?.longOrNull else null
            val startEpoch = first ?: start.atStartOfDay(zone).toEpochSecond()
            val endEpoch = end.plusDays(1).atStartOfDay(zone).toEpochSecond() - 1
            val response = client.json("api/v1/users/usage?start_date=$startEpoch&end_date=$endEpoch").jsonObject
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            raw = response
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    val report = raw?.let(::owuUsageReport)
    val locale = LocalConfiguration.current.locales[0]
    val compact = remember(locale) { CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT) }
    fun count(value: Long): String = compact.format(value)
    fun percent(value: Double): String = String.format(locale, "%.1f%%", value * 100)
    val longest = remember(activity) {
        var streak = 0
        var longest = 0
        var previous: LocalDate? = null
        activity.orEmpty().toSortedMap().forEach { (day, usage) ->
            streak = if (usage.requests > 0) if (previous?.plusDays(1) == day) streak + 1 else 1 else 0
            previous = day
            longest = maxOf(longest, streak)
        }
        longest
    }
    val overview = report?.let { UsageOverview(activity.orEmpty(), it.total("lifetime_tokens"), it.total("total_chats"),
        currentStreak, longest) }
    fun summary(selected: UsagePeriod) = report?.takeIf { selected == period }?.summary(period, today, start, end, custom)
    val otherLabel = stringResource(R.string.usage_other)
    val unavailable = if (error == null && report == null) null else "—"
    SettingsUsageContent(overview, summary(period), period, metric, today, locale, ::count, ::percent,
        onMetricSelect = { metric = UsageMetric.entries[it] },
        onPeriodSelect = { period = UsagePeriod.entries[it]; from = null; until = null },
        summaryForPeriod = ::summary,
        modelLabel = { if (it.isEmpty()) otherLabel else modelAliasDisplayName("$OPEN_WEB_UI_ID:$it", aliases, providers) },
        onBack = onBack, stale = busy && report != null, countingVisible = busy,
        countMetricLabel = stringResource(R.string.owu_usage_messages), overviewCountLabel = stringResource(R.string.owu_total_chats), messageCounts = true,
        streakDetail = stringResource(R.string.owu_usage_year_scope),
        tokenCards = listOf(
            StatsCard(Icons.Rounded.Upload, stringResource(R.string.usage_input), report?.periodInputTokens(if (custom) UsagePeriod.WEEK else period)?.let(::count) ?: unavailable),
            StatsCard(Icons.Rounded.Download, stringResource(R.string.usage_output), report?.periodOutputTokens(if (custom) UsagePeriod.WEEK else period)?.let(::count) ?: unavailable)),
        tools = report?.tools, error = error, onRetry = { attempt++ },
        customPeriodLabel = stringResource(if (custom) R.string.owu_usage_custom_range else R.string.owu_usage_range, start.toString(), end.toString(), zone.id),
        periodControls = { OwuUsageControls(viewModel, start, end, custom, busy, raw,
            onStart = { selected -> from = selected.toString(); until = maxOf(end, selected).toString() },
            onEnd = { selected -> until = selected.toString(); from = minOf(start, selected).toString() },
            onReset = { from = null; until = null }, onError = { error = it }) },
        onModelDetails = { detail = it to false }, onToolDetails = { detail = it to true })
    detail?.let { (key, tool) -> raw?.let { OwuUsageDetailsSheet(viewModel, key, tool, it) { detail = null } } }
}
