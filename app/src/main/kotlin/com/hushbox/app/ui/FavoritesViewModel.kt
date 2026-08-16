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
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Экран «Избранное» — постраничный список отмеченных уведомлений, с фильтром по пакету/тексту.
 * Действия над карточкой — общие с остальными списками, см. [NotificationCardActionsUseCase].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val cardActions: NotificationCardActionsUseCase,
    private val enricher: NotificationEnricher,
) : ViewModel() {

    private val favoritesFilter = MutableStateFlow(HistoryFilter())

    /** Есть ли вообще избранные уведомления (без учёта фильтров) — `null`, пока ответ БД ещё не
     * пришёл. [FavoritesScreen] использует это, чтобы сразу решить, показывать строку фильтра или
     * заглушку, не дожидаясь состояния пейджинга (иначе фильтр на миг показывается и тут же
     * сменяется заглушкой). */
    val hasFavorites = repository.observeHasFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Постраничный список — те же фильтры по пакету/тексту, что и в истории, но источник —
     * [NotificationRepository.pagingSourceFavorites]. */
    val favoriteItems: Flow<PagingData<NotificationListItem>> =
        combine(favoritesFilter, enricher.enrichmentContext) { filter, ctx -> filter to ctx }
            .flatMapLatest { (filter, ctx) ->
                Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                    repository.pagingSourceFavorites(filter.packageName, filter.query?.trim()?.ifBlank { null })
                }.flow.map { pagingData -> pagingData.map { row -> enricher.toListItem(row.notification, ctx, row.features) } }
            }
            .cachedIn(viewModelScope)

    val availableHistoryPackages = repository.observeDistinctPackages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setFavoritesQuery(query: String) {
        favoritesFilter.value = favoritesFilter.value.copy(query = query)
    }

    fun setFavoritesPackage(packageName: String?) {
        favoritesFilter.value = favoritesFilter.value.copy(packageName = packageName)
    }

    fun markRead(item: NotificationListItem) {
        viewModelScope.launch { cardActions.markRead(item) }
    }

    /** Не в viewModelScope: снимок (с признаками классификатора) нужен вызывающей стороне сразу,
     *  чтобы вооружить снэкбар "Отменить" — см. NotificationCardListScaffold. */
    suspend fun delete(item: NotificationListItem): DeletedNotificationSnapshot = cardActions.delete(item)

    /** Отмена удаления (снэкбар "Отменить") — см. NotificationCardActionsUseCase.restore. */
    suspend fun restore(snapshot: DeletedNotificationSnapshot) = cardActions.restore(snapshot)

    fun removeFromFavorites(item: NotificationListItem) {
        viewModelScope.launch { cardActions.removeFromFavorites(item) }
    }

    /** Не показан в меню этого экрана (здесь только "Убрать из избранного") — используется
     *  только отменой ("Undo") этого действия из снэкбара. */
    fun addToFavorites(item: NotificationListItem) {
        viewModelScope.launch { cardActions.addToFavorites(item) }
    }

    fun snooze(item: NotificationListItem, until: Long) {
        viewModelScope.launch { cardActions.snooze(item, until) }
    }

    fun cancelSnooze(item: NotificationListItem) {
        viewModelScope.launch { cardActions.cancelSnooze(item) }
    }
}
