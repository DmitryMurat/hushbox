package com.hushbox.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.debug.NotificationRawDumper
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationEnricher
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

/** Экран «Отладка» показывает только свежие уведомления — за последние сутки (скользящее окно). */
private const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

/**
 * Экран «Отладка» — лента уведомлений со score/reasons и экспорт всей накопленной истории в XML.
 * Вынесен из [NotificationFeedViewModel]: главный экран «Сегодня» не должен держать
 * `observeRecent`/`observeAll` и in-memory фильтр отладочной ленты.
 */
@HiltViewModel
class DebugNotificationsViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val eventRepository: NotificationEventRepository,
    private val enricher: NotificationEnricher,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val enrichmentContext = enricher.enrichmentContext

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

    /** Свежие уведомления (скользящее окно 24 часа, см. [RECENT_WINDOW_MS]) вместе с контекстом
     * обогащения и признаками классификатора — источник для экрана «Отладка»
     * ([debugNotifications]); окно не привязано к календарным суткам, в отличие от
     * [NotificationFeedViewModel.notifications]. */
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

    /** Промежуточный результат [recentWithContext] — строки с JOIN features ещё не превращены в
     *  [NotificationListItem], чтобы [debugNotifications] мог сделать это с
     *  [NotificationEnricher.toListItem]`(includeDebugFields = true)`. */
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
