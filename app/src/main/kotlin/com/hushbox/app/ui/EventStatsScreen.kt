package com.hushbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.SwipeLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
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

private data class StatsTab(val labelRes: Int, val icon: ImageVector)

private val STATS_TABS = listOf(
    StatsTab(R.string.stats_tab_apps, Icons.Filled.Apps),
    StatsTab(R.string.stats_tab_dismissed, Icons.Filled.SwipeLeft),
    StatsTab(R.string.stats_tab_hidden, Icons.Filled.BarChart),
)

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
            val pagerState = rememberPagerState(pageCount = { STATS_TABS.size })
            val coroutineScope = rememberCoroutineScope()

            // Обычный Column, а не вложенный Scaffold — ScreenScaffold-обёртка вокруг экрана
            // уже применяет системные отступы; второй Scaffold внутри применил бы их ещё раз
            // (лишний зазор над заголовком и под подписями вкладок).
            Column(modifier = modifier.fillMaxSize()) {
                HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    ) {
                        when (page) {
                            0 -> TopAppsChart(currentStats.topApps, currentStats.windowDays)
                            1 -> TopDismissedChannelsChart(currentStats.topDismissedChannels)
                            else -> HiddenPerDayChart(currentStats.hiddenPerDay)
                        }
                    }
                }
                // windowInsets = 0 — ScreenScaffold-обёртка вокруг экрана уже зарезервировала
                // нижний системный отступ в paddingValues; иначе NavigationBar добавил бы его
                // ещё раз своим собственным WindowInsets (пустая полоса под подписями).
                NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
                    STATS_TABS.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = pagerState.currentPage == index,
                            onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopAppsChart(topApps: List<AppCount>, windowDays: Int) {
    ChartCard(title = stringResource(R.string.stats_top_apps_title)) {
        if (topApps.isEmpty()) {
            Text(
                text = stringResource(R.string.stats_empty, windowDays),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val maxCount = topApps.maxOf { it.count }.coerceAtLeast(1)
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hiddenPerDay.forEach { day -> DailyHiddenRow(day, maxCount, dateFormatter) }
            }
        }
    }
}

@Composable
private fun DailyHiddenRow(day: DailyHiddenCount, maxCount: Int, dateFormatter: DateTimeFormatter) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = day.date.format(dateFormatter),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            modifier = Modifier.width(64.dp),
        )
        Box(modifier = Modifier.padding(start = 12.dp).weight(1f).height(16.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(day.count.toFloat() / maxCount)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Text(
            text = day.count.toString(),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 12.dp).width(28.dp),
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
