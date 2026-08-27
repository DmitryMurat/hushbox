package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.AppRuleEffectiveness
import com.hushbox.app.notification.AppCount
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.STATISTICS_TOP_APPS_LIMIT
import com.hushbox.app.notification.Statistics
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.notification.aggregateRuleEffectiveness
import com.hushbox.app.notification.aggregateStatisticsFromAggregates
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject

private const val STATS_WINDOW_DAYS = 30
private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Период дашборда «Эффективность правил» — переключатель на UI (см. [StatisticsScreen]). [days] —
 *  число календарных суток, включая сегодняшний, а не скользящее окно в часах: «День» — это весь
 *  сегодняшний день с полуночи, а не последние 24 часа. */
enum class RuleEffectivenessPeriod(val days: Int) { DAY(1), WEEK(7), MONTH(30) }

/** Начало периода [period] — полночь [days]-1 суток назад по локальной таймзоне устройства
 *  («День» = только сегодняшние сутки, «7 дней» = сегодня + 6 предыдущих полных суток). */
private fun periodStartMillis(period: RuleEffectivenessPeriod): Long =
    LocalDate.now(ZoneId.systemDefault())
        .minusDays((period.days - 1).toLong())
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

/**
 * Экран «Статистика по событиям» (Screen.STATISTICS) — частота уведомлений по приложениям за
 * последние 30 дней, но не больше горизонта хранения из [RetentionStore]. Агрегаты считаются
 * SQL COUNT/GROUP BY (как [aggregateRuleEffectiveness]), без загрузки тысяч сущностей в память.
 */
@HiltViewModel
class StatisticsViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val eventRepository: NotificationEventRepository,
    private val retentionStore: RetentionStore,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val appBlacklistRuleRepository: AppBlacklistRuleRepository,
    private val dateChangeSignal: DateChangeSignal,
) : ViewModel() {

    val stats: StateFlow<LoadState<Statistics>> = combine(
        retentionStore.retentionDays,
        classifierDataRepository.observeAffinities(),
        eventRepository.observeAvgTimeToClickByPackage(),
    ) { retentionDays, affinities, avgTimeToClickRows ->
        StatsInputs(
            retentionDays,
            affinities,
            avgTimeToClickRows.associate { it.packageName to it.avgTimeToClickMs.toLong() },
        )
    }
        .flatMapLatest { inputs ->
            val windowDays = minOf(STATS_WINDOW_DAYS, inputs.retentionDays)
            val windowMs = windowDays * DAY_MS
            combine(
                repository.observeTopPackageCounts(windowMs, STATISTICS_TOP_APPS_LIMIT),
                repository.observeHiddenLowCountsByDay(windowMs),
                repository.observeEarliestPostedAt(windowMs),
                repository.observePackageCriticalShares(windowMs),
            ) { topPackages, hiddenDays, earliestPostedAt, criticalShares ->
                val zoneId = ZoneId.systemDefault()
                val hiddenByDay = hiddenDays.associate { LocalDate.parse(it.day) to it.count }
                val earliestItemDay = earliestPostedAt?.let {
                    Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()
                }
                val criticalShareByPackage = criticalShares.associate { row ->
                    row.packageName to if (row.totalCount == 0) {
                        0.0
                    } else {
                        row.importantCount.toDouble() / row.totalCount
                    }
                }
                aggregateStatisticsFromAggregates(
                    topApps = topPackages.map { AppCount(it.packageName, it.count) },
                    windowDays = windowDays,
                    affinities = inputs.affinities,
                    avgTimeToClickByPackage = inputs.avgTimeToClickByPackage,
                    hiddenByDay = hiddenByDay,
                    earliestItemDay = earliestItemDay,
                    criticalShareByPackage = criticalShareByPackage,
                    now = System.currentTimeMillis(),
                    zoneId = zoneId,
                )
            }
        }
        .stateInLoadable(viewModelScope)

    private data class StatsInputs(
        val retentionDays: Int,
        val affinities: List<AppAffinityEntity>,
        val avgTimeToClickByPackage: Map<String, Long>,
    )

    private val ruleEffectivenessPeriod = MutableStateFlow(RuleEffectivenessPeriod.DAY)

    val currentRuleEffectivenessPeriod: StateFlow<RuleEffectivenessPeriod> = ruleEffectivenessPeriod

    fun setRuleEffectivenessPeriod(period: RuleEffectivenessPeriod) {
        ruleEffectivenessPeriod.value = period
    }

    val ruleEffectiveness: StateFlow<LoadState<List<AppRuleEffectiveness>>> = combine(
        appWhitelistRuleRepository.observeRules(),
        appBlacklistRuleRepository.observeRules(),
        ruleEffectivenessPeriod,
        dateChangeSignal.events.onStart { emit(Unit) },
    ) { whitelistRules, blacklistRules, period, _ -> RuleInputs(whitelistRules + blacklistRules, period) }
        .flatMapLatest { inputs ->
            eventRepository.observeEventCountsByRule(periodStartMillis(inputs.period)).map { counts ->
                aggregateRuleEffectiveness(inputs.rules, counts)
            }
        }
        .stateInLoadable(viewModelScope)

    private data class RuleInputs(
        val rules: List<AppRuleEntity>,
        val period: RuleEffectivenessPeriod,
    )
}
