package com.newoether.agora.ui.settings

import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.UsageBar
import com.newoether.agora.data.UsageDay
import com.newoether.agora.data.modelAliasDisplayName
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** The Agora cards and plots display server figures; no local ledger is mixed into server usage. */
@Composable
internal fun OwuUsagePage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    var days by rememberSaveable { mutableIntStateOf(30) }
    var metric by rememberSaveable { mutableStateOf(UsageMetric.TOKENS) }
    var reports by remember(account?.id, account?.server) { mutableStateOf<Map<Int, OwuUsageReport>>(emptyMap()) }
    var activity by remember(account?.id, account?.server) { mutableStateOf<Map<LocalDate, UsageDay>?>(null) }
    var currentStreak by remember(account?.id, account?.server) { mutableStateOf<Long?>(null) }
    var busy by remember(account?.id, account?.server) { mutableStateOf(false) }
    var error by remember(account?.id, account?.server) { mutableStateOf<String?>(null) }
    var activityError by remember(account?.id, account?.server) { mutableStateOf<String?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    val compact = remember(locale) { CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT) }
    fun count(value: Long): String = compact.format(value)
    fun percent(value: Double): String = String.format(locale, "%.1f%%", value * 100)
    val today = remember { LocalDate.now() }
    LaunchedEffect(account?.id, account?.server) {
        try {
            val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
            val response = client.json("api/v1/users/usage/daily").jsonObject
            val loaded = owuUsageDays(response["heatmap"])
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            activity = loaded
            currentStreak = (response["current_streak"] as? JsonPrimitive)?.longOrNull
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { activityError = failure.message }
    }
    LaunchedEffect(account?.id, account?.server, days) {
        if (reports.containsKey(days)) return@LaunchedEffect
        busy = true; error = null
        try {
            val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
            val loaded = owuUsageReport(client.json("api/v1/users/usage?days=$days").jsonObject)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            reports = reports + (days to loaded)
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    val longestStreak = remember(activity, today) {
        activity?.let { counts ->
            var longest = 0
            var consecutive = 0
            for (offset in 364 downTo 0) {
                consecutive = if ((counts[today.minusDays(offset.toLong())]?.requests ?: 0L) > 0) consecutive + 1 else 0
                longest = maxOf(longest, consecutive)
            }
            longest
        }
    }
    val report = reports[days]
    val lifetime = report ?: reports.values.firstOrNull()
    CollapsingSettingsScaffold(title = stringResource(R.string.settings_usage), onBack = onBack) {
        SettingsGroupColumn {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (lifetime != null || error == null) {
                StatsCardGrid(title = stringResource(R.string.usage_overview), cards = listOf(
                    StatsCard(Icons.Rounded.DataUsage, stringResource(R.string.owu_lifetime_tokens), lifetime?.let { count(it.total("lifetime_tokens")) }),
                    StatsCard(Icons.Rounded.Forum, stringResource(R.string.owu_total_chats), lifetime?.let { count(it.total("total_chats")) }),
                    StatsCard(Icons.Rounded.LocalFireDepartment, stringResource(R.string.usage_streak), currentStreak?.let {
                        val streak = it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        pluralStringResource(R.plurals.usage_streak_days, streak, streak)
                    }),
                    StatsCard(Icons.Rounded.EmojiEvents, stringResource(R.string.usage_longest_streak), longestStreak?.let {
                        pluralStringResource(R.plurals.usage_streak_days, it, it)
                    }, detail = stringResource(R.string.owu_usage_year_scope)),
                ))
                StatsCardGrid(title = stringResource(R.string.owu_lifetime_tokens), cards = listOf(
                    StatsCard(Icons.Rounded.Upload, stringResource(R.string.usage_input), lifetime?.let { count(it.total("input_tokens")) }),
                    StatsCard(Icons.Rounded.Download, stringResource(R.string.usage_output), lifetime?.let { count(it.total("output_tokens")) }),
                ))
            }
            SettingsGroup(title = stringResource(R.string.usage_activity), items = listOf({
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    PillTabSwitcher(listOf(stringResource(R.string.usage_metric_tokens), stringResource(R.string.owu_usage_messages)),
                        metric.ordinal, { metric = UsageMetric.entries[it] }, tabHeight = 40.dp)
                    Spacer(Modifier.height(12.dp))
                    activityError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    UsageHeatmap(activity.orEmpty(), today, metric, locale, ::count,
                        refreshing = activity == null && activityError == null, messageCounts = true)
                }
            }))
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.owu_usage_period), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    StatsRefreshStatus(busy)
                }
                val periods = listOf(7, 30, 90, 365)
                PillTabSwitcher(listOf(stringResource(R.string.usage_period_week), stringResource(R.string.usage_period_month),
                    stringResource(R.string.usage_period_quarter), stringResource(R.string.owu_usage_year)),
                    periods.indexOf(days), { days = periods[it] }, tabHeight = 40.dp)
                Spacer(Modifier.height(12.dp))
                StatsCardGrid(title = null, cards = listOf(
                    StatsCard(Icons.Rounded.Toll, stringResource(R.string.usage_tokens), report?.let { count(it.days.values.sumOf { day -> day.tokens }) }),
                    StatsCard(Icons.Rounded.ChatBubbleOutline, stringResource(R.string.owu_usage_messages), report?.let { count(it.total("messages")) }),
                    StatsCard(Icons.Rounded.CalendarToday, stringResource(R.string.owu_usage_active_days), report?.let { count(it.total("active_days")) }),
                    StatsCard(Icons.Rounded.AddComment, stringResource(R.string.owu_usage_chats), report?.let { count(it.total("period_chats")) }),
                ))
            }
            SettingsGroup(title = stringResource(R.string.usage_chart_daily), items = listOf({
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    UsageBarChart(if (report == null) emptyList() else (0 until days).map { offset ->
                        val date = today.minusDays((days - 1 - offset).toLong())
                        UsageBar(date, report.days[date]?.tokens ?: 0L)
                    }, today, locale, ::count)
                }
            }))
            ShareGroup(stringResource(R.string.usage_by_model), report?.models,
                { modelAliasDisplayName("$OPEN_WEB_UI_ID:$it", aliases, providers) }, ::count, ::percent, 1f)
            ShareGroup(stringResource(R.string.owu_usage_tools), report?.tools, { it }, ::count, ::percent, 1f,
                countLabel = stringResource(R.string.owu_usage_tool_calls))
        }
    }
}
