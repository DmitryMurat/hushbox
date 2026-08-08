package com.hushbox.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.gateRulePriority
import com.hushbox.app.notification.AppCategoryResolver
import com.hushbox.app.notification.Explainability
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationClassifier
import com.hushbox.app.notification.NotificationFeatureVector
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.removalReasonName
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
    /** Имя последнего NotificationListenerService.REASON_* (см. [removalReasonName]) — только для экрана отладки. */
    val removalReasonLabel: String?,
    /** Канал уведомлений приложения (Notification Channel) — только для экрана отладки. */
    val channelId: String?,
    /** Совпадает ли с включённым allowlist-правилом (см. [com.hushbox.app.data.local.AppRuleEntity]) —
     * скрывает «Создать правило»/«Пометить как скрытое» в меню карточки: правило уже покрывает это оповещение. */
    val matchesRule: Boolean = false,
)

/** Общий контекст обогащения (приоритет/explainability), собранный из ограниченных по размеру
 * таблиц (веса, affinity, правила, события) — в отличие от самих уведомлений, не растёт
 * бесконечно, поэтому безопасно держать целиком в памяти и переиспользовать как для обычного
 * списка ([NotificationFeedViewModel.notifications]), так и для постраничной [NotificationFeedViewModel.historyItems]. */
private data class EnrichmentContext(
    val weights: ClassifierWeightsEntity,
    val affinityByKey: Map<Pair<String, String>, AppAffinityEntity>,
    val criticalPackages: Set<String>,
    val lastReasonByNotificationId: Map<Long, Int?>,
    /** Приоритет из включённого правила «Все каналы» (см. [AppRuleEntity.ALL_CHANNELS_ID]) — уже
     * гейтится тумблером `allowlistProcessingEnabled` для IMPORTANT (см. [gateRulePriority]). */
    val allChannelsRulePriority: Map<String, Priority>,
    /** Приоритет из включённого правила на конкретный канал — специфичнее, чем «Все каналы». */
    val channelRulePriority: Map<Pair<String, String>, Priority>,
)

data class HistoryFilter(val packageName: String? = null, val query: String? = null)

/** Экран «Уведомления» (Screen.MAIN) показывает только свежие уведомления — за последние сутки. */
private const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

/**
 * Список уведомлений (главный экран, отладка, история) — приоритет/explainability, чтение,
 * ручная коррекция классификации, удаление. Настройки перехвата и параметры приложения — в
 * [SettingsViewModel].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotificationFeedViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val appRuleRepository: AppRuleRepository,
    private val processingStateStore: ProcessingStateStore,
    private val cancellationBus: NotificationCancellationBus,
    @ApplicationContext private val context: Context,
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

    val notifications: StateFlow<List<NotificationListItem>> = combine(
        repository.observeAll(),
        enrichmentContext,
    ) { list, ctx ->
        val since = System.currentTimeMillis() - RECENT_WINDOW_MS
        val filtered = list.filter { (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) && it.postedAt >= since }
        val featuresById = repository.getFeatures(filtered.map { it.id })
        filtered.map { it.toListItem(ctx, featuresById[it.id]) }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Экран «Отладка» — как и [notifications], только за последние сутки (см. [RECENT_WINDOW_MS]). */
    val debugNotifications: StateFlow<List<NotificationListItem>> = combine(
        repository.observeAll(),
        enrichmentContext,
    ) { list, ctx ->
        val since = System.currentTimeMillis() - RECENT_WINDOW_MS
        val filtered = list.filter { (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) && it.postedAt >= since }
        val featuresById = repository.getFeatures(filtered.map { it.id })
        filtered.map { it.toListItem(ctx, featuresById[it.id]) }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
                }.flow.map { pagingData -> pagingData.map { entity -> entity.toListItem(ctx) } }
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

    /** Версия для постраничной [historyItems] — Paging грузит и мапит элементы по одному, поэтому
     * batch-запрос признаков (см. основной [toListItem]) здесь недоступен. */
    private suspend fun NotificationEntity.toListItem(ctx: EnrichmentContext): NotificationListItem =
        toListItem(ctx, repository.getFeatures(id))

    private fun NotificationEntity.toListItem(ctx: EnrichmentContext, features: NotificationFeatureEntity?): NotificationListItem {
        val weights = ctx.weights
        val removalReasonLabel = removalReasonName(ctx.lastReasonByNotificationId[id])
        val appCategory = AppCategoryResolver.resolve(context, packageName)
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val affinity = ctx.affinityByKey[packageName to channelId]
        val affinityScore = affinity?.score
        val opens = affinity?.opens ?: 0.0
        val dismissals = affinity?.dismissals ?: 0.0

        if (isSystem) {
            return NotificationListItem(
                notification = this,
                priority = Priority.SYSTEM,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = false,
                appCategory = appCategory,
                channelImportance = features?.channelImportance,
                removalReasonLabel = removalReasonLabel,
                channelId = features?.channelId,
            )
        }

        if (features == null) {
            val rulePriority = ctx.allChannelsRulePriority[packageName]
            return NotificationListItem(
                notification = this,
                priority = correctedPriority ?: rulePriority ?: Priority.IMPORTANT,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = correctedPriority != null || rulePriority != null,
                appCategory = appCategory,
                channelImportance = null,
                removalReasonLabel = removalReasonLabel,
                channelId = null,
                matchesRule = rulePriority != null,
            )
        }

        // Приоритет — по скору, сохранённому на момент постановки уведомления (см.
        // NotificationClassifier.classifyFromScore), а не пересчитан заново по текущим весам:
        // иначе обучение модели на одной ручной коррекции задним числом меняло бы видимый тип
        // у других уже показанных уведомлений, включая уведомления других приложений.
        val isCriticalPackage = packageName in ctx.criticalPackages
        val rulePriority = ctx.channelRulePriority[packageName to channelId] ?: ctx.allChannelsRulePriority[packageName]
        val matchesRule = rulePriority != null
        val priority = NotificationClassifier.classifyFromScore(features, score, rulePriority, correctedPriority, isCriticalPackage)
        val originalReasons = if (rulePriority == Priority.IMPORTANT) {
            listOf("Совпадает с правилом «Показывать всегда»")
        } else if (rulePriority == Priority.LOW) {
            listOf("Понижено правилом")
        } else if (features.hasSensitiveKeyword) {
            listOf("похоже на код подтверждения/OTP")
        } else {
            // weights здесь только для текста объяснения "почему" — сам priority выше от него не зависит.
            val vector = NotificationFeatureVector.from(features, opens, dismissals)
            // "обычная реакция" дублирует важность канала, которая теперь показывается отдельной
            // строкой на экране отладки — не дублируем её ещё и в списке причин.
            Explainability.topReasons(vector, weights).filterNot { it.startsWith("обычная реакция") }
        }
        val reasons = if (correctedPriority != null) {
            originalReasons + "категория изменена пользователем"
        } else {
            originalReasons
        }
        return NotificationListItem(
            notification = this,
            priority = priority,
            affinityScore = affinityScore,
            reasons = reasons,
            isPinned = correctedPriority != null || rulePriority != null,
            appCategory = appCategory,
            channelImportance = features.channelImportance,
            removalReasonLabel = removalReasonLabel,
            channelId = features.channelId,
            matchesRule = matchesRule,
        )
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
