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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.notification.AppCount
import com.hushbox.app.notification.HourCount
import com.hushbox.app.notification.PriorityCounts
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme

/**
 * Экран «Статистика по событиям» (Screen.EVENT_STATS): частота уведомлений по приложениям, по
 * времени суток и соотношение приоритетов за последние 30 дней — на основе уже накопленных
 * `notifications` (см. [EventStatsViewModel]), без сбора новой телеметрии.
 */
@Composable
fun EventStatsScreen(
    modifier: Modifier = Modifier,
    viewModel: EventStatsViewModel = hiltViewModel(),
) {
    val stats by viewModel.stats.collectAsState()

    ProvideVicoTheme(rememberM3VicoTheme()) {
        if (stats.priorityCounts.total == 0) {
            EmptyState(text = stringResource(R.string.stats_empty), modifier = modifier.fillMaxSize())
        } else {
            Column(
                modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                TopAppsChart(stats.topApps)
                ByHourChart(stats.byHour)
                PriorityRatioChart(stats.priorityCounts)
            }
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
                        modifier = Modifier.width(96.dp),
                    )
                    Box(modifier = Modifier.padding(start = 8.dp).weight(1f).height(16.dp)) {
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
                        modifier = Modifier.padding(start = 8.dp).width(28.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ByHourChart(byHour: List<HourCount>) {
    val modelProducer = remember { CartesianChartModelProducer() }

    LaunchedEffect(byHour) {
        modelProducer.runTransaction {
            columnModel { series(byHour.map { it.count }) }
        }
    }

    ChartCard(title = stringResource(R.string.stats_by_hour_title)) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberColumnCartesianLayer(),
                startAxis = VerticalAxis.rememberStart(),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = CartesianValueFormatter { _, value, _ -> value.toInt().toString() },
                ),
            ),
            modelProducer = modelProducer,
            modifier = Modifier.fillMaxWidth().height(220.dp),
        )
    }
}

@Composable
private fun PriorityRatioChart(counts: PriorityCounts) {
    val total = counts.total.coerceAtLeast(1)
    val segments = listOf(
        Triple(stringResource(R.string.tab_critical), counts.critical, MaterialTheme.colorScheme.error),
        Triple(stringResource(R.string.tab_important), counts.important, MaterialTheme.colorScheme.primary),
        Triple(stringResource(R.string.tab_low), counts.low, MaterialTheme.colorScheme.secondary),
        Triple(stringResource(R.string.tab_system), counts.system, MaterialTheme.colorScheme.tertiary),
    ).filter { it.second > 0 }

    ChartCard(title = stringResource(R.string.stats_priority_ratio_title)) {
        Row(modifier = Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(12.dp))) {
            segments.forEach { (_, count, color) ->
                Box(
                    modifier = Modifier
                        .weight(count.toFloat() / total)
                        .fillMaxSize()
                        .background(color),
                )
            }
        }
        Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            segments.forEach { (label, count, color) ->
                Row {
                    Box(modifier = Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
                    Text(
                        text = "$label: $count",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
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
