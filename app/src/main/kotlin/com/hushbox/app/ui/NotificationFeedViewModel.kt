package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.gateRulePriority
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationListItem(
    val notification: NotificationEntity,
    val priority: Priority,
    val affinityScore: Double?,
    val reasons: List<String>,
    val isPinned: Boolean,
    val appCategory: Int?,
    /** Важность канала уведомлений (NotificationManager.IMPORTANCE_*) — только для экрана отладки. */
    val channelImportance: Int?,
    /** Имя последнего NotificationListenerService.REASON_* (см. [com.hushbox.app.notification.removalReasonName]) — только для экрана отладки. */
    val removalReasonLabel: String?,
    /** Канал уведомлений приложения (Notification Channel) — только для экрана отладки. */
    val channelId: String?,
    /** Совпадает ли с включённым allowlist-правилом (см. [com.hushbox.app.data.local.AppRuleEntity]) —
     * скрывает «Создать правило»/«Пометить как скрытое» в меню карточки: правило уже покрывает это оповещение. */
    val matchesRule: Boolean = false,
)

data class HistoryFilter(val packageName: String? = null, val query: String? = null)

/** Экран «Уведомления» (Screen.MAIN) показывает только свежие уведомления — за последние сутки. */
private const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

/**
 * Список уведомлений (главный экран, отладка, история) — приоритет/explainability, чтение,
 * ручная коррекция классификации, удаление. Настройки перехвата и параметры приложения — в
 * [SettingsViewModel]. Само обогащение сущности до [NotificationListItem] — в [NotificationEnricher].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotificationFeedViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val appRuleRepository: AppRuleRepository,
    private val processingStateStore: ProcessingStateStore,
    private val cancellationBus: NotificationCancellationBus,
    private val enricher: NotificationEnricher,
) : ViewModel() {

    private val enrichmentContext: Flow<EnrichmentContext> = combine(
        repository.observeAffinities(),
        repository.observeEvents(),
        criticalPackageRepository.observeCriticalPackages(),
        appRuleRepository.observeRules(),
        processingStateStore.allowlistProcessingEnabled,
    ) { affinities, events, criticalPackages, rules, allowlistProcessingEnabled ->
        // Приоритет каждого включённого правила гейтится тумблером (только IMPORTANT — LOW всегда
        // активен, см. gateRulePriority); правило без совпавшего (гейтом обнулённого) приоритета
        // отбрасывается целиком, как будто его не было.
        val gatedRules = rules
            .filter { it.enabled }
            .mapNotNull { rule -> gateRulePriority(rule.priority, allowlistProcessingEnabled)?.let { rule to it } }
        EnrichmentContext(
            weights = repository.getWeights(),
            affinityByKey = affinities.associateBy { it.packageName to it.channelId },
            criticalPackages = criticalPackages.map { it.packageName }.toSet(),
            lastReasonByNotificationId = events
                .filter { it.reasonCode != null }
                .groupBy { it.notificationId }
                .mapValues { (_, events) -> events.maxBy { it.timestamp }.reasonCode },
            allChannelsRulePriority = gatedRules
                .filter { (rule, _) -> rule.channelId == AppRuleEntity.ALL_CHANNELS_ID }
                .associate { (rule, priority) -> rule.packageName to priority },
            channelRulePriority = gatedRules
                .filter { (rule, _) -> rule.channelId != AppRuleEntity.ALL_CHANNELS_ID }
                .associate { (rule, priority) -> (rule.packageName to rule.channelId) to priority },
        )
    }

    /** Свежие уведомления (за последние сутки, см. [RECENT_WINDOW_MS]) — используется и главным
     * экраном, и экраном отладки (полный список без вкладок по приоритету). */
    val notifications: StateFlow<List<NotificationListItem>> = combine(
        repository.observeAll(),
        enrichmentContext,
    ) { list, ctx ->
        val since = System.currentTimeMillis() - RECENT_WINDOW_MS
        val filtered = list.filter { (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) && it.postedAt >= since }
        val featuresById = repository.getFeatures(filtered.map { it.id })
        filtered.map { enricher.toListItem(it, ctx, featuresById[it.id]) }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Экран «Отладка» показывает тот же список, что и главный экран. */
    val debugNotifications: StateFlow<List<NotificationListItem>> = notifications

    private val historyFilter = MutableStateFlow(HistoryFilter())

    /**
     * Постраничная версия [notifications] для экрана «История оповещений» — в отличие от него,
     * не грузит весь `notifications` в память (история копится бесконечно), фильтрация по
     * пакету/тексту уходит в SQL через [NotificationRepository.pagingSource].
     */
    val historyItems: Flow<PagingData<NotificationListItem>> =
        combine(historyFilter, enrichmentContext) { filter, ctx -> filter to ctx }
            .flatMapLatest { (filter, ctx) ->
                Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                    repository.pagingSource(filter.packageName, filter.query?.trim()?.ifBlank { null })
                }.flow.map { pagingData -> pagingData.map { entity -> enricher.toListItem(entity, ctx) } }
            }
            .cachedIn(viewModelScope)

    val availableHistoryPackages: StateFlow<List<String>> = repository.observeDistinctPackages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setHistoryQuery(query: String) {
        historyFilter.value = historyFilter.value.copy(query = query)
    }

    fun setHistoryPackage(packageName: String?) {
        historyFilter.value = historyFilter.value.copy(packageName = packageName)
    }

    fun markRead(item: NotificationListItem) {
        viewModelScope.launch { repository.markRead(item.notification.id) }
    }

    fun markAllRead(priority: Priority) {
        val ids = notifications.value
            .filter { it.priority == priority && !it.notification.isRead }
            .map { it.notification.id }
        if (ids.isEmpty()) return
        viewModelScope.launch { repository.markRead(ids) }
    }

    fun delete(item: NotificationListItem) {
        viewModelScope.launch { repository.delete(item.notification.id) }
    }

    fun correctPriority(item: NotificationListItem, priority: Priority) {
        viewModelScope.launch {
            repository.correctPriority(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
        }
        // Уведомление уже показано и может всё ещё висеть в шторке — "Пометить как скрытое"
        // должно снять его оттуда сразу же, а не только повлиять на будущие оповещения.
        if (priority == Priority.LOW) {
            cancellationBus.requestCancel(item.notification.notificationKey)
        }
    }

    fun revertCorrection(item: NotificationListItem) {
        val correctedPriority = item.notification.correctedPriority ?: return
        viewModelScope.launch {
            repository.revertCorrection(item.notification.id, item.notification.packageName, correctedPriority, System.currentTimeMillis())
        }
    }

    companion object {
        /**
         * Фильтр по пакету/тексту для экрана отладки ([NotificationListScreen]) — в отличие от
         * [historyItems], применяется в памяти к уже загруженному [debugNotifications], а не в SQL:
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
