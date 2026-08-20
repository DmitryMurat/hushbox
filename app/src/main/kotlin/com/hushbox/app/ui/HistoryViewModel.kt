package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Снимок входных данных для `HistoryViewModel.historyItems`/`HistoryViewModel.hasHistory` —
 * объединяет фильтр, контекст обогащения и тумблер «Обработка правил» в одну точку подписки. */
private data class HistoryContext(
    val filter: HistoryFilter,
    val enrichmentContext: EnrichmentContext,
    val showRuleNotifications: Boolean,
)

/**
 * Экран «История оповещений» — постраничный список без ограничения по времени (в отличие от
 * [NotificationFeedViewModel.notifications], который показывает только последние сутки), с фильтром
 * по пакету/тексту и учётом тумблера «Обработка правил». Действия над карточкой — общие с остальными
 * списками, см. [NotificationCardActionsUseCase].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val cardActions: NotificationCardActionsUseCase,
    private val enricher: NotificationEnricher,
    private val processingStateStore: ProcessingStateStore,
) : ViewModel() {

    private val cardActionsDelegate = NotificationCardActionsDelegate(viewModelScope, cardActions)

    private val historyFilter = MutableStateFlow(HistoryFilter())

    /** Общий upstream для [hasHistory] и [historyItems] — раньше оба независимо подписывались на
     * `processRuleNotifications` через отдельные `flatMapLatest`, из-за чего граф корутин
     * расходился на две параллельные горутины на один и тот же источник. Здесь одна общая
     * `stateIn`-подписка, которую переиспользуют обе производные. */
    private val historyContext: StateFlow<HistoryContext?> = combine(
        historyFilter,
        enricher.enrichmentContext,
        processingStateStore.processRuleNotifications,
    ) { filter, ctx, showRuleNotifications -> HistoryContext(filter, ctx, showRuleNotifications) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Есть ли вообще уведомления в истории (без учёта фильтров по пакету/тексту) — `null`, пока
     * ответ БД ещё не пришёл. [HistoryScreen] использует это, чтобы сразу решить,
     * показывать строку фильтра или заглушку, не дожидаясь состояния пейджинга (иначе фильтр на
     * миг показывается и тут же сменяется заглушкой). Стартует вместе с ViewModel (`Eagerly`), а не
     * при первой подписке — иначе при повороте экрана/навигации короткий разрыв подписки заново
     * пересоздаёт запрос к БД. */
    val hasHistory: StateFlow<Boolean?> = historyContext
        .mapNotNull { it?.showRuleNotifications }
        .distinctUntilChanged()
        .flatMapLatest { showRuleNotifications -> repository.observeHasHistory(showRuleNotifications) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Постраничный список — не грузит всю историю в память (она копится бесконечно), фильтрация по
     * пакету/тексту уходит в SQL через [NotificationRepository.pagingSource].
     */
    val historyItems: Flow<PagingData<NotificationListItem>> =
        historyContext
            .filterNotNull()
            .flatMapLatest { (filter, ctx, showRuleNotifications) ->
                Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                    repository.pagingSource(filter.packageName, filter.query?.trim()?.ifBlank { null }, showRuleNotifications)
                }.flow.map { pagingData -> pagingData.map { row -> enricher.toListItem(row.notification, ctx, row.features) } }
            }
            .cachedIn(viewModelScope)

    val availableHistoryPackages = repository.observeDistinctPackages()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun setHistoryQuery(query: String) {
        historyFilter.value = historyFilter.value.copy(query = query)
    }

    fun setHistoryPackage(packageName: String?) {
        historyFilter.value = historyFilter.value.copy(packageName = packageName)
    }

    fun markRead(item: NotificationListItem) = cardActionsDelegate.markRead(item)

    /** Не в viewModelScope: снимок (с признаками классификатора) нужен вызывающей стороне сразу,
     *  чтобы вооружить снэкбар "Отменить" — см. NotificationCardListScaffold. */
    suspend fun delete(item: NotificationListItem): DeletedNotificationSnapshot = cardActionsDelegate.delete(item)

    /** Отмена удаления (снэкбар "Отменить") — см. NotificationCardActionsUseCase.restore. */
    suspend fun restore(snapshot: DeletedNotificationSnapshot) = cardActionsDelegate.restore(snapshot)

    /** Не в viewModelScope: снимок веса связки пакет+канал нужен вызывающей стороне сразу,
     *  чтобы вооружить снэкбар "Отменить" — см. NotificationCardListScaffold. */
    suspend fun correctPriority(item: NotificationListItem, priority: Priority): PriorityCorrectionSnapshot =
        cardActionsDelegate.correctPriority(item, priority)

    /** Отмена коррекции (снэкбар "Отменить") — см. NotificationCardActionsUseCase.revertCorrection. */
    suspend fun revertCorrection(snapshot: PriorityCorrectionSnapshot) = cardActionsDelegate.revertCorrection(snapshot)

    fun addToFavorites(item: NotificationListItem) = cardActionsDelegate.addToFavorites(item)

    fun removeFromFavorites(item: NotificationListItem) = cardActionsDelegate.removeFromFavorites(item)

    fun snooze(item: NotificationListItem, until: Long) = cardActionsDelegate.snooze(item, until)

    fun cancelSnooze(item: NotificationListItem) = cardActionsDelegate.cancelSnooze(item)
}
