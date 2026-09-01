package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.cachedIn
import androidx.paging.map
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Общая логика постраничных списков «История» / «Избранное» ([HistoryViewModel],
 * [FavoritesViewModel]) — по тому же приёму, что [BaseRuleViewModel]: пагинация, enricher,
 * фильтр и действия карточки живут в одном месте; различаются только источник
 * ([pagingSourceFor]) и то, что поверх него навешивает подкласс (тумблер правил, hasHistory и т.п.).
 * UI уже общий ([PagedNotificationListScreen]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class PagedNotificationListViewModel(
    protected val repository: NotificationRepository,
    cardActions: NotificationCardActionsUseCase,
    protected val enricher: NotificationEnricher,
) : ViewModel() {

    protected val cardActionsDelegate = NotificationCardActionsDelegate(viewModelScope, cardActions)

    protected val listFilter = MutableStateFlow(HistoryFilter())

    /** Источник страниц для текущего фильтра — у истории ещё учитывается тумблер правил. */
    protected abstract fun pagingSourceFor(filter: HistoryFilter): PagingSource<Int, NotificationWithFeatures>

    /**
     * Постраничный список: [contextFlow] отдаёт фильтр + [EnrichmentContext] (и при необходимости
     * дополнительные сигналы вроде `processRuleNotifications`, уже учтённые в [pagingSourceFor]).
     */
    protected fun pagedItems(
        contextFlow: Flow<Pair<HistoryFilter, EnrichmentContext>>,
    ): Flow<PagingData<NotificationListItem>> =
        contextFlow
            .flatMapLatest { (filter, ctx) ->
                Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                    pagingSourceFor(filter)
                }.flow.map { pagingData ->
                    pagingData.map { row -> enricher.toListItem(row.notification, ctx, row.features) }
                }
            }
            .cachedIn(viewModelScope)

    /** Фильтр + enrichment без доп. сигналов — достаточно для избранного. */
    protected fun filterWithEnrichment(): Flow<Pair<HistoryFilter, EnrichmentContext>> =
        combine(listFilter, enricher.enrichmentContext) { filter, ctx -> filter to ctx }

    fun setQuery(query: String) {
        listFilter.value = listFilter.value.copy(query = query)
    }

    fun setPackage(packageName: String?) {
        listFilter.value = listFilter.value.copy(packageName = packageName)
    }

    fun markRead(item: NotificationListItem) = cardActionsDelegate.markRead(item)

    /** Не в viewModelScope: снимок (с признаками классификатора) нужен вызывающей стороне сразу,
     *  чтобы вооружить снэкбар "Отменить" — см. NotificationCardListScaffold. */
    suspend fun delete(item: NotificationListItem): DeletedNotificationSnapshot = cardActionsDelegate.delete(item)

    /** Отмена удаления (снэкбар "Отменить") — см. NotificationCardActionsUseCase.restore. */
    suspend fun restore(snapshot: DeletedNotificationSnapshot) = cardActionsDelegate.restore(snapshot)

    fun addToFavorites(item: NotificationListItem) = cardActionsDelegate.addToFavorites(item)

    fun removeFromFavorites(item: NotificationListItem) = cardActionsDelegate.removeFromFavorites(item)

    /** Не в viewModelScope: снимок веса связки пакет+канал нужен вызывающей стороне сразу,
     *  чтобы вооружить снэкбар "Отменить" — см. NotificationCardListScaffold. */
    suspend fun correctPriority(item: NotificationListItem, priority: Priority): PriorityCorrectionSnapshot =
        cardActionsDelegate.correctPriority(item, priority)

    /** Отмена коррекции (снэкбар "Отменить") — см. NotificationCardActionsUseCase.revertCorrection. */
    suspend fun revertCorrection(snapshot: PriorityCorrectionSnapshot) = cardActionsDelegate.revertCorrection(snapshot)

    fun snooze(item: NotificationListItem, until: Long) = cardActionsDelegate.snooze(item, until)

    fun cancelSnooze(item: NotificationListItem) = cardActionsDelegate.cancelSnooze(item)

    suspend fun snoozeAwait(item: NotificationListItem, until: Long) = cardActionsDelegate.snoozeAwait(item, until)

    suspend fun cancelSnoozeAwait(item: NotificationListItem) = cardActionsDelegate.cancelSnoozeAwait(item)

    protected fun observeDistinctPackages(
        started: SharingStarted,
    ): StateFlow<List<String>> = repository.observeDistinctPackages()
        .stateIn(viewModelScope, started, emptyList())
}
