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
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** OpenWebUI supplies data to the unchanged Agora Usage layout. */
@Composable
internal fun OwuUsagePage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    var period by rememberSaveable { mutableStateOf(UsagePeriod.WEEK) }
    var metric by rememberSaveable { mutableStateOf(UsageMetric.TOKENS) }
    var reports by remember(account?.id, account?.server) { mutableStateOf<Map<UsagePeriod, OwuUsageReport>>(emptyMap()) }
    var activity by remember(account?.id, account?.server) { mutableStateOf<Map<LocalDate, UsageDay>?>(null) }
    var currentStreak by remember(account?.id, account?.server) { mutableIntStateOf(0) }
    var busy by remember(account?.id, account?.server) { mutableStateOf(false) }
    var error by remember(account?.id, account?.server) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val locale = LocalConfiguration.current.locales[0]
    val compact = remember(locale) { CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT) }
    fun count(value: Long): String = compact.format(value)
    fun percent(value: Double): String = String.format(locale, "%.1f%%", value * 100)
    val today = remember { LocalDate.now() }
    LaunchedEffect(account?.id, account?.server, period, attempt) {
        if (reports.containsKey(period) && activity != null && attempt == 0) return@LaunchedEffect
        busy = true; error = null
        try {
            val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
            if (activity == null) {
                val response = client.json("api/v1/users/usage/daily").jsonObject
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                activity = owuUsageDays(response["heatmap"])
                currentStreak = (response["current_streak"] as? JsonPrimitive)?.intOrNull ?: 0
            }
            if (!reports.containsKey(period) || attempt > 0) {
                val range = period.days?.let { "days=$it" } ?: run {
                    val first = reports.values.firstOrNull()?.firstMessageAt
                        ?: (client.json("api/v1/users/usage?days=30").jsonObject["first_message_at"] as? JsonPrimitive)?.longOrNull
                    first?.let { "start_date=$it" } ?: "days=732"
                }
                val loaded = owuUsageReport(client.json("api/v1/users/usage?$range").jsonObject)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                reports = reports + (period to loaded)
            }
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    val report = reports[period]
    val lifetime = report ?: reports.values.firstOrNull()
    val longestStreak = remember(activity) {
        var longest = 0
        var consecutive = 0
        activity.orEmpty().toSortedMap().forEach { (_, day) ->
            consecutive = if (day.requests > 0) consecutive + 1 else 0
            longest = maxOf(longest, consecutive)
        }
        longest
    }
    val overview = lifetime?.let { UsageOverview(activity.orEmpty(), it.total("lifetime_tokens"),
        it.total("total_chats"), currentStreak, longestStreak) }
    fun summary(selected: UsagePeriod) = reports[selected]?.summary(selected, today)
    val otherLabel = stringResource(R.string.usage_other)
    val unavailable = if (error == null && report == null) null else "—"
    SettingsUsageContent(overview, summary(period), period, metric, today, locale, ::count, ::percent,
        onMetricSelect = { metric = UsageMetric.entries[it] },
        onPeriodSelect = { period = UsagePeriod.entries[it] },
        summaryForPeriod = ::summary,
        modelLabel = { if (it.isEmpty()) otherLabel else modelAliasDisplayName("$OPEN_WEB_UI_ID:$it", aliases, providers) },
        onBack = onBack, stale = busy && report != null, countingVisible = busy,
        countMetricLabel = stringResource(R.string.owu_usage_messages),
        overviewCountLabel = stringResource(R.string.owu_total_chats), messageCounts = true,
        streakDetail = stringResource(R.string.owu_usage_year_scope),
        tokenCards = listOf(
            StatsCard(Icons.Rounded.Upload, stringResource(R.string.usage_input),
                report?.periodInputTokens(period)?.let(::count) ?: unavailable),
            StatsCard(Icons.Rounded.Download, stringResource(R.string.usage_output),
                report?.periodOutputTokens(period)?.let(::count) ?: unavailable),
        ), tools = report?.tools, error = error, onRetry = { attempt++ })
}
