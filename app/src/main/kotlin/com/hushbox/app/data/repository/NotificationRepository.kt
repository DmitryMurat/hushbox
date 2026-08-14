package com.hushbox.app.data.repository

import androidx.paging.PagingSource
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.LastReasonRow
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Данные о самих уведомлениях и пайплайне их классификации (признаки, affinity, веса
 * онлайн-классификатора). Прочие доменные области, которые раньше жили здесь же, вынесены в
 * отдельные репозитории — см. [com.hushbox.app.data.repository.AppRuleRepository] (правила приоритета
 * по пакету(+каналу), включая закреплённый пользователем приоритет — см. [AppRuleEntity][com.hushbox.app.data.local.AppRuleEntity])
 * и [com.hushbox.app.data.repository.CriticalPackageRepository] (жёсткий CRITICAL-оверрайд по пакету).
 */
interface NotificationRepository {
    fun observeAll(): Flow<List<NotificationEntity>>

    /** Постраничный источник для «Истории оповещений» — см. [com.hushbox.app.data.local.NotificationDao.pagingSource]. */
    fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationEntity>

    /** Есть ли вообще уведомления в истории — см. [com.hushbox.app.data.local.NotificationDao.observeHasHistory]. */
    fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean>
    fun observeDistinctPackages(): Flow<List<String>>

    suspend fun upsert(entity: NotificationEntity): Long

    /** Сохраняет вес классификатора на момент постановки уведомления (см. [NotificationEntity.score]). */
    suspend fun updateScore(notificationId: Long, score: Double?)
    suspend fun recordEvent(event: NotificationEventEntity)

    /** Записывает событие по системному ключу уведомления; не создаёт запись, если она неизвестна. */
    suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long, reasonCode: Int? = null)

    /** Последний removal-reason на уведомление — источник для отображения системной причины
     * удаления на экране отладки (см. [com.hushbox.app.data.local.NotificationEventDao.observeLastReasonByNotificationId]). */
    fun observeLastReasons(): Flow<List<LastReasonRow>>

    suspend fun saveFeatures(entity: NotificationFeatureEntity)
    suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity?

    /** Batch-версия [getFeatures] — избегает N+1 запросов при обогащении списка уведомлений. */
    suspend fun getFeatures(notificationIds: List<Long>): Map<Long, NotificationFeatureEntity>
    suspend fun getAffinity(packageName: String, channelId: String): AppAffinityEntity?
    fun observeAffinities(): Flow<List<AppAffinityEntity>>
    suspend fun getWeights(): ClassifierWeightsEntity
    suspend fun saveWeights(entity: ClassifierWeightsEntity)

    /** Персонализированные веса конкретной пары пакет+канал (см. [ClassifierWeightsPairEntity]) —
     *  `null`, если пара ещё не участвовала в обучении (см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]). */
    suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity?

    /** Все пары сразу — для обогащения списка уведомлений, по аналогии с [observeAffinities]. */
    fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>>
    suspend fun markRead(notificationId: Long)
    suspend fun markRead(notificationIds: List<Long>)

    /**
     * Как [markRead], но также применяет слабый implicit-сигнал, если [priority] — LOW или
     * IMPORTANT: уведомление прочитано внутри приложения (не через шторку) и оставлено в той же
     * панели — значит, пользователь скорее согласен с текущей классификацией, чем нет. Двигает
     * только [AppAffinityDao] этой пары приложение+канал (через [ClassifierFeedbackUseCase] с
     * `updateWeights = false`) — сигнал слишком неоднозначный (может означать и "согласен с
     * фильтром", и "просто проверяю, не пропустил ли что-то"), чтобы двигать общие веса
     * классификатора наравне с явной коррекцией или реальным кликом/свайпом в шторке. Вызывающий
     * должен сам гарантировать, что это первый переход `isRead: false → true` для уведомления —
     * см. [com.hushbox.app.ui.NotificationFeedViewModel.markRead].
     */
    suspend fun markReadWithFeedback(notificationId: Long, packageName: String, priority: Priority, timestamp: Long)
    suspend fun delete(notificationId: Long)

    /**
     * Ручная коррекция классификации конкретного оповещения (перенос между "важное"/"обычное").
     * В отличие от правила по пакету(+каналу) целиком (см. AppRuleRepository), действует
     * только на это оповещение, но также делает один шаг SGD на его признаках — так похожие будущие
     * оповещения классифицируются иначе. Заодно обновляет affinity связки приложение+канал
     * ([AppAffinityDao.incrementOpen]/[incrementDismiss]) — тем же путём, что и реальные open/dismiss
     * (см. [recordEventForKey]), так что ручной перенос учится наравне с ними.
     */
    suspend fun correctPriority(notificationId: Long, packageName: String, priority: Priority, timestamp: Long)

    /**
     * Отменяет ручную коррекцию, сделанную [correctPriority]: снимает флаг [NotificationEntity.correctedPriority]
     * (оповещение возвращается в панель, куда его определил бы классификатор без коррекции) и делает обратный
     * шаг SGD — с той же величиной, но противоположным знаком ошибки, — на текущих весах, чтобы компенсировать
     * влияние коррекции на будущую классификацию. Так как SGD не обратим точно, это приближённая компенсация,
     * а не восстановление весов "как будто коррекции не было". Аналогично откатывает и affinity связки
     * приложение+канал через [AppAffinityDao.decrementOpen]/[decrementDismiss].
     */
    suspend fun revertCorrection(notificationId: Long, packageName: String, correctedPriority: Priority, timestamp: Long)

    /**
     * Полная очистка экрана «Настройки»: удаляет все обработанные уведомления вместе с их
     * признаками/историей событий и сбрасывает персонализацию классификатора (affinity по
     * приложениям, веса) к дефолтным значениям Фазы 2. Не трогает правила из `AppRuleRepository` —
     * закреплённые пользователем приоритеты приложений это ручные правила, а не выученное состояние.
     */
    suspend fun clearAllData()

    /**
     * Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]): удаляет
     * уведомления старше [thresholdMillis] вместе с их признаками/историей событий (каскадно,
     * см. [com.hushbox.app.data.local.NotificationDao.deleteOlderThan]). Возвращает число удалённых строк.
     */
    suspend fun pruneOlderThan(thresholdMillis: Long): Int

    /** Постраничный источник для экрана «Избранное» — см. [com.hushbox.app.data.local.NotificationDao.pagingSourceFavorites]. */
    fun pagingSourceFavorites(packageName: String?, query: String?): PagingSource<Int, NotificationEntity>

    /** Помечает/снимает пометку «избранное» у уведомления (см. [NotificationEntity.isFavorite]). */
    suspend fun setFavorite(id: Long, favorite: Boolean)

    /** Есть ли вообще избранные уведомления — см. [com.hushbox.app.data.local.NotificationDao.observeHasFavorites]. */
    fun observeHasFavorites(): Flow<Boolean>
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
    private val notificationEventDao: NotificationEventDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
    private val classifierFeedback: ClassifierFeedbackUseCase,
) : NotificationRepository {

    companion object {
        /** Втрое слабее полноценного события ([ClassifierFeedbackUseCase] по умолчанию `1.0`) —
         *  см. [markReadWithFeedback]. */
        private const val READ_WHILE_FILTERED_MAGNITUDE = 0.3

        /** Втрое сильнее полноценного шага SGD ([ClassifierFeedbackUseCase] по умолчанию `1.0`) —
         *  явная ручная коррекция категории пользователем однозначнее implicit open/dismiss,
         *  см. [correctPriority] и [revertCorrection]. */
        private const val CORRECTION_WEIGHT_MULTIPLIER = 3.0
    }

    override fun observeAll(): Flow<List<NotificationEntity>> = notificationDao.observeAll()

    override fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationEntity> =
        notificationDao.pagingSource(packageName, query, showRuleNotifications)

    override fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean> =
        notificationDao.observeHasHistory(showRuleNotifications)

    override fun observeDistinctPackages(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override fun pagingSourceFavorites(packageName: String?, query: String?): PagingSource<Int, NotificationEntity> =
        notificationDao.pagingSourceFavorites(packageName, query)

    override suspend fun setFavorite(id: Long, favorite: Boolean) = notificationDao.setFavorite(id, favorite)

    override fun observeHasFavorites(): Flow<Boolean> = notificationDao.observeHasFavorites()

    override suspend fun upsert(entity: NotificationEntity): Long = notificationDao.upsert(entity)

    override suspend fun updateScore(notificationId: Long, score: Double?) = notificationDao.updateScore(notificationId, score)

    override suspend fun recordEvent(event: NotificationEventEntity) = notificationEventDao.insert(event)

    override fun observeLastReasons(): Flow<List<LastReasonRow>> = notificationEventDao.observeLastReasonByNotificationId()

    override suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long, reasonCode: Int?) {
        val notificationId = notificationDao.findIdByKey(notificationKey) ?: return
        notificationEventDao.insert(
            NotificationEventEntity(
                notificationId = notificationId,
                eventType = eventType,
                timestamp = timestamp,
                reasonCode = reasonCode,
            ),
        )

        val label = when (eventType) {
            NotificationEventType.OPENED -> 1
            NotificationEventType.DISMISSED -> 0
            else -> return
        }

        val packageName = notificationDao.findPackageNameByKey(notificationKey) ?: return
        val features = notificationFeatureDao.findFor(notificationId)
        classifierFeedback.apply(packageName, features, affinityLabel = label, sgdLabel = label, timestamp = timestamp)
    }

    override suspend fun saveFeatures(entity: NotificationFeatureEntity) = notificationFeatureDao.upsert(entity)

    override suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity? =
        notificationFeatureDao.findFor(notificationId)

    override suspend fun getFeatures(notificationIds: List<Long>): Map<Long, NotificationFeatureEntity> =
        notificationFeatureDao.findFor(notificationIds).associateBy { it.notificationId }

    override suspend fun getAffinity(packageName: String, channelId: String): AppAffinityEntity? =
        appAffinityDao.find(packageName, channelId)

    override fun observeAffinities(): Flow<List<AppAffinityEntity>> = appAffinityDao.observeAll()

    override suspend fun getWeights(): ClassifierWeightsEntity = classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT

    override suspend fun saveWeights(entity: ClassifierWeightsEntity) = classifierWeightsDao.upsert(entity)

    override suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity? =
        classifierWeightsPairDao.get(packageName, channelId)

    override fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>> = classifierWeightsPairDao.observeAll()

    override suspend fun markRead(notificationId: Long) = notificationDao.markRead(notificationId)
    override suspend fun markRead(notificationIds: List<Long>) = notificationDao.markRead(notificationIds)

    override suspend fun markReadWithFeedback(notificationId: Long, packageName: String, priority: Priority, timestamp: Long) {
        notificationDao.markRead(notificationId)
        val (eventType, affinityLabel) = when (priority) {
            Priority.LOW -> NotificationEventType.READ_HIDDEN to 0
            Priority.IMPORTANT -> NotificationEventType.READ_IMPORTANT to 1
            Priority.CRITICAL, Priority.SYSTEM -> return
        }
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
        )

        val features = notificationFeatureDao.findFor(notificationId) ?: return
        classifierFeedback.apply(
            packageName,
            features,
            affinityLabel = affinityLabel,
            sgdLabel = affinityLabel,
            timestamp = timestamp,
            magnitude = READ_WHILE_FILTERED_MAGNITUDE,
            updateWeights = false,
        )
    }

    override suspend fun delete(notificationId: Long) = notificationDao.delete(notificationId)

    override suspend fun correctPriority(notificationId: Long, packageName: String, priority: Priority, timestamp: Long) {
        notificationDao.updateCorrectedPriority(notificationId, priority)
        val eventType = if (priority == Priority.IMPORTANT) NotificationEventType.MARKED_IMPORTANT else NotificationEventType.MARKED_NORMAL
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
        )

        // Та же affinity, что и для реальных open/dismiss (см. recordEventForKey), но SGD-шаг
        // втрое сильнее — явная коррекция однозначнее implicit-сигнала, см. CORRECTION_WEIGHT_MULTIPLIER.
        val label = if (priority == Priority.IMPORTANT) 1 else 0
        val features = notificationFeatureDao.findFor(notificationId) ?: return
        classifierFeedback.apply(
            packageName,
            features,
            affinityLabel = label,
            sgdLabel = label,
            timestamp = timestamp,
            weightMultiplier = CORRECTION_WEIGHT_MULTIPLIER,
        )
    }

    override suspend fun revertCorrection(notificationId: Long, packageName: String, correctedPriority: Priority, timestamp: Long) {
        notificationDao.clearCorrectedPriority(notificationId)
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = NotificationEventType.CORRECTION_REVERTED, timestamp = timestamp),
        )

        // Обратный шаг SGD с противоположным label на текущих весах — см. комментарий к интерфейсному методу.
        val originalLabel = if (correctedPriority == Priority.IMPORTANT) 1 else 0
        val sgdLabel = 1 - originalLabel
        val features = notificationFeatureDao.findFor(notificationId) ?: return
        // Компенсируем increment, сделанный в correctPriority, — той же связкой, но в обратную сторону,
        // с тем же усиленным weightMultiplier, чтобы обратный шаг оставался симметричным по силе прямому.
        classifierFeedback.apply(
            packageName,
            features,
            affinityLabel = originalLabel,
            sgdLabel = sgdLabel,
            timestamp = timestamp,
            revert = true,
            weightMultiplier = CORRECTION_WEIGHT_MULTIPLIER,
        )
    }

    override suspend fun clearAllData() {
        notificationDao.deleteAll()
        notificationFeatureDao.deleteAll()
        notificationEventDao.deleteAll()
        appAffinityDao.deleteAll()
        classifierWeightsDao.upsert(ClassifierWeightsEntity.DEFAULT)
        classifierWeightsPairDao.deleteAll()
    }

    override suspend fun pruneOlderThan(thresholdMillis: Long): Int = notificationDao.deleteOlderThan(thresholdMillis)
}
