package com.hushbox.app.data.repository

import androidx.paging.PagingSource
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.AppSettingsDao
import com.hushbox.app.data.local.AppSettingsEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.notification.NotificationFeatureVector
import com.hushbox.app.notification.OnlineLogisticRegression
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

interface NotificationRepository {
    fun observeAll(): Flow<List<NotificationEntity>>

    /** Постраничный источник для «Истории оповещений» — см. [com.hushbox.app.data.local.NotificationDao.pagingSource]. */
    fun pagingSource(packageName: String?, query: String?): PagingSource<Int, NotificationEntity>
    fun observeDistinctPackages(): Flow<List<String>>

    suspend fun upsert(entity: NotificationEntity): Long

    /** Сохраняет вес классификатора на момент постановки уведомления (см. [NotificationEntity.score]). */
    suspend fun updateScore(notificationId: Long, score: Double?)
    suspend fun recordEvent(event: NotificationEventEntity)

    /** Записывает событие по системному ключу уведомления; не создаёт запись, если она неизвестна. */
    suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long, reasonCode: Int? = null)

    /** Все события — источник для отображения системной причины удаления на экране отладки. */
    fun observeEvents(): Flow<List<NotificationEventEntity>>

    suspend fun saveFeatures(entity: NotificationFeatureEntity)
    suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity?

    /** Batch-версия [getFeatures] — избегает N+1 запросов при обогащении списка уведомлений. */
    suspend fun getFeatures(notificationIds: List<Long>): Map<Long, NotificationFeatureEntity>
    suspend fun getAffinity(packageName: String, channelId: String): AppAffinityEntity?
    fun observeAffinities(): Flow<List<AppAffinityEntity>>
    suspend fun getWeights(): ClassifierWeightsEntity
    suspend fun saveWeights(entity: ClassifierWeightsEntity)
    suspend fun markRead(notificationId: Long)
    suspend fun markRead(notificationIds: List<Long>)
    suspend fun delete(notificationId: Long)

    suspend fun getPinnedPriority(packageName: String): Priority?
    suspend fun setPinnedPriority(packageName: String, priority: Priority, timestamp: Long)
    suspend fun clearPinnedPriority(packageName: String)
    fun observeAppSettings(): Flow<List<AppSettingsEntity>>

    /** Жёсткий CRITICAL-оверрайд по пакету (часы/календари/SMS) — см. [CriticalPackageEntity]. */
    suspend fun isCriticalPackage(packageName: String?): Boolean
    fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>>

    /** Whitelist-правила «показывать всегда» по паре пакет+канал — см. [AppRuleEntity]. */
    fun observeRules(): Flow<List<AppRuleEntity>>
    suspend fun upsertRule(entity: AppRuleEntity)
    suspend fun deleteRule(packageName: String, channelId: String)
    suspend fun setRuleEnabled(packageName: String, channelId: String, enabled: Boolean)

    /** Совпадает ли (packageName, channelId) с включённым правилом — точным каналом либо «Все каналы». */
    suspend fun matchesEnabledRule(packageName: String?, channelId: String?): Boolean

    /** Уникальные пакеты, уже встречавшиеся в истории оповещений — источник для выбора приложения в форме правила. */
    fun observeDistinctPackagesForRules(): Flow<List<String>>

    /** Уникальные каналы данного пакета, уже встречавшиеся в истории оповещений — источник для выбора канала в форме правила. */
    suspend fun getChannelsSeenFor(packageName: String): List<String>

    /**
     * Ручная коррекция классификации конкретного оповещения (перенос между "важное"/"обычное").
     * В отличие от [setPinnedPriority] (весь пакет), действует только на это оповещение, но также
     * делает один шаг SGD на его признаках — так похожие будущие оповещения классифицируются иначе.
     * Заодно обновляет affinity связки приложение+канал ([AppAffinityDao.incrementOpen]/[incrementDismiss]) —
     * тем же путём, что и реальные open/dismiss (см. [recordEventForKey]), так что ручной перенос учится наравне с ними.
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
     * приложениям, веса) к дефолтным значениям Фазы 2. Не трогает [AppSettingsEntity] — закреплённые
     * пользователем приоритеты приложений это ручные правила, а не выученное состояние.
     */
    suspend fun clearAllData()
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
    private val notificationEventDao: NotificationEventDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val appSettingsDao: AppSettingsDao,
    private val criticalPackageDao: CriticalPackageDao,
    private val appRuleDao: AppRuleDao,
) : NotificationRepository {

    override fun observeAll(): Flow<List<NotificationEntity>> = notificationDao.observeAll()

    override fun pagingSource(packageName: String?, query: String?): PagingSource<Int, NotificationEntity> =
        notificationDao.pagingSource(packageName, query)

    override fun observeDistinctPackages(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun upsert(entity: NotificationEntity): Long = notificationDao.upsert(entity)

    override suspend fun updateScore(notificationId: Long, score: Double?) = notificationDao.updateScore(notificationId, score)

    override suspend fun recordEvent(event: NotificationEventEntity) = notificationEventDao.insert(event)

    override fun observeEvents(): Flow<List<NotificationEventEntity>> = notificationEventDao.observeAll()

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
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        if (label == 1) appAffinityDao.incrementOpen(packageName, channelId, timestamp) else appAffinityDao.incrementDismiss(packageName, channelId, timestamp)

        // Онлайн-обучение (Фаза 3): один шаг SGD на признаках этого уведомления — только если они есть.
        if (features == null) return
        val affinity = appAffinityDao.find(packageName, channelId)
        val vector = NotificationFeatureVector.from(features, affinity?.score, affinity?.dismissals ?: 0)
        val updatedWeights = OnlineLogisticRegression.update(vector, getWeights(), label, timestamp)
        saveWeights(updatedWeights)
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

    override suspend fun markRead(notificationId: Long) = notificationDao.markRead(notificationId)
    override suspend fun markRead(notificationIds: List<Long>) = notificationDao.markRead(notificationIds)

    override suspend fun delete(notificationId: Long) = notificationDao.delete(notificationId)

    override suspend fun getPinnedPriority(packageName: String): Priority? =
        appSettingsDao.find(packageName)?.pinnedPriority

    override suspend fun setPinnedPriority(packageName: String, priority: Priority, timestamp: Long) =
        appSettingsDao.upsert(AppSettingsEntity(packageName = packageName, pinnedPriority = priority, updatedAt = timestamp))

    override suspend fun clearPinnedPriority(packageName: String) = appSettingsDao.clear(packageName)

    override fun observeAppSettings(): Flow<List<AppSettingsEntity>> = appSettingsDao.observeAll()

    override suspend fun isCriticalPackage(packageName: String?): Boolean =
        packageName != null && criticalPackageDao.contains(packageName)

    override fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>> = criticalPackageDao.observeAll()

    override fun observeRules(): Flow<List<AppRuleEntity>> = appRuleDao.observeAll()

    override suspend fun upsertRule(entity: AppRuleEntity) = appRuleDao.upsert(entity)

    override suspend fun deleteRule(packageName: String, channelId: String) = appRuleDao.delete(packageName, channelId)

    override suspend fun setRuleEnabled(packageName: String, channelId: String, enabled: Boolean) =
        appRuleDao.setEnabled(packageName, channelId, enabled)

    override suspend fun matchesEnabledRule(packageName: String?, channelId: String?): Boolean =
        packageName != null && appRuleDao.matchesEnabled(packageName, channelId ?: AppRuleEntity.ALL_CHANNELS_ID)

    override fun observeDistinctPackagesForRules(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override suspend fun getChannelsSeenFor(packageName: String): List<String> =
        notificationFeatureDao.findDistinctChannelsForPackage(packageName)

    override suspend fun correctPriority(notificationId: Long, packageName: String, priority: Priority, timestamp: Long) {
        notificationDao.updateCorrectedPriority(notificationId, priority)
        val eventType = if (priority == Priority.IMPORTANT) NotificationEventType.MARKED_IMPORTANT else NotificationEventType.MARKED_NORMAL
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
        )

        // Тот же SGD-шаг, что и для реальных open/dismiss (см. recordEventForKey) — коррекция
        // тоже должна влиять на классификацию похожих будущих оповещений, а не только этого одного.
        val label = if (priority == Priority.IMPORTANT) 1 else 0
        val features = notificationFeatureDao.findFor(notificationId) ?: return
        val channelId = features.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        // Affinity связки приложение+канал обновляем тем же путём, что и реальные open/dismiss.
        if (label == 1) appAffinityDao.incrementOpen(packageName, channelId, timestamp) else appAffinityDao.incrementDismiss(packageName, channelId, timestamp)
        val affinity = appAffinityDao.find(packageName, channelId)
        val vector = NotificationFeatureVector.from(features, affinity?.score, affinity?.dismissals ?: 0)
        val updatedWeights = OnlineLogisticRegression.update(vector, getWeights(), label, timestamp)
        saveWeights(updatedWeights)
    }

    override suspend fun revertCorrection(notificationId: Long, packageName: String, correctedPriority: Priority, timestamp: Long) {
        notificationDao.clearCorrectedPriority(notificationId)
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = NotificationEventType.CORRECTION_REVERTED, timestamp = timestamp),
        )

        // Обратный шаг SGD с противоположным label на текущих весах — см. комментарий к интерфейсному методу.
        val label = if (correctedPriority == Priority.IMPORTANT) 0 else 1
        val features = notificationFeatureDao.findFor(notificationId) ?: return
        val channelId = features.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        // Компенсируем increment, сделанный в correctPriority, — той же связкой, но в обратную сторону.
        if (correctedPriority == Priority.IMPORTANT) appAffinityDao.decrementOpen(packageName, channelId, timestamp) else appAffinityDao.decrementDismiss(packageName, channelId, timestamp)
        val affinity = appAffinityDao.find(packageName, channelId)
        val vector = NotificationFeatureVector.from(features, affinity?.score, affinity?.dismissals ?: 0)
        val updatedWeights = OnlineLogisticRegression.update(vector, getWeights(), label, timestamp)
        saveWeights(updatedWeights)
    }

    override suspend fun clearAllData() {
        notificationDao.deleteAll()
        notificationFeatureDao.deleteAll()
        notificationEventDao.deleteAll()
        appAffinityDao.deleteAll()
        classifierWeightsDao.upsert(ClassifierWeightsEntity.DEFAULT)
    }
}
