package com.hushbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.notification.AppCount
import com.hushbox.app.notification.DismissedChannel
import kotlin.math.roundToInt

/**
 * Экран «Статистика по событиям» (Screen.EVENT_STATS): частота уведомлений по приложениям за
 * последние 30 дней (или меньше, если короче горизонт хранения — см. [EventStatsViewModel]) — на
 * основе уже накопленных `notifications`, без сбора новой телеметрии.
 */
@Composable
fun EventStatsScreen(
    modifier: Modifier = Modifier,
    viewModel: EventStatsViewModel = hiltViewModel(),
) {
    val stats by viewModel.stats.collectAsState()

    when (val state = stats) {
        LoadState.Loading -> Box(modifier = modifier.fillMaxSize())
        is LoadState.Loaded -> {
            val currentStats = state.value
            if (currentStats.topApps.isEmpty()) {
                EmptyState(text = stringResource(R.string.stats_empty, currentStats.windowDays), modifier = modifier.fillMaxSize())
            } else {
                Column(
                    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    TopAppsChart(currentStats.topApps)
                    TopDismissedChannelsChart(currentStats.topDismissedChannels)
                }
            }
        }
    }
}

@Composable
private fun TopAppsChart(topApps: List<AppCount>) {
    val maxCount = topApps.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1

    ChartCard(title = stringResource(R.string.stats_top_apps_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            topApps.forEach { appCount ->
                val label = rememberAppIcon(appCount.packageName).label
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(125.dp),
                    )
                    Box(modifier = Modifier.padding(start = 12.dp).weight(1f).height(16.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(appCount.count.toFloat() / maxCount)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    Text(
                        text = appCount.count.toString(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 12.dp).width(28.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopDismissedChannelsChart(channels: List<DismissedChannel>) {
    ChartCard(title = stringResource(R.string.stats_top_dismissed_channels_title)) {
        if (channels.isEmpty()) {
            Text(
                text = stringResource(R.string.stats_top_dismissed_channels_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                channels.forEach { channel -> DismissedChannelRow(channel) }
            }
        }
    }
}

@Composable
private fun DismissedChannelRow(channel: DismissedChannel) {
    val appLabel = rememberAppIcon(channel.packageName).label
    val channelLabel = if (channel.channelId == AppAffinityEntity.UNKNOWN_CHANNEL_ID) {
        stringResource(R.string.stats_unknown_channel)
    } else {
        channel.channelId
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$appLabel · $channelLabel",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${(channel.dismissRate * 100).roundToInt()}%",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 12.dp).width(40.dp),
        )
    }
}

@Composable
private fun ChartCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.padding(top = 8.dp), content = content)
    }
}
