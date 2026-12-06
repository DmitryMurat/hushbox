package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.excludeSensitiveListedFromToday
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Главный экран «Сегодня» — уведомления текущих календарных суток и действия над карточкой.
 * Отладочная лента и экспорт истории — в [DebugNotificationsViewModel]; постраничная история и
 * избранное — в [HistoryViewModel] и [FavoritesViewModel]; действия над карточкой (прочитать/
 * удалить/коррекция/избранное) — общие для всех трёх, см. [NotificationCardActionsUseCase].
 * Настройки перехвата — в [SettingsViewModel]. Обогащение сущности до [NotificationListItem] —
 * в [NotificationEnricher].
 */
@HiltViewModel
class NotificationFeedViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val cardActions: NotificationCardActionsUseCase,
    private val enricher: NotificationEnricher,
    private val dateChangeSignal: DateChangeSignal,
) : ViewModel() {

    private val cardActionsDelegate = NotificationCardActionsDelegate(viewModelScope, cardActions)

    private val enrichmentContext: Flow<EnrichmentContext> = enricher.enrichmentContext

    /** Уведомления текущих календарных суток вместе с контекстом обогащения и признаками
     * классификатора (JOIN в [NotificationRepository.observeToday]) — источник для главного экрана
     * «Сегодня» ([notifications]). Пересобирается через [flatMapLatest] на каждую эмиссию
     * [DateChangeSignal.events] (плюс сразу при подписке — [onStart]), а не только на запись в
     * таблицу notifications: сам SQL-запрос пересчитывает границу суток динамически при каждом
     * выполнении, но Room переисполняет Flow только по InvalidationTracker, который на смену
     * системной даты не реагирует — без этого после полуночи список молчал бы на вчерашних
     * данных до первого реального изменения в БД. */
    private val todayWithContext: StateFlow<LoadState<TodayNotificationsContext>> = combine(
        dateChangeSignal.events.onStart { emit(Unit) }.flatMapLatest { repository.observeToday() },
        enrichmentContext,
    ) { list, ctx ->
        TodayNotificationsContext(
            rows = list.filter { !it.notification.title.isNullOrBlank() || !it.notification.text.isNullOrBlank() },
            ctx = ctx,
        )
    }
        .stateInLoadable(viewModelScope)

    /** Главный экран — уведомления сегодняшнего дня ([todayWithContext]), всегда (независимо от
     * тумблера «Обработка правил») скрывает уведомления от приложений из белого и чёрного списков
     * (см. [com.hushbox.app.data.local.NotificationEntity.isWhitelisted]/[com.hushbox.app.data.local.NotificationEntity.isBlacklisted]):
     * они всё равно сохранены в БД и видны в «Истории», просто не показаны здесь.
     * Заглушка sensitive (Android скрыл текст от слушателя) тоже не показывается, если пакет
     * сейчас есть в любом из списков — даже когда флаги на строке не проставлены (текстовое
     * правило по заглушке не сработало). Если источник уже фильтруется, ingest снимает шторку
     * как у обычного уведомления.
     * `includeDebugFields = false` — currentScore/affinityConfidence/reasons здесь не показываются
     * (см. [DebugScreen]), поэтому не считаются на самом частом экране приложения. */
    val notifications: StateFlow<LoadState<List<NotificationListItem>>> = todayWithContext
        .map { state ->
            state.map { (rows, ctx) ->
                excludeSensitiveListedFromToday(rows, ctx.enabledRules, ctx.enabledBlacklistRules)
                    .map { enricher.toListItem(it.notification, ctx, it.features, includeDebugFields = false) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    fun addToFavorites(item: NotificationListItem) = cardActionsDelegate.addToFavorites(item)

    fun removeFromFavorites(item: NotificationListItem) = cardActionsDelegate.removeFromFavorites(item)

    fun markRead(item: NotificationListItem) = cardActionsDelegate.markRead(item)

    fun markAllRead(priority: Priority) {
        val items = notifications.value.valueOrNull().orEmpty().filter { it.priority == priority && !it.notification.isRead }
        if (items.isEmpty()) return
        viewModelScope.launch { cardActions.markAllRead(items, priority) }
    }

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

    fun snooze(item: NotificationListItem, until: Long) = cardActionsDelegate.snooze(item, until)

    fun cancelSnooze(item: NotificationListItem) = cardActionsDelegate.cancelSnooze(item)

    suspend fun snoozeAwait(item: NotificationListItem, until: Long) = cardActionsDelegate.snoozeAwait(item, until)

    suspend fun cancelSnoozeAwait(item: NotificationListItem) = cardActionsDelegate.cancelSnoozeAwait(item)

    /** Промежуточный результат [todayWithContext] — строки с JOIN features ещё не превращены в
     *  [NotificationListItem], чтобы [notifications] мог сделать это с
     *  [NotificationEnricher.toListItem]`(includeDebugFields = false)`. */
    private data class TodayNotificationsContext(
        val rows: List<NotificationWithFeatures>,
        val ctx: EnrichmentContext,
    )
}
