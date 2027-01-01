package com.newoether.agora.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

@Composable
internal fun OwuUsagePage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    var data by remember(account?.id, account?.server) { mutableStateOf<JsonObject?>(null) }
    var error by remember(account?.id, account?.server) { mutableStateOf<String?>(null) }
    LaunchedEffect(account?.id, account?.server) {
        try {
            val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
            val loaded = client.json("api/v1/users/usage?days=30").jsonObject
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            data = loaded
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    CollapsingSettingsScaffold(title = stringResource(R.string.settings_usage), onBack = onBack) {
        SettingsGroupColumn {
            if (data == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            data?.let { value ->
                SettingsGroup(title = "OpenWebUI", items = listOf(
                    "lifetime_tokens" to R.string.usage_total_tokens,
                    "input_tokens" to R.string.usage_input,
                    "output_tokens" to R.string.usage_output,
                    "total_chats" to R.string.owu_total_chats,
                    "messages" to R.string.owu_period_messages,
                    "active_days" to R.string.owu_active_days,
                    "current_streak" to R.string.usage_streak,
                    "longest_streak" to R.string.usage_longest_streak,
                ).map { (key, label) -> {
                    SettingsItem(headlineContent = { Text(stringResource(label)) },
                        supportingContent = { Text((value.obj("totals")[key] as? JsonPrimitive)?.content ?: "—") },
                        leadingContent = { Icon(Icons.Rounded.BarChart, null) })
                } })
            }
        }
    }
}
