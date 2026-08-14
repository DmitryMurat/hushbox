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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.notification.AppCount
import com.hushbox.app.notification.DailyHiddenCount
import com.hushbox.app.notification.DismissedChannel
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val STATS_TABS = listOf(R.string.stats_tab_apps, R.string.stats_tab_dismissed, R.string.stats_tab_hidden)

/**
 * Экран «Статистика по событиям» (Screen.EVENT_STATS): частота уведомлений по приложениям за
 * последние 30 дней (или меньше, если короче горизонт хранения — см. [EventStatsViewModel]) — на
 * основе уже накопленных `notifications`, без сбора новой телеметрии. Три графика разнесены по
 * вкладкам, а не идут одной длинной колонкой — иначе топ-10 приложений и топ-10 каналов вместе
 * не помещаются на экран без скролла.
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
                val pagerState = rememberPagerState(pageCount = { STATS_TABS.size })
                val coroutineScope = rememberCoroutineScope()

                Column(modifier = modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = pagerState.currentPage) {
                        STATS_TABS.forEachIndexed { index, labelRes ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                                text = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        ) {
                            when (page) {
                                0 -> TopAppsChart(currentStats.topApps)
                                1 -> TopDismissedChannelsChart(currentStats.topDismissedChannels)
                                else -> HiddenPerDayChart(currentStats.hiddenPerDay)
                            }
                        }
                    }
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
private fun HiddenPerDayChart(hiddenPerDay: List<DailyHiddenCount>) {
    ChartCard(title = stringResource(R.string.stats_hidden_per_day_title)) {
        if (hiddenPerDay.isEmpty() || hiddenPerDay.all { it.count == 0 }) {
            Text(
                text = stringResource(R.string.stats_hidden_per_day_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val maxCount = hiddenPerDay.maxOf { it.count }.coerceAtLeast(1)
            val dateFormatter = remember { DateTimeFormatter.ofPattern("d.MM") }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth().height(96.dp),
            ) {
                hiddenPerDay.forEach { day ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(day.count.toFloat() / maxCount)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(
                    text = hiddenPerDay.first().date.format(dateFormatter),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = hiddenPerDay.last().date.format(dateFormatter),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun ChartCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.padding(top = 8.dp), content = content)
    }
}
