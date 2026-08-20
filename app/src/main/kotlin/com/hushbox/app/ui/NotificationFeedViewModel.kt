package com.hushbox.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.debug.NotificationRawDumper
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Экран «Уведомления» (Screen.MAIN) показывает только свежие уведомления — за последние сутки. */
private const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

/**
 * Главный экран и экран «Отладка» — делят один и тот же расчёт [enrichedRecentNotifications], поэтому
 * держатся в одном ViewModel. Постраничная история и избранное — в [HistoryViewModel] и
 * [FavoritesViewModel], действия над карточкой (прочитать/удалить/коррекция/избранное) — общие для
 * всех трёх, см. [NotificationCardActionsUseCase]. Настройки перехвата — в [SettingsViewModel]. Само
 * обогащение сущности до [NotificationListItem] — в [NotificationEnricher].
 */
@HiltViewModel
class NotificationFeedViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val cardActions: NotificationCardActionsUseCase,
    private val enricher: NotificationEnricher,
    private val processingStateStore: ProcessingStateStore,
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

    /** Свежие уведомления (за последние сутки, см. [RECENT_WINDOW_MS]), без фильтра по правилам —
     * используется экраном отладки ([debugNotifications]) напрямую и главным экраном ([notifications])
     * как основа, поверх которой дополнительно фильтруются белый и чёрный списки. */
    private val enrichedRecentNotifications: StateFlow<LoadState<List<NotificationListItem>>> = combine(
        repository.observeRecent(RECENT_WINDOW_MS),
        enrichmentContext,
    ) { list, ctx ->
        val filtered = list.filter { !it.title.isNullOrBlank() || !it.text.isNullOrBlank() }
        val featuresById = classifierDataRepository.getFeatures(filtered.map { it.id })
        // includeDebugFields = true: этот расчёт делят между собой главный экран (notifications) и
        // экран отладки (debugNotifications, см. ниже) — последнему нужны currentScore/reasons/
        // affinityConfidence, поэтому выключить их только для главного экрана здесь нельзя.
        filtered.map { enricher.toListItem(it, ctx, featuresById[it.id], includeDebugFields = true) }
    }
        .stateInLoadable(viewModelScope)

    /** Главный экран — как [enrichedRecentNotifications], но всегда (независимо от тумблера
     * «Обработка правил») скрывает уведомления от приложений из белого и чёрного списков
     * (см. [com.hushbox.app.data.local.NotificationEntity.isWhitelisted]/[com.hushbox.app.data.local.NotificationEntity.isBlacklisted]):
     * они всё равно сохранены в БД и видны в «Истории», просто не показаны здесь. */
    val notifications: StateFlow<LoadState<List<NotificationListItem>>> = enrichedRecentNotifications
        .map { state ->
            state.map { items -> items.filterNot { it.notification.isWhitelisted || it.notification.isBlacklisted } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    /** Экран «Отладка» показывает тот же список, что и главный экран, но без фильтра по правилам —
     * такие уведомления здесь видны всегда, независимо от тумблера «Обработка правил». */
    val debugNotifications: StateFlow<LoadState<List<NotificationListItem>>> = enrichedRecentNotifications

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
