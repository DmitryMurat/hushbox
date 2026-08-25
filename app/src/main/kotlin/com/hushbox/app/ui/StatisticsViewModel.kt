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
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.Statistics
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.notification.aggregateRuleEffectiveness
import com.hushbox.app.notification.aggregateStatistics
import dagger.hilt.android.lifecycle.HiltViewModel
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
 * последние 30 дней, но не больше горизонта хранения из [RetentionStore]: если пользователь
 * выставил ретеншен короче 30 дней (см. [com.hushbox.app.notification.NotificationRetentionRunner]),
 * данных за весь 30-дневный период физически не существует — окно ужимается, чтобы не считать
 * статистику "за 30 дней" на деле по меньшему числу дней. Переиспользует уже накопленные
 * `notifications`/[NotificationEnricher] — без сбора новой телеметрии.
 */
@HiltViewModel
class StatisticsViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val eventRepository: NotificationEventRepository,
    private val enricher: NotificationEnricher,
    private val retentionStore: RetentionStore,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val appBlacklistRuleRepository: AppBlacklistRuleRepository,
    private val dateChangeSignal: DateChangeSignal,
) : ViewModel() {

    val stats: StateFlow<LoadState<Statistics>> = combine(
        enricher.enrichmentContext,
        retentionStore.retentionDays,
        classifierDataRepository.observeAffinities(),
        eventRepository.observeAvgTimeToClickByPackage(),
    ) { ctx, retentionDays, affinities, avgTimeToClickRows ->
        StatsInputs(ctx, retentionDays, affinities, avgTimeToClickRows.associate { it.packageName to it.avgTimeToClickMs.toLong() })
    }
        .flatMapLatest { inputs ->
            val windowDays = minOf(STATS_WINDOW_DAYS, inputs.retentionDays)
            repository.observeRecent(windowDays * DAY_MS).map { list ->
                val filtered = list.filter { !it.title.isNullOrBlank() || !it.text.isNullOrBlank() }
                val featuresById = classifierDataRepository.getFeatures(filtered.map { it.id })
                val items = filtered.map { enricher.toListItem(it, inputs.ctx, featuresById[it.id]) }
                aggregateStatistics(
                    items,
                    windowDays,
                    affinities = inputs.affinities,
                    avgTimeToClickByPackage = inputs.avgTimeToClickByPackage,
                    now = System.currentTimeMillis(),
                )
            }
        }
        .stateInLoadable(viewModelScope)

    private data class StatsInputs(
        val ctx: EnrichmentContext,
        val retentionDays: Int,
        val affinities: List<AppAffinityEntity>,
        val avgTimeToClickByPackage: Map<String, Long>,
    )

    private val ruleEffectivenessPeriod = MutableStateFlow(RuleEffectivenessPeriod.DAY)

    /** Текущий выбор переключателя периода на вкладке «Правила» — читается UI для подсветки
     *  выбранного [SegmentedButton][androidx.compose.material3.SegmentedButton]. */
    val currentRuleEffectivenessPeriod: StateFlow<RuleEffectivenessPeriod> = ruleEffectivenessPeriod

    fun setRuleEffectivenessPeriod(period: RuleEffectivenessPeriod) {
        ruleEffectivenessPeriod.value = period
    }

    /** Пересобирается и на [DateChangeSignal.events] (не только на смену правил/периода) —
     * период «День» ([RuleEffectivenessPeriod.DAY]) считается от полуночи по [periodStartMillis],
     * а этот `combine` без сигнала не переисполнился бы сам по себе после полуночи: та же
     * рассинхронизация, что и у [NotificationFeedViewModel.todayWithContext]. */
    val ruleEffectiveness: StateFlow<LoadState<List<AppRuleEffectiveness>>> = combine(
        appWhitelistRuleRepository.observeRules(),
        appBlacklistRuleRepository.observeRules(),
        ruleEffectivenessPeriod,
        dateChangeSignal.events.onStart { emit(Unit) },
    ) { whitelistRules, blacklistRules, period, _ -> RuleInputs(whitelistRules + blacklistRules, period) }
        .flatMapLatest { inputs ->
            val since = periodStartMillis(inputs.period)
            eventRepository.observeEventCountsByRule(since).map { counts ->
                aggregateRuleEffectiveness(inputs.rules, counts)
            }
        }
        .stateInLoadable(viewModelScope)

    private data class RuleInputs(
        val rules: List<AppRuleEntity>,
        val period: RuleEffectivenessPeriod,
    )
}
