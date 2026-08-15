package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.Statistics
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.notification.aggregateStatistics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

private const val STATS_WINDOW_DAYS = 30
private const val DAY_MS = 24 * 60 * 60 * 1000L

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
    private val enricher: NotificationEnricher,
    private val retentionStore: RetentionStore,
) : ViewModel() {

    val stats: StateFlow<LoadState<Statistics>> = combine(
        repository.observeAll(),
        enricher.enrichmentContext,
        retentionStore.retentionDays,
        classifierDataRepository.observeAffinities(),
    ) { list, ctx, retentionDays, affinities ->
        val windowDays = minOf(STATS_WINDOW_DAYS, retentionDays)
        val now = System.currentTimeMillis()
        val since = now - windowDays * DAY_MS
        val filtered = list.filter { (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) && it.postedAt >= since }
        val featuresById = classifierDataRepository.getFeatures(filtered.map { it.id })
        val items = filtered.map { enricher.toListItem(it, ctx, featuresById[it.id]) }
        aggregateStatistics(items, windowDays, affinities = affinities, now = now)
    }.stateInLoadable(viewModelScope)
}
