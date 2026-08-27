package com.hushbox.app.ui

import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.PagingSource
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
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
 * списками, см. [PagedNotificationListViewModel] / [NotificationCardActionsUseCase].
 */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    repository: NotificationRepository,
    cardActions: NotificationCardActionsUseCase,
    enricher: NotificationEnricher,
    private val processingStateStore: ProcessingStateStore,
) : PagedNotificationListViewModel(repository, cardActions, enricher) {

    /** Общий upstream для [hasHistory] и [historyItems] — раньше оба независимо подписывались на
     * `processRuleNotifications` через отдельные `flatMapLatest`, из-за чего граф корутин
     * расходился на две параллельные горутины на один и тот же источник. Здесь одна общая
     * `stateIn`-подписка, которую переиспользуют обе производные. */
    private val historyContext: StateFlow<HistoryContext?> = combine(
        listFilter,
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
    val historyItems: Flow<PagingData<NotificationListItem>> = pagedItems(
        historyContext.filterNotNull().map { ctx ->
            ctx.filter to ctx.enrichmentContext
        },
    )

    val availableHistoryPackages = observeDistinctPackages(SharingStarted.WhileSubscribed(5_000))

    fun setHistoryQuery(query: String) = setQuery(query)

    fun setHistoryPackage(packageName: String?) = setPackage(packageName)

    override fun pagingSourceFor(filter: HistoryFilter): PagingSource<Int, NotificationWithFeatures> {
        val showRuleNotifications = historyContext.value?.showRuleNotifications
            ?: processingStateStore.processRuleNotifications.value
        return repository.pagingSource(
            filter.packageName,
            filter.query?.trim()?.ifBlank { null },
            showRuleNotifications,
        )
    }
}
