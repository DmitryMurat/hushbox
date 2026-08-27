package com.hushbox.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.debug.NotificationRawDumper
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Экран «Отладка» показывает только свежие уведомления — за последние сутки (скользящее окно). */
private const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

/**
 * Главный экран («Сегодня») и экран «Отладка» держатся в одном ViewModel и делят действия над
 * карточкой, но источники списков у них разные: главный экран — [todayWithContext] (текущие
 * календарные сутки, см. [NotificationRepository.observeToday]), «Отладка» — [recentWithContext]
 * (скользящее окно 24 часа, как раньше). Сама сборка [NotificationListItem] у каждого своя (см.
 * [notifications]/[debugNotifications]). Постраничная история и избранное — в [HistoryViewModel] и
 * [FavoritesViewModel], действия над карточкой (прочитать/удалить/коррекция/избранное) — общие для
 * всех трёх, см. [NotificationCardActionsUseCase]. Настройки перехвата — в [SettingsViewModel]. Само
 * обогащение сущности до [NotificationListItem] — в [NotificationEnricher].
 */
@HiltViewModel
class NotificationFeedViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val eventRepository: NotificationEventRepository,
    private val cardActions: NotificationCardActionsUseCase,
    private val enricher: NotificationEnricher,
    private val processingStateStore: ProcessingStateStore,
    private val dateChangeSignal: DateChangeSignal,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val cardActionsDelegate = NotificationCardActionsDelegate(viewModelScope, cardActions)

    /** Дефолт кнопки "Показать все/только новые" в TopAppBar главного экрана — см. тумблер
     * «Видимость прочитанных» на экране «Настройки» ([SettingsViewModel.showReadNotifications]). */
    val showReadNotifications: StateFlow<Boolean> = processingStateStore.showReadNotifications

    private val enrichmentContext: Flow<EnrichmentContext> = enricher.enrichmentContext

    private val _historyExportState = MutableStateFlow(AsyncOpState.IDLE)
    val historyExportState: StateFlow<AsyncOpState> = _historyExportState.asStateFlow()

    /** Разовый снепшот уже накопленной в БД истории — см. [NotificationRawDumper.exportHistory]. */
    fun exportHistoryDump() {
        if (_historyExportState.value == AsyncOpState.IN_PROGRESS) return
        _historyExportState.value = AsyncOpState.IN_PROGRESS
        viewModelScope.launch {
            _historyExportState.value = try {
                val all = repository.observeAll().first()
                val features = classifierDataRepository.getFeatures(all.map { it.id })
                val entries = all.map { entity -> Triple(entity.packageName, features[entity.id]?.channelId, entity) }
                NotificationRawDumper.exportHistory(appContext, entries)
                AsyncOpState.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AsyncOpState.ERROR
            }
        }
    }

    fun resetHistoryExportState() {
        _historyExportState.value = AsyncOpState.IDLE
    }

    /** Уведомления текущих календарных суток вместе с контекстом обогащения и признаками
     * классификатора (JOIN в [NotificationRepository.observeToday]) — источник для главного экрана
     * «Сегодня» ([notifications]). Пересобирается через [flatMapLatest] на каждую эмиссию
     * [DateChangeSignal.events] (плюс сразу при подписке — [onStart]), а не только на запись в
     * таблицу notifications: сам SQL-запрос пересчитывает границу суток динамически при каждом
     * выполнении, но Room переисполняет Flow только по InvalidationTracker, который на смену
     * системной даты не реагирует — без этого после полуночи список молчал бы на вчерашних
     * данных до первого реального изменения в БД. */
    private val todayWithContext: StateFlow<LoadState<RecentNotificationsContext>> = combine(
        dateChangeSignal.events.onStart { emit(Unit) }.flatMapLatest { repository.observeToday() },
        enrichmentContext,
    ) { list, ctx ->
        RecentNotificationsContext(
            rows = list.filter { !it.notification.title.isNullOrBlank() || !it.notification.text.isNullOrBlank() },
            ctx = ctx,
        )
    }
        .stateInLoadable(viewModelScope)

    /** Свежие уведомления (скользящее окно 24 часа, см. [RECENT_WINDOW_MS]) вместе с контекстом
     * обогащения и признаками классификатора — источник для экрана «Отладка»
     * ([debugNotifications]); в отличие от [todayWithContext] окно не привязано к календарным
     * суткам, чтобы поведение отладочного экрана не менялось вместе с главным. */
    private val recentWithContext: StateFlow<LoadState<RecentNotificationsContext>> = combine(
        repository.observeRecent(RECENT_WINDOW_MS),
        enrichmentContext,
    ) { list, ctx ->
        RecentNotificationsContext(
            rows = list.filter { !it.notification.title.isNullOrBlank() || !it.notification.text.isNullOrBlank() },
            ctx = ctx,
        )
    }
        .stateInLoadable(viewModelScope)

    /** Главный экран — уведомления сегодняшнего дня ([todayWithContext]), всегда (независимо от
     * тумблера «Обработка правил») скрывает уведомления от приложений из белого и чёрного списков
     * (см. [com.hushbox.app.data.local.NotificationEntity.isWhitelisted]/[com.hushbox.app.data.local.NotificationEntity.isBlacklisted]):
     * они всё равно сохранены в БД и видны в «Истории», просто не показаны здесь.
     * `includeDebugFields = false` — currentScore/affinityConfidence/reasons здесь не показываются
     * (см. [DebugScreen]), поэтому не считаются на самом частом экране приложения. */
    val notifications: StateFlow<LoadState<List<NotificationListItem>>> = todayWithContext
        .map { state ->
            state.map { (rows, ctx) ->
                rows.filterNot { it.notification.isWhitelisted || it.notification.isBlacklisted }
                    .map { enricher.toListItem(it.notification, ctx, it.features, includeDebugFields = false) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    /** Экран «Отладка» показывает [recentWithContext] (скользящее окно 24 часа, не привязанное к
     * календарным суткам), без фильтра по правилам (такие уведомления здесь видны всегда,
     * независимо от тумблера «Обработка правил») и с `includeDebugFields = true` — единственное
     * место, где реально нужны currentScore/reasons/affinityConfidence/removalReasonLabel.
     * Last-reason комбинируется здесь, а не в общем [EnrichmentContext], чтобы лента/история не
     * пересобирались на каждое POSTED/OPENED/DISMISSED. Отдельный `StateFlow` с `WhileSubscribed`:
     * пока вкладка «Отладка» не открыта, эта — самая дорогая — часть обогащения не считается вовсе. */
    val debugNotifications: StateFlow<LoadState<List<NotificationListItem>>> = combine(
        recentWithContext,
        eventRepository.observeLastReasons(),
    ) { state, lastReasons ->
        val lastReasonById = lastReasons.associate { it.notificationId to it.reasonCode }
        state.map { (rows, ctx) ->
            rows.map {
                enricher.toListItem(
                    it.notification,
                    ctx,
                    it.features,
                    includeDebugFields = true,
                    lastReasonByNotificationId = lastReasonById,
                )
            }
        }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val availableHistoryPackages: StateFlow<List<String>> = repository.observeDistinctPackages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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

    /** Промежуточный результат [todayWithContext]/[recentWithContext] — строки с JOIN features
     *  ещё не превращены в [NotificationListItem], чтобы [notifications] и [debugNotifications]
     *  могли сделать это каждый со своим [NotificationEnricher.toListItem]`(includeDebugFields = ...)`. */
    private data class RecentNotificationsContext(
        val rows: List<NotificationWithFeatures>,
        val ctx: EnrichmentContext,
    )

    companion object {
        /**
         * Фильтр по пакету/тексту для экрана отладки ([DebugScreen]) — в отличие от
         * истории, применяется в памяти к уже загруженному [debugNotifications], а не в SQL:
         * тот же критерий, что и в [com.hushbox.app.data.local.NotificationDao.pagingSource]
         * (совпадение пакета + вхождение подстроки в title/text без учёта регистра).
         */
        fun filterDebugNotifications(
            items: List<NotificationListItem>,
            query: String,
            packageName: String?,
        ): List<NotificationListItem> = items.filter { item ->
            (packageName == null || item.notification.packageName == packageName) &&
                (
                    query.isBlank() ||
                        item.notification.title?.contains(query, ignoreCase = true) == true ||
                        item.notification.text?.contains(query, ignoreCase = true) == true
                    )
        }
    }
}
