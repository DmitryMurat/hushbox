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
import com.hushbox.app.data.local.AppSettingsEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.AppSettingsRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.AppCategoryResolver
import com.hushbox.app.notification.Explainability
import com.hushbox.app.notification.HushboxStatusNotifier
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
    /** Имя последнего NotificationListenerService.REASON_* (см. [removalReasonName]) — только для экрана отладки. */
    val removalReasonLabel: String?,
    /** Канал уведомлений приложения (Notification Channel) — только для экрана отладки. */
    val channelId: String?,
    /** Совпадает ли с включённым whitelist-правилом (см. [com.hushbox.app.data.local.AppRuleEntity]) —
     * скрывает «Создать правило»/«Пометить как скрытое» в меню карточки: правило уже покрывает это оповещение. */
    val matchesRule: Boolean = false,
)

/** Общий контекст обогащения (приоритет/explainability), собранный из ограниченных по размеру
 * таблиц (веса, affinity, ручные оверрайды, события) — в отличие от самих уведомлений, не растёт
 * бесконечно, поэтому безопасно держать целиком в памяти и переиспользовать как для обычного
 * списка ([notifications]), так и для постраничной [historyItems]. */
private data class EnrichmentContext(
    val weights: ClassifierWeightsEntity,
    val affinityByKey: Map<Pair<String, String>, AppAffinityEntity>,
    val pinnedByPackage: Map<String, Priority>,
    val criticalPackages: Set<String>,
    val lastReasonByNotificationId: Map<Long, Int?>,
    /** Пакеты, у которых включено правило «Все каналы» (см. [com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID]). */
    val allChannelsRulePackages: Set<String>,
    /** Включённые правила на конкретный канал. */
    val channelRuleKeys: Set<Pair<String, String>>,
)

/** Промежуточный результат первой пятёрки flow в [NotificationListViewModel.enrichmentContext] —
 * kotlinx.coroutines.flow.combine не имеет типизированной перегрузки на 6 flow сразу. */
private data class EnrichmentInputs(
    val affinities: List<AppAffinityEntity>,
    val appSettings: List<AppSettingsEntity>,
    val events: List<NotificationEventEntity>,
    val criticalPackages: List<CriticalPackageEntity>,
    val rules: List<AppRuleEntity>,
)

data class HistoryFilter(val packageName: String? = null, val query: String? = null)

/** Экран «Уведомления» (Screen.MAIN) показывает только свежие уведомления — за последние сутки. */
private const val RECENT_WINDOW_MS = 24 * 60 * 60 * 1000L

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotificationListViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val appSettingsRepository: AppSettingsRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val appRuleRepository: AppRuleRepository,
    private val processingStateStore: ProcessingStateStore,
    private val statusNotifier: HushboxStatusNotifier,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val enrichmentContext: Flow<EnrichmentContext> = combine(
        combine(
            repository.observeAffinities(),
            appSettingsRepository.observeAppSettings(),
            repository.observeEvents(),
            criticalPackageRepository.observeCriticalPackages(),
            appRuleRepository.observeRules(),
        ) { affinities, appSettings, events, criticalPackages, rules ->
            EnrichmentInputs(affinities, appSettings, events, criticalPackages, rules)
        },
        processingStateStore.whitelistProcessingEnabled,
    ) { inputs, whitelistProcessingEnabled ->
        val (affinities, appSettings, events, criticalPackages, rules) = inputs
        val enabledRules = if (whitelistProcessingEnabled) rules.filter { it.enabled } else emptyList()
        EnrichmentContext(
            weights = repository.getWeights(),
            affinityByKey = affinities.associateBy { it.packageName to it.channelId },
            pinnedByPackage = appSettings.associateBy({ it.packageName }, { it.pinnedPriority }),
            criticalPackages = criticalPackages.map { it.packageName }.toSet(),
            lastReasonByNotificationId = events
                .filter { it.reasonCode != null }
                .groupBy { it.notificationId }
                .mapValues { (_, events) -> events.maxBy { it.timestamp }.reasonCode },
            allChannelsRulePackages = enabledRules
                .filter { it.channelId == AppRuleEntity.ALL_CHANNELS_ID }
                .map { it.packageName }
                .toSet(),
            channelRuleKeys = enabledRules
                .filter { it.channelId != AppRuleEntity.ALL_CHANNELS_ID }
                .map { it.packageName to it.channelId }
                .toSet(),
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

    /** Экран «Отладка» — в отличие от [notifications], без ограничения по времени (24 часа). */
    val debugNotifications: StateFlow<List<NotificationListItem>> = combine(
        repository.observeAll(),
        enrichmentContext,
    ) { list, ctx ->
        val filtered = list.filter { !it.title.isNullOrBlank() || !it.text.isNullOrBlank() }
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

    /** Глобальный флаг перехвата уведомлений — шарик у названия приложения в боковом меню. */
    val processingEnabled: StateFlow<Boolean> = processingStateStore.enabled

    fun setProcessingEnabled(enabled: Boolean) {
        processingStateStore.setEnabled(enabled)
    }

    /** Переключатель на экране «Настройки» — обрабатывать ли уведомления из [com.hushbox.app.data.local.CriticalPackageEntity] (часы, календари, SMS). */
    val criticalAppsProcessingEnabled: StateFlow<Boolean> = processingStateStore.criticalAppsProcessingEnabled

    fun setCriticalAppsProcessingEnabled(enabled: Boolean) {
        processingStateStore.setCriticalAppsProcessingEnabled(enabled)
    }

    /** Переключатель на экране «Настройки» — обрабатывать ли уведомления от приложений из
     * белого списка (см. [com.hushbox.app.data.local.AppRuleEntity]). */
    val whitelistProcessingEnabled: StateFlow<Boolean> = processingStateStore.whitelistProcessingEnabled

    fun setWhitelistProcessingEnabled(enabled: Boolean) {
        processingStateStore.setWhitelistProcessingEnabled(enabled)
    }

    /** Переключатель на экране «Настройки» — автозапуск приложения при включении телефона. */
    val autostartEnabled: StateFlow<Boolean> = processingStateStore.autostartEnabled

    fun setAutostartEnabled(enabled: Boolean) {
        processingStateStore.setAutostartEnabled(enabled)
    }

    /** Переключатель языка на экране «Настройки» — см. [ProcessingStateStore.setAppLanguage]. */
    val appLanguage: StateFlow<String> = processingStateStore.appLanguage

    fun setAppLanguage(language: String) {
        processingStateStore.setAppLanguage(language)
    }

    /**
     * Кнопка «Очистить все данные» на экране «Настройки»: стирает все обработанные уведомления
     * (и их признаки/историю) и сбрасывает выученную персонализацию (affinity, веса классификатора).
     * После очистки принудительно перестраивает сводку в шторке — иначе она показывала бы старые
     * счётчики до следующего изменения в [repository.observeAll], на которое подписан [statusNotifier].
     */
    fun clearAllData() {
        viewModelScope.launch {
            repository.clearAllData()
            statusNotifier.refresh()
        }
    }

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
        val pinnedPriority = ctx.pinnedByPackage[packageName]
        val removalReasonLabel = removalReasonName(ctx.lastReasonByNotificationId[id])
        val appCategory = AppCategoryResolver.resolve(context, packageName)
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val affinity = ctx.affinityByKey[packageName to channelId]
        val affinityScore = affinity?.score
        val dismissals = affinity?.dismissals ?: 0

        if (isSystem) {
            return NotificationListItem(
                notification = this,
                priority = Priority.SYSTEM,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = false,
                appCategory = appCategory,
                removalReasonLabel = removalReasonLabel,
                channelId = features?.channelId,
            )
        }

        if (features == null) {
            return NotificationListItem(
                notification = this,
                priority = correctedPriority ?: pinnedPriority ?: Priority.IMPORTANT,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = correctedPriority != null || pinnedPriority != null,
                appCategory = appCategory,
                removalReasonLabel = removalReasonLabel,
                channelId = null,
                matchesRule = packageName in ctx.allChannelsRulePackages,
            )
        }

        // Приоритет — по скору, сохранённому на момент постановки уведомления (см.
        // NotificationClassifier.classifyFromScore), а не пересчитан заново по текущим весам:
        // иначе обучение модели на одной ручной коррекции задним числом меняло бы видимый тип
        // у других уже показанных уведомлений, включая уведомления других приложений.
        val isCriticalPackage = packageName in ctx.criticalPackages
        val matchesRule = packageName in ctx.allChannelsRulePackages || (packageName to channelId) in ctx.channelRuleKeys
        val priority = NotificationClassifier.classifyFromScore(features, score, pinnedPriority, correctedPriority, isCriticalPackage, matchesRule)
        val originalReasons = if (matchesRule) {
            listOf("Совпадает с правилом «Показывать всегда»")
        } else if (pinnedPriority != null) {
            listOf("Задано вручную")
        } else if (features.hasSensitiveKeyword) {
            listOf("похоже на код подтверждения/OTP")
        } else {
            // weights здесь только для текста объяснения "почему" — сам priority выше от него не зависит.
            val vector = NotificationFeatureVector.from(features, affinityScore, dismissals)
            Explainability.topReasons(vector, weights)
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
            isPinned = correctedPriority != null || pinnedPriority != null,
            appCategory = appCategory,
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
    }

    fun revertCorrection(item: NotificationListItem) {
        val correctedPriority = item.notification.correctedPriority ?: return
        viewModelScope.launch {
            repository.revertCorrection(item.notification.id, item.notification.packageName, correctedPriority, System.currentTimeMillis())
        }
    }
}
