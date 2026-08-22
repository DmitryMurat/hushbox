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
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.notification.AppRuleEffectiveness
import com.hushbox.app.notification.AppUsefulness
import com.hushbox.app.notification.DailyHiddenCount
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private data class StatsTab(val labelRes: Int, val icon: ImageVector)

private val STATS_TABS = listOf(
    StatsTab(R.string.stats_tab_usefulness, Icons.Filled.Star),
    StatsTab(R.string.stats_tab_rules, Icons.Filled.Rule),
    StatsTab(R.string.stats_tab_hidden, Icons.Filled.BarChart),
)

/** Сколько приложений показывать в каждом из двух списков лидеров вкладки «Рейтинг». */
private const val USEFULNESS_LEADERBOARD_SIZE = 10

/**
 * Экран «Статистика по событиям» (Screen.STATISTICS) — на основе уже накопленных `notifications`
 * и `app_affinity`, без сбора новой телеметрии (см. [StatisticsViewModel]). Разнесено по вкладкам,
 * а не идёт одной длинной колонкой — иначе рейтинг приложений и график по дням вместе не
 * помещаются на экран без скролла.
 */
@Composable
fun StatisticsScreen(
    modifier: Modifier = Modifier,
    viewModel: StatisticsViewModel = hiltViewModel(),
) {
    val stats by viewModel.stats.collectAsState()
    val ruleEffectiveness by viewModel.ruleEffectiveness.collectAsState()
    val ruleEffectivenessPeriod by viewModel.currentRuleEffectivenessPeriod.collectAsState()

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
                            0 -> AppUsefulnessChart(currentStats.appUsefulness)
                            1 -> RuleEffectivenessChart(
                                ruleEffectiveness = ruleEffectiveness,
                                selectedPeriod = ruleEffectivenessPeriod,
                                onPeriodSelected = viewModel::setRuleEffectivenessPeriod,
                            )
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
private fun HiddenPerDayChart(hiddenPerDay: List<DailyHiddenCount>) {
    ChartCard(title = stringResource(R.string.stats_hidden_per_day_title)) {
        if (hiddenPerDay.isEmpty() || hiddenPerDay.all { it.count == 0 }) {
            Text(
                text = stringResource(R.string.stats_chart_empty),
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

// Светлый/тёмный оттенок на каждый список — не единая красно-зелёная шкала на весь диапазон
// 0..100, а два самостоятельных градиента: чем длиннее полоска (то есть чем "полезнее"/"шумнее"
// именно в своём списке), тем темнее оттенок. Так каждый список визуально консистентен сам по
// себе, а не подмешивает чужой цвет на своей половине шкалы. Светлый конец каждого градиента —
// это цвет темы (primary/secondary), осветлённый смешиванием с белым наполовину.
private fun lightenColor(color: Color, factor: Float = 0.5f): Color =
    androidx.compose.ui.graphics.lerp(color, Color.White, factor)

private fun leaderboardBarColor(displayScore: Int, light: Color, dark: Color): Color {
    val fraction = (displayScore / 100f).coerceIn(0f, 1f)
    return androidx.compose.ui.graphics.lerp(light, dark, fraction)
}

@Composable
private fun AppUsefulnessChart(appUsefulness: List<AppUsefulness>) {
    if (appUsefulness.isEmpty()) {
        ChartCard(title = stringResource(R.string.stats_usefulness_useful_title)) {
            Text(
                text = stringResource(R.string.stats_chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val topUseful = appUsefulness.take(USEFULNESS_LEADERBOARD_SIZE)
    // Список шумных сортирован по возрастанию исходного score (самые шумные — в начале), но
    // показывается инвертированной оценкой (100 - score): сейчас у самого шумного приложения
    // score близок к 0, а на этом экране пользователь должен видеть высокую "оценку шумности".
    val topNoisy = appUsefulness.takeLast(USEFULNESS_LEADERBOARD_SIZE).reversed()
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        ChartCard(title = stringResource(R.string.stats_usefulness_useful_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                topUseful.forEach { AppUsefulnessRow(it, displayScore = it.score, light = lightenColor(primary), dark = primary) }
            }
        }
        // Одно и то же приложение не может попасть в оба списка сразу — обе выборки берутся из
        // одного отсортированного списка с разных концов, пересечение возможно только если во
        // всём рейтинге меньше 2*USEFULNESS_LEADERBOARD_SIZE приложений (тогда списки просто короче).
        ChartCard(title = stringResource(R.string.stats_usefulness_noisy_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                topNoisy.forEach { AppUsefulnessRow(it, displayScore = 100 - it.score, light = lightenColor(secondary), dark = secondary) }
            }
        }
    }
}

@Composable
private fun AppUsefulnessRow(usefulness: AppUsefulness, displayScore: Int, light: Color, dark: Color) {
    val label = rememberAppIcon(usefulness.packageName).label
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
                    .fillMaxWidth((displayScore / 100f).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(leaderboardBarColor(displayScore, light, dark)),
            )
        }
        Text(
            text = displayScore.toString(),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 12.dp).width(28.dp),
        )
    }
}

@Composable
private fun RuleEffectivenessChart(
    ruleEffectiveness: LoadState<List<AppRuleEffectiveness>>,
    selectedPeriod: RuleEffectivenessPeriod,
    onPeriodSelected: (RuleEffectivenessPeriod) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when (ruleEffectiveness) {
            LoadState.Loading -> Unit
            is LoadState.Loaded -> {
                val rules = ruleEffectiveness.value
                val totalTimeSavedMs = rules.sumOf { it.estimatedTimeSavedMs }
                Text(
                    text = stringResource(R.string.rule_effectiveness_summary, formatSavedTime(totalTimeSavedMs)),
                    style = MaterialTheme.typography.titleMedium,
                )
                RuleEffectivenessPeriodSelector(selectedPeriod, onPeriodSelected)
                if (rules.isEmpty()) {
                    Text(
                        text = stringResource(R.string.rule_effectiveness_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val maxTriggerCount = rules.maxOf { it.triggerCount }.coerceAtLeast(1)
                    // Финальная сортировка по отображаемому имени приложения (а не по имени
                    // пакета, как в aggregateRuleEffectiveness) — лейблы резолвятся через
                    // PackageManager только здесь, в UI-слое (см. AppIconCache). Резолвятся
                    // асинхронно в resolvedLabels (не remember(rules) с однократным peek) — иначе
                    // список не пересортировался бы после первой же подгрузки лейбла.
                    val context = LocalContext.current
                    val resolvedLabels = remember { mutableStateMapOf<String, String>() }
                    LaunchedEffect(rules) {
                        rules.map { it.packageName }.distinct().forEach { packageName ->
                            if (packageName !in resolvedLabels) {
                                resolvedLabels[packageName] = AppIconCache.label(context, packageName)
                            }
                        }
                    }
                    val sortedRules = rules.sortedWith(
                        compareByDescending<AppRuleEffectiveness> { it.triggerCount }
                            .thenBy { (resolvedLabels[it.packageName] ?: it.packageName).lowercase() },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        sortedRules.forEach { RuleEffectivenessRow(it, maxTriggerCount) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleEffectivenessPeriodSelector(selected: RuleEffectivenessPeriod, onSelected: (RuleEffectivenessPeriod) -> Unit) {
    val options = listOf(
        RuleEffectivenessPeriod.DAY to R.string.rule_effectiveness_period_day,
        RuleEffectivenessPeriod.WEEK to R.string.rule_effectiveness_period_week,
        RuleEffectivenessPeriod.MONTH to R.string.rule_effectiveness_period_month,
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (period, labelRes) ->
            SegmentedButton(
                selected = selected == period,
                onClick = { onSelected(period) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
            ) {
                Text(stringResource(labelRes))
            }
        }
    }
}

@Composable
private fun RuleEffectivenessRow(effectiveness: AppRuleEffectiveness, maxTriggerCount: Int) {
    val label = rememberAppIcon(effectiveness.packageName).label
    val kindLabel = stringResource(
        if (effectiveness.kind == RuleKind.WHITELIST) {
            R.string.rule_effectiveness_kind_whitelist
        } else {
            R.string.rule_effectiveness_kind_blacklist
        },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.width(125.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text = kindLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(modifier = Modifier.padding(start = 12.dp).weight(1f).height(16.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((effectiveness.triggerCount.toFloat() / maxTriggerCount).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Text(
            text = pluralStringResource(R.plurals.rule_effectiveness_trigger_count, effectiveness.triggerCount, effectiveness.triggerCount),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp).width(84.dp),
        )
    }
}

/** Форматирует [millis] в одну наибольшую значимую единицу (секунды/минуты/часы) — сумма
 *  экономии за период редко требует большей точности, чем одно число с одной единицей. */
@Composable
private fun formatSavedTime(millis: Long): String {
    val totalSeconds = millis / 1000
    return when {
        totalSeconds < 60 -> pluralStringResource(R.plurals.rule_effectiveness_seconds, totalSeconds.toInt(), totalSeconds.toInt())
        totalSeconds < 3600 -> {
            val minutes = (totalSeconds / 60).toInt()
            pluralStringResource(R.plurals.rule_effectiveness_minutes, minutes, minutes)
        }
        else -> {
            val hours = (totalSeconds / 3600).toInt()
            pluralStringResource(R.plurals.rule_effectiveness_hours, hours, hours)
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
