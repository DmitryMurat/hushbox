package com.hushbox.app.ui

import android.app.PendingIntent
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.debug.NotificationRawDumper
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.EnrichmentContext
import com.hushbox.app.notification.NotificationActionCache
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
     * скрывает «Пометить как скрытое» в меню карточки: правило уже покрывает это оповещение. */
    val matchesRule: Boolean = false,
    /** Скор по текущим (уже обучившимся с момента появления) весам классификатора — только для
     * экрана отладки, отображается рядом со скором на момент появления. */
    val currentScore: Double? = null,
    /** Насколько [currentScore] опирается на реальный Bayesian-постериор по этой паре
     * приложение+канал, а не на декларации (см. [com.hushbox.app.notification.AffinitySmoothing.confidence])
     * — только для экрана отладки. `null`, когда features неизвестны. */
    val affinityConfidence: Double? = null,
    /** Сырое значение `Notification.category` (например "call", "alarm") — только для экрана отладки. */
    val notificationCategory: String? = null,
)

data class HistoryFilter(val packageName: String? = null, val query: String? = null)

/** Состояние кнопки "Экспортировать историю БД в XML" на экране отладки — см.
 * [NotificationFeedViewModel.exportHistoryDump] и [com.hushbox.app.ui.FeedbackSendState] (тот же
 * паттерн, что и у отправки обратной связи). */
enum class HistoryExportState { IDLE, EXPORTING, EXPORTED, ERROR }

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
    private val classifierDataRepository: ClassifierDataRepository,
    private val classifierFeedback: ClassifierFeedbackUseCase,
    private val cancellationBus: NotificationCancellationBus,
    private val enricher: NotificationEnricher,
    private val actionCache: NotificationActionCache,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    /** Дефолт кнопки "Показать все/только новые" в TopAppBar главного экрана — см. тумблер
     * «Видимость прочитанных» на экране «Настройки» ([SettingsViewModel.showReadNotifications]). */
    val showReadNotifications: StateFlow<Boolean> = processingStateStore.showReadNotifications

    private val enrichmentContext: Flow<EnrichmentContext> = enricher.enrichmentContext

    private val _historyExportState = MutableStateFlow(HistoryExportState.IDLE)
    val historyExportState: StateFlow<HistoryExportState> = _historyExportState.asStateFlow()

    /** Разовый снепшот уже накопленной в БД истории — см. [NotificationRawDumper.exportHistory]. */
    fun exportHistoryDump() {
        if (_historyExportState.value == HistoryExportState.EXPORTING) return
        _historyExportState.value = HistoryExportState.EXPORTING
        viewModelScope.launch {
            _historyExportState.value = try {
                val all = repository.observeAll().first()
                val features = classifierDataRepository.getFeatures(all.map { it.id })
                val entries = all.map { entity -> Triple(entity.packageName, features[entity.id]?.channelId, entity) }
                NotificationRawDumper.exportHistory(appContext, entries)
                HistoryExportState.EXPORTED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HistoryExportState.ERROR
            }
        }
    }

    fun resetHistoryExportState() {
        _historyExportState.value = HistoryExportState.IDLE
    }

    /** Свежие уведомления (за последние сутки, см. [RECENT_WINDOW_MS]), без фильтра по правилам —
     * используется экраном отладки ([debugNotifications]) напрямую и главным экраном ([notifications])
     * как основа, поверх которой дополнительно фильтруются белый и чёрный списки. */
    private val enrichedRecentNotifications: StateFlow<LoadState<List<NotificationListItem>>> = combine(
        repository.observeAll(),
        enrichmentContext,
    ) { list, ctx ->
        val since = System.currentTimeMillis() - RECENT_WINDOW_MS
        val filtered = list.filter { (!it.title.isNullOrBlank() || !it.text.isNullOrBlank()) && it.postedAt >= since }
        val featuresById = classifierDataRepository.getFeatures(filtered.map { it.id })
        filtered.map { enricher.toListItem(it, ctx, featuresById[it.id]) }
    }
        .stateInLoadable(viewModelScope)

    /** Главный экран — как [enrichedRecentNotifications], но всегда (независимо от тумблера
     * «Обработка правил») скрывает уведомления от приложений из белого и чёрного списков
     * (см. [NotificationEntity.isWhitelisted]/[NotificationEntity.isBlacklisted]): они всё равно
     * сохранены в БД и видны в «Истории», просто не показаны здесь. */
    val notifications: StateFlow<LoadState<List<NotificationListItem>>> = enrichedRecentNotifications
        .map { state ->
            state.map { items -> items.filterNot { it.notification.isWhitelisted || it.notification.isBlacklisted } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    /** Экран «Отладка» показывает тот же список, что и главный экран, но без фильтра по правилам —
     * такие уведомления здесь видны всегда, независимо от тумблера «Обработка правил». */
    val debugNotifications: StateFlow<LoadState<List<NotificationListItem>>> = enrichedRecentNotifications

    private val historyFilter = MutableStateFlow(HistoryFilter())

    /** Есть ли вообще уведомления в истории (без учёта фильтров по пакету/тексту) — `null`, пока
     * ответ БД ещё не пришёл. [NotificationHistoryScreen] использует это, чтобы сразу решить,
     * показывать строку фильтра или заглушку, не дожидаясь состояния пейджинга (иначе фильтр на
     * миг показывается и тут же сменяется заглушкой). */
    val hasHistory: StateFlow<Boolean?> = processingStateStore.processRuleNotifications
        .flatMapLatest { showRuleNotifications -> repository.observeHasHistory(showRuleNotifications) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Постраничная версия [notifications] для экрана «История оповещений» — в отличие от него,
     * не грузит весь `notifications` в память (история копится бесконечно), фильтрация по
     * пакету/тексту уходит в SQL через [NotificationRepository.pagingSource].
     */
    val historyItems: Flow<PagingData<NotificationListItem>> =
        combine(historyFilter, enrichmentContext, processingStateStore.processRuleNotifications) { filter, ctx, showRuleNotifications ->
            Triple(filter, ctx, showRuleNotifications)
        }
            .flatMapLatest { (filter, ctx, showRuleNotifications) ->
                Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                    repository.pagingSource(filter.packageName, filter.query?.trim()?.ifBlank { null }, showRuleNotifications)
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

    private val favoritesFilter = MutableStateFlow(HistoryFilter())

    /** Есть ли вообще избранные уведомления (без учёта фильтров) — `null`, пока ответ БД ещё не
     * пришёл. [FavoritesScreen] использует это, чтобы сразу решить, показывать строку фильтра или
     * заглушку, не дожидаясь состояния пейджинга (иначе фильтр на миг показывается и тут же
     * сменяется заглушкой). */
    val hasFavorites: StateFlow<Boolean?> = repository.observeHasFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Постраничная версия [notifications] для экрана «Избранное» — те же фильтры по
     * пакету/тексту, что и [historyItems], но источник — [NotificationRepository.pagingSourceFavorites]. */
    val favoriteItems: Flow<PagingData<NotificationListItem>> =
        combine(favoritesFilter, enrichmentContext) { filter, ctx -> filter to ctx }
            .flatMapLatest { (filter, ctx) ->
                Pager(PagingConfig(pageSize = 40, enablePlaceholders = false)) {
                    repository.pagingSourceFavorites(filter.packageName, filter.query?.trim()?.ifBlank { null })
                }.flow.map { pagingData -> pagingData.map { entity -> enricher.toListItem(entity, ctx) } }
            }
            .cachedIn(viewModelScope)

    fun setFavoritesQuery(query: String) {
        favoritesFilter.value = favoritesFilter.value.copy(query = query)
    }

    fun setFavoritesPackage(packageName: String?) {
        favoritesFilter.value = favoritesFilter.value.copy(packageName = packageName)
    }

    fun addToFavorites(item: NotificationListItem) {
        viewModelScope.launch { repository.setFavorite(item.notification.id, true) }
    }

    fun removeFromFavorites(item: NotificationListItem) {
        viewModelScope.launch { repository.setFavorite(item.notification.id, false) }
    }

    /**
     * На первом прочтении LOW/IMPORTANT-уведомления внутри приложения (не через клик в шторке —
     * тот уже даёт полноценный [com.hushbox.app.data.local.NotificationEventType.OPENED]) заодно
     * применяет слабый implicit-сигнал — см. [ClassifierFeedbackUseCase.markReadWithFeedback]. Гейт
     * по `!item.notification.isRead` не даёт повторному прочтению одной и той же карточки снова
     * и снова давить на affinity.
     */
    fun markRead(item: NotificationListItem) {
        viewModelScope.launch {
            val priority = item.priority
            if (!item.notification.isRead && (priority == Priority.LOW || priority == Priority.IMPORTANT)) {
                classifierFeedback.markReadWithFeedback(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
            } else {
                repository.markRead(item.notification.id)
            }
        }
    }

    /**
     * Как [markRead], но массово: те же новые (ещё не прочитанные) уведомления вкладки получают тот же
     * implicit-сигнал через [ClassifierFeedbackUseCase.markReadWithFeedback] — считаем, что пользователь,
     * нажимая "Пометить все как прочитанные", подтверждает выбор приложения по каждому из них, так же
     * как и при ручном клике в отдельное уведомление.
     */
    fun markAllRead(priority: Priority) {
        val items = notifications.value.valueOrNull().orEmpty().filter { it.priority == priority && !it.notification.isRead }
        if (items.isEmpty()) return
        viewModelScope.launch {
            val timestamp = System.currentTimeMillis()
            items.forEach { item ->
                classifierFeedback.markReadWithFeedback(item.notification.id, item.notification.packageName, priority, timestamp)
            }
        }
    }

    /** Кэшированный `contentIntent` этого показа уведомления (см. [NotificationActionCache]) — `null`,
     *  если процесс перезапускался с момента постановки или прошло больше 24 часов; в этом случае
     *  пункт меню "Открыть приложение" сразу делает generic-запуск приложения. */
    fun contentIntentFor(item: NotificationListItem): PendingIntent? =
        actionCache.contentIntent(item.notification.notificationKey)

    fun delete(item: NotificationListItem) {
        viewModelScope.launch { repository.delete(item.notification.id) }
    }

    fun correctPriority(item: NotificationListItem, priority: Priority) {
        viewModelScope.launch {
            classifierFeedback.correctPriority(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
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
            classifierFeedback.revertCorrection(item.notification.id, item.notification.packageName, correctedPriority, System.currentTimeMillis())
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
