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
import com.hushbox.app.notification.AppCount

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

    if (stats.topApps.isEmpty()) {
        EmptyState(text = stringResource(R.string.stats_empty, stats.windowDays), modifier = modifier.fillMaxSize())
    } else {
        Column(
            modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            TopAppsChart(stats.topApps)
        }
    }
}

@Composable
private fun TopAppsChart(topApps: List<AppCount>) {
    val maxCount = topApps.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1

    ChartCard(title = stringResource(R.string.stats_top_apps_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
private fun ChartCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.padding(top = 8.dp), content = content)
    }
}
