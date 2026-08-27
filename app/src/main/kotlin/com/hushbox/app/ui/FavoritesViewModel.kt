package com.hushbox.app.ui

import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.PagingSource
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Экран «Избранное» — постраничный список отмеченных уведомлений, с фильтром по пакету/тексту.
 * Действия над карточкой — общие с остальными списками, см. [PagedNotificationListViewModel] /
 * [NotificationCardActionsUseCase].
 */
@HiltViewModel
class FavoritesViewModel @Inject constructor(
    repository: NotificationRepository,
    cardActions: NotificationCardActionsUseCase,
    enricher: NotificationEnricher,
) : PagedNotificationListViewModel(repository, cardActions, enricher) {

    /** Есть ли вообще избранные уведомления (без учёта фильтров) — `null`, пока ответ БД ещё не
     * пришёл. [FavoritesScreen] использует это, чтобы сразу решить, показывать строку фильтра или
     * заглушку, не дожидаясь состояния пейджинга (иначе фильтр на миг показывается и тут же
     * сменяется заглушкой). */
    val hasFavorites = repository.observeHasFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Постраничный список — те же фильтры по пакету/тексту, что и в истории, но источник —
     * [NotificationRepository.pagingSourceFavorites]. */
    val favoriteItems: Flow<PagingData<NotificationListItem>> = pagedItems(filterWithEnrichment())

    val availableHistoryPackages = observeDistinctPackages(SharingStarted.WhileSubscribed(5_000))

    fun setFavoritesQuery(query: String) = setQuery(query)

    fun setFavoritesPackage(packageName: String?) = setPackage(packageName)

    override fun pagingSourceFor(filter: HistoryFilter): PagingSource<Int, NotificationWithFeatures> =
        repository.pagingSourceFavorites(filter.packageName, filter.query?.trim()?.ifBlank { null })
}
