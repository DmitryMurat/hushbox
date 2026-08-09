package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.EventStats
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.aggregateEventStats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val STATS_WINDOW_MS = 30L * 24 * 60 * 60 * 1000

/**
 * Экран «Статистика по событиям» (Screen.EVENT_STATS) — частота уведомлений по приложениям,
 * по времени суток и соотношение приоритетов за последние 30 дней. Переиспользует уже
 * накопленные `notifications`/[NotificationEnricher] — без сбора новой телеметрии.
 */
@HiltViewModel
class EventStatsViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val enricher: NotificationEnricher,
) : ViewModel() {

    val stats: StateFlow<EventStats> = combine(
        repository.observeAll(),
        enricher.enrichmentContext,
    ) { list, ctx ->
        val since = System.currentTimeMillis() - STATS_WINDOW_MS
        val filtered = list.filter { (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) && it.postedAt >= since }
        val featuresById = repository.getFeatures(filtered.map { it.id })
        val items = filtered.map { enricher.toListItem(it, ctx, featuresById[it.id]) }
        aggregateEventStats(items)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventStats.EMPTY)
}
