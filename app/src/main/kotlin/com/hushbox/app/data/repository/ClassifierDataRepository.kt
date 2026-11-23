package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityDao
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.SenderAffinityDao
import com.hushbox.app.data.local.SenderAffinityEntity
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.TemplateNotificationRow
import com.hushbox.app.data.local.TemplateUniquenessCounts
import com.hushbox.app.notification.HideDecisionCache
import com.hushbox.app.notification.HideDecisionCacheInvalidator
import com.hushbox.app.notification.NoOpOngoingSnoozeChannels
import com.hushbox.app.notification.OngoingSnoozeChannels
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Данные пайплайна классификации: признаки уведомлений, affinity связки приложение+канал, веса
 * онлайн-классификатора (общие и персонализированные по паре). Обучение на этих данных — отдельная
 * ответственность, см. [com.hushbox.app.notification.ClassifierFeedbackUseCase].
 */
interface ClassifierDataRepository {
    suspend fun saveFeatures(entity: NotificationFeatureEntity)
    suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity?

    /** Batch-версия [getFeatures] — избегает N+1 запросов при обогащении списка уведомлений. */
    suspend fun getFeatures(notificationIds: List<Long>): Map<Long, NotificationFeatureEntity>
    suspend fun getAffinity(packageName: String, channelId: String): AppAffinityEntity?
    fun observeAffinities(): Flow<List<AppAffinityEntity>>

    /**
     * Прогрев weights + всех строк affinity в RAM до первых posted decide —
     * чтобы miss-путь до cancel не ждал первый SQLCipher round-trip.
     */
    suspend fun warmCachesForPostedDecide()

    /** [com.hushbox.app.notification.AffinityDecay]-инкремент "открыто" для пары (см.
     *  [com.hushbox.app.data.local.AppAffinityDao.incrementOpen]) — единственный писатель этой
     *  таблицы, см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]. */
    suspend fun incrementAffinityOpen(packageName: String, channelId: String, timestamp: Long, magnitude: Double = 1.0)

    /** Симметрично [incrementAffinityOpen] для "скрыто/отклонено". */
    suspend fun incrementAffinityDismiss(packageName: String, channelId: String, timestamp: Long, magnitude: Double = 1.0)

    /** Точечная запись строки affinity как есть (в отличие от [incrementAffinityOpen]/[incrementAffinityDismiss],
     *  без инкремента и распада) — используется только для восстановления точного снимка при откате
     *  ручной коррекции, см. [com.hushbox.app.notification.ClassifierFeedbackUseCase.revertCorrection]. */
    suspend fun saveAffinity(entity: AppAffinityEntity)

    /** Удаляет строку affinity этой пары целиком (а не обнуляет) — используется при откате коррекции
     *  для пары, у которой до коррекции строки не было вовсе. */
    suspend fun deleteAffinityFor(packageName: String, channelId: String)

    suspend fun getContentAffinity(packageName: String, channelId: String, templateId: String): ContentAffinityEntity?
    fun observeContentAffinities(): Flow<List<ContentAffinityEntity>>
    suspend fun incrementContentAffinityOpen(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    )
    suspend fun incrementContentAffinityDismiss(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    )
    suspend fun saveContentAffinity(entity: ContentAffinityEntity)
    suspend fun deleteContentAffinityFor(packageName: String, channelId: String, templateId: String)

    suspend fun getSenderAffinity(packageName: String, channelId: String, senderId: String): SenderAffinityEntity?
    fun observeSenderAffinities(): Flow<List<SenderAffinityEntity>>
    suspend fun incrementSenderAffinityOpen(
        packageName: String,
        channelId: String,
        senderId: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    )
    suspend fun incrementSenderAffinityDismiss(
        packageName: String,
        channelId: String,
        senderId: String,
        timestamp: Long,
        magnitude: Double = 1.0,
    )
    suspend fun saveSenderAffinity(entity: SenderAffinityEntity)
    suspend fun deleteSenderAffinityFor(packageName: String, channelId: String, senderId: String)

    /** Сколько карточек пары пакет+канал имеют этот [templateId] (включая текущую). */
    suspend fun countByTemplate(packageName: String, channelId: String, templateId: String): Int

    /** Как [countByTemplate], но только в окне ретеншна с [sincePostedAt]. */
    suspend fun countByTemplateSince(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
    ): Int

    /** Всего уведомлений пары и сколько различных templateId — для [com.hushbox.app.notification.ContentTemplatePolicy]. */
    suspend fun templateUniqueness(packageName: String, channelId: String): TemplateUniquenessCounts

    /** Как [templateUniqueness], но только в окне с [sincePostedAt]. */
    suspend fun templateUniquenessSince(packageName: String, channelId: String, sincePostedAt: Long): TemplateUniquenessCounts

    /** Как [countByTemplateSince], scoped по отправителю SMS ([senderId] = title). */
    suspend fun countByTemplateSinceForSender(
        packageName: String,
        channelId: String,
        templateId: String,
        senderId: String,
        sincePostedAt: Long,
    ): Int

    /** Как [templateUniquenessSince], scoped по отправителю SMS. */
    suspend fun templateUniquenessSinceForSender(
        packageName: String,
        channelId: String,
        senderId: String,
        sincePostedAt: Long,
    ): TemplateUniquenessCounts

    /** Карточки с [templateId] в окне — для backfill шаблонной affinity. */
    suspend fun findTemplateNotificationsSince(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
    ): List<TemplateNotificationRow>

    /** Как [findTemplateNotificationsSince], scoped по отправителю SMS. */
    suspend fun findTemplateNotificationsSinceForSender(
        packageName: String,
        channelId: String,
        templateId: String,
        senderId: String,
        sincePostedAt: Long,
    ): List<TemplateNotificationRow>

    /** Обучающие события по id уведомлений — для backfill шаблонной affinity. */
    suspend fun findTrainingEventsForNotifications(notificationIds: List<Long>): List<NotificationEventEntity>

    suspend fun getWeights(): ClassifierWeightsEntity

    /** Как [getWeights], но без дефолт-фолбэка — `null` означает, что строки `classifier_weights`
     *  реально ещё нет, а не просто "веса не отличаются от дефолтных". Нужно для снимка состояния
     *  перед ручной коррекцией ([com.hushbox.app.notification.ClassifierAdjustmentSnapshot]) — откат
     *  должен уметь отличить "строки не было" от "были дефолтные значения". */
    suspend fun getRawWeights(): ClassifierWeightsEntity?
    suspend fun saveWeights(entity: ClassifierWeightsEntity)

    /** Наблюдение за общими весами — см. [NotificationEnricher.enrichmentContext]. */
    fun observeWeights(): Flow<ClassifierWeightsEntity>

    /** Персонализированные веса конкретной пары пакет+канал (см. [ClassifierWeightsPairEntity]) —
     *  `null`, если пара ещё не участвовала в обучении (см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]). */
    suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity?
    suspend fun savePairWeights(entity: ClassifierWeightsPairEntity)

    /** Удаляет персонализированные веса этой пары целиком — используется при откате коррекции для
     *  пары, которая до коррекции ещё не обучалась отдельно от общей модели. */
    suspend fun deletePairWeightsFor(packageName: String, channelId: String)

    /**
     * Полная замена таблицы pair-весов (см. [com.hushbox.app.data.repository.BackupRepository.applySnapshot]) —
     * удаляет все пары и чистит in-memory кэш. Не трогает affinity и общие веса — в отличие от
     * [clearAll], который сбрасывает персонализацию целиком.
     */
    suspend fun clearPairWeights()

    /**
     * Полная замена таблицы шаблонных affinity (см. [BackupRepository.applySnapshot]) —
     * удаляет все строки и чистит in-memory кэш.
     */
    suspend fun clearContentAffinities()

    /** Полная замена `app_affinity` при восстановлении бэкапа. */
    suspend fun clearAppAffinities()

    /** Полная замена `sender_affinity` при восстановлении бэкапа. */
    suspend fun clearSenderAffinities()

    /**
     * Ретеншн персонализации: удаляет affinity, pair-веса, content_affinity и sender_affinity с
     * `updatedAt` старше [thresholdMillis], плюс однособытийные шаблоны. Не трогает избранное.
     */
    suspend fun prunePersonalizationOlderThan(thresholdMillis: Long)

    /** Все пары сразу — для обогащения списка уведомлений, по аналогии с [observeAffinities]. */
    fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>>

    /**
     * Сбрасывает in-memory write-through кэш, чтобы следующее чтение пошло в БД. Нужно после
     * отката транзакции, внутри которой уже успел отработать write-through (см.
     * [com.hushbox.app.notification.ClassifierFeedbackUseCase.apply]).
     */
    fun invalidateCaches()

    /**
     * Полный сброс персонализации (см. [com.hushbox.app.data.repository.NotificationRepository.clearAllData]) —
     * удаляет всю affinity, content_affinity, sender_affinity и все pair-веса, общие веса возвращает к
     * [ClassifierWeightsEntity.DEFAULT]. Отдельный метод, а не построчный [deleteAffinityFor]/
     * [deletePairWeightsFor] по каждой известной паре: массовая очистка таблиц целиком, плюс сброс
     * кэша целиком, а не по ключам.
     */
    suspend fun clearAll()
}

/**
 * `weightsCache`/`affinityCache`/`pairWeightsCache`/`contentAffinityCache` — cache-aside с синхронным write-through, без
 * фоновой Flow-подписки: [getWeights]/[getPairWeights]/[getAffinity]/[getContentAffinity] сидят на пути
 * [com.hushbox.app.notification.HushboxNotificationListenerService.onNotificationPosted] до вызова
 * `cancelNotification()`, и раньше это было 3 отдельных suspend-запроса к Room на каждое
 * уведомление. Безопасно, потому что этот класс — единственный писатель `app_affinity`/
 * `content_affinity`/`classifier_weights`/`classifier_weights_pair` (см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]
 * и восстановление бэкапа, которые раньше писали эти таблицы напрямую через DAO, в обход
 * репозитория, — теперь оба переведены на методы этого интерфейса): каждый метод записи обновляет
 * кэш синхронно, той же suspend-функцией, что и сам DAO-вызов, поэтому "запись → немедленное
 * чтение" всегда видит свежие данные без гонки с фоновым подписчиком. `null`-значения (пары без
 * affinity/pair-весов) кэшируются как подтверждённое отсутствие ([CacheEntry] вместо голого `null`
 * в мапе) — иначе для новых/редко используемых пар (которых большинство) кэш не давал бы эффекта:
 * каждый промах читался бы из БД заново при каждом уведомлении.
 *
 * `affinityCache`/`pairWeightsCache`/`contentAffinityCache` — [ConcurrentHashMap], а не immutable `Map` за `@Volatile`-полем:
 * запись отдельного ключа через `map = map + (key to value)` небезопасна при двух конкурентных
 * записях (даже в РАЗНЫЕ ключи) — обе читают один и тот же старый снимок карты, и та запись, что
 * присваивает поле последней, стирает изменение другой (classic lost update). Точечный `map[key] =
 * value` на `ConcurrentHashMap` этой гонки не имеет: каждый ключ обновляется независимо от прочих.
 */
@Singleton
class ClassifierDataRepositoryImpl @Inject constructor(
    private val notificationFeatureDao: NotificationFeatureDao,
    private val notificationEventDao: NotificationEventDao,
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
    private val contentAffinityDao: ContentAffinityDao,
    private val senderAffinityDao: SenderAffinityDao,
    private val hideCacheInvalidator: HideDecisionCacheInvalidator =
        HideDecisionCacheInvalidator.forTests(HideDecisionCache()),
    private val ongoingSnoozeChannels: OngoingSnoozeChannels = NoOpOngoingSnoozeChannels,
) : ClassifierDataRepository {

    private data class AffinityKey(val packageName: String, val channelId: String)
    private data class ContentAffinityKey(val packageName: String, val channelId: String, val templateId: String)
    private data class SenderAffinityKey(val packageName: String, val channelId: String, val senderId: String)
    private class CacheEntry<T>(val value: T?)

    @Volatile private var weightsCache: ClassifierWeightsEntity? = null
    private val affinityCache = ConcurrentHashMap<AffinityKey, CacheEntry<AppAffinityEntity>>()
    private val pairWeightsCache = ConcurrentHashMap<AffinityKey, CacheEntry<ClassifierWeightsPairEntity>>()
    private val contentAffinityCache = ConcurrentHashMap<ContentAffinityKey, CacheEntry<ContentAffinityEntity>>()
    private val senderAffinityCache = ConcurrentHashMap<SenderAffinityKey, CacheEntry<SenderAffinityEntity>>()

    override suspend fun saveFeatures(entity: NotificationFeatureEntity) = notificationFeatureDao.upsert(entity)

    override suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity? =
        notificationFeatureDao.findFor(notificationId)

    override suspend fun getFeatures(notificationIds: List<Long>): Map<Long, NotificationFeatureEntity> =
        notificationFeatureDao.findFor(notificationIds).associateBy { it.notificationId }

    override suspend fun getAffinity(packageName: String, channelId: String): AppAffinityEntity? {
        val key = AffinityKey(packageName, channelId)
        affinityCache[key]?.let { return it.value }
        val fresh = appAffinityDao.find(packageName, channelId)
        affinityCache[key] = CacheEntry(fresh)
        return fresh
    }

    override fun observeAffinities(): Flow<List<AppAffinityEntity>> = appAffinityDao.observeAll()

    override suspend fun warmCachesForPostedDecide() {
        getWeights()
        for (row in appAffinityDao.observeAll().first()) {
            affinityCache[AffinityKey(row.packageName, row.channelId)] = CacheEntry(row)
        }
    }

    override suspend fun incrementAffinityOpen(packageName: String, channelId: String, timestamp: Long, magnitude: Double) {
        appAffinityDao.incrementOpen(packageName, channelId, timestamp, magnitude)
        refreshAffinityCache(packageName, channelId)
    }

    override suspend fun incrementAffinityDismiss(packageName: String, channelId: String, timestamp: Long, magnitude: Double) {
        appAffinityDao.incrementDismiss(packageName, channelId, timestamp, magnitude)
        refreshAffinityCache(packageName, channelId)
    }

    /** [incrementAffinityOpen]/[incrementAffinityDismiss] сами считают итоговые opens/dismissals
     *  внутри DAO-транзакции (распад + инкремент) — вместо дублирования этой арифметики здесь просто
     *  перечитываем свежую строку одним запросом и кладём в кэш. */
    private suspend fun refreshAffinityCache(packageName: String, channelId: String) {
        val key = AffinityKey(packageName, channelId)
        affinityCache[key] = CacheEntry(appAffinityDao.find(packageName, channelId))
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun saveAffinity(entity: AppAffinityEntity) {
        appAffinityDao.upsert(entity)
        affinityCache[AffinityKey(entity.packageName, entity.channelId)] = CacheEntry(entity)
        hideCacheInvalidator.invalidateFor(entity.packageName, entity.channelId)
    }

    override suspend fun deleteAffinityFor(packageName: String, channelId: String) {
        appAffinityDao.deleteFor(packageName, channelId)
        affinityCache[AffinityKey(packageName, channelId)] = CacheEntry(null)
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun getContentAffinity(packageName: String, channelId: String, templateId: String): ContentAffinityEntity? {
        val key = ContentAffinityKey(packageName, channelId, templateId)
        contentAffinityCache[key]?.let { return it.value }
        val fresh = contentAffinityDao.find(packageName, channelId, templateId)
        contentAffinityCache[key] = CacheEntry(fresh)
        return fresh
    }

    override fun observeContentAffinities(): Flow<List<ContentAffinityEntity>> = contentAffinityDao.observeAll()

    override suspend fun incrementContentAffinityOpen(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        timestamp: Long,
        magnitude: Double,
    ) {
        contentAffinityDao.incrementOpen(packageName, channelId, templateId, preview, timestamp, magnitude)
        refreshContentAffinityCache(packageName, channelId, templateId)
    }

    override suspend fun incrementContentAffinityDismiss(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        timestamp: Long,
        magnitude: Double,
    ) {
        contentAffinityDao.incrementDismiss(packageName, channelId, templateId, preview, timestamp, magnitude)
        refreshContentAffinityCache(packageName, channelId, templateId)
    }

    private suspend fun refreshContentAffinityCache(packageName: String, channelId: String, templateId: String) {
        val key = ContentAffinityKey(packageName, channelId, templateId)
        contentAffinityCache[key] = CacheEntry(contentAffinityDao.find(packageName, channelId, templateId))
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun saveContentAffinity(entity: ContentAffinityEntity) {
        contentAffinityDao.upsert(entity)
        contentAffinityCache[ContentAffinityKey(entity.packageName, entity.channelId, entity.templateId)] = CacheEntry(entity)
        hideCacheInvalidator.invalidateFor(entity.packageName, entity.channelId)
    }

    override suspend fun deleteContentAffinityFor(packageName: String, channelId: String, templateId: String) {
        contentAffinityDao.deleteFor(packageName, channelId, templateId)
        contentAffinityCache[ContentAffinityKey(packageName, channelId, templateId)] = CacheEntry(null)
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun getSenderAffinity(packageName: String, channelId: String, senderId: String): SenderAffinityEntity? {
        val key = SenderAffinityKey(packageName, channelId, senderId)
        senderAffinityCache[key]?.let { return it.value }
        val fresh = senderAffinityDao.find(packageName, channelId, senderId)
        senderAffinityCache[key] = CacheEntry(fresh)
        return fresh
    }

    override fun observeSenderAffinities(): Flow<List<SenderAffinityEntity>> = senderAffinityDao.observeAll()

    override suspend fun incrementSenderAffinityOpen(
        packageName: String,
        channelId: String,
        senderId: String,
        timestamp: Long,
        magnitude: Double,
    ) {
        senderAffinityDao.incrementOpen(packageName, channelId, senderId, timestamp, magnitude)
        refreshSenderAffinityCache(packageName, channelId, senderId)
    }

    override suspend fun incrementSenderAffinityDismiss(
        packageName: String,
        channelId: String,
        senderId: String,
        timestamp: Long,
        magnitude: Double,
    ) {
        senderAffinityDao.incrementDismiss(packageName, channelId, senderId, timestamp, magnitude)
        refreshSenderAffinityCache(packageName, channelId, senderId)
    }

    private suspend fun refreshSenderAffinityCache(packageName: String, channelId: String, senderId: String) {
        val key = SenderAffinityKey(packageName, channelId, senderId)
        senderAffinityCache[key] = CacheEntry(senderAffinityDao.find(packageName, channelId, senderId))
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun saveSenderAffinity(entity: SenderAffinityEntity) {
        senderAffinityDao.upsert(entity)
        senderAffinityCache[SenderAffinityKey(entity.packageName, entity.channelId, entity.senderId)] = CacheEntry(entity)
        hideCacheInvalidator.invalidateFor(entity.packageName, entity.channelId)
    }

    override suspend fun deleteSenderAffinityFor(packageName: String, channelId: String, senderId: String) {
        senderAffinityDao.deleteFor(packageName, channelId, senderId)
        senderAffinityCache[SenderAffinityKey(packageName, channelId, senderId)] = CacheEntry(null)
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun countByTemplate(packageName: String, channelId: String, templateId: String): Int =
        notificationFeatureDao.countByTemplate(packageName, channelId, templateId)

    override suspend fun templateUniqueness(packageName: String, channelId: String): TemplateUniquenessCounts =
        notificationFeatureDao.templateUniqueness(packageName, channelId)

    override suspend fun countByTemplateSince(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
    ): Int = notificationFeatureDao.countByTemplateSince(packageName, channelId, templateId, sincePostedAt)

    override suspend fun templateUniquenessSince(
        packageName: String,
        channelId: String,
        sincePostedAt: Long,
    ): TemplateUniquenessCounts = notificationFeatureDao.templateUniquenessSince(packageName, channelId, sincePostedAt)

    override suspend fun countByTemplateSinceForSender(
        packageName: String,
        channelId: String,
        templateId: String,
        senderId: String,
        sincePostedAt: Long,
    ): Int = notificationFeatureDao.countByTemplateSinceForSender(
        packageName, channelId, templateId, senderId, sincePostedAt,
    )

    override suspend fun templateUniquenessSinceForSender(
        packageName: String,
        channelId: String,
        senderId: String,
        sincePostedAt: Long,
    ): TemplateUniquenessCounts = notificationFeatureDao.templateUniquenessSinceForSender(
        packageName, channelId, senderId, sincePostedAt,
    )

    override suspend fun findTemplateNotificationsSince(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
    ): List<TemplateNotificationRow> =
        notificationFeatureDao.findTemplateNotificationsSince(packageName, channelId, templateId, sincePostedAt)

    override suspend fun findTemplateNotificationsSinceForSender(
        packageName: String,
        channelId: String,
        templateId: String,
        senderId: String,
        sincePostedAt: Long,
    ): List<TemplateNotificationRow> =
        notificationFeatureDao.findTemplateNotificationsSinceForSender(
            packageName, channelId, templateId, senderId, sincePostedAt,
        )

    override suspend fun findTrainingEventsForNotifications(notificationIds: List<Long>): List<NotificationEventEntity> =
        if (notificationIds.isEmpty()) emptyList() else notificationEventDao.findTrainingEventsFor(notificationIds)

    override suspend fun getWeights(): ClassifierWeightsEntity =
        weightsCache ?: (classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT).also { weightsCache = it }

    override suspend fun getRawWeights(): ClassifierWeightsEntity? =
        weightsCache ?: classifierWeightsDao.get()?.also { weightsCache = it }

    override suspend fun saveWeights(entity: ClassifierWeightsEntity) {
        classifierWeightsDao.upsert(entity)
        weightsCache = entity
        hideCacheInvalidator.invalidateAll()
    }

    override fun observeWeights(): Flow<ClassifierWeightsEntity> =
        classifierWeightsDao.observe().map { entity ->
            (entity ?: ClassifierWeightsEntity.DEFAULT).also { weightsCache = it }
        }

    override suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity? {
        val key = AffinityKey(packageName, channelId)
        pairWeightsCache[key]?.let { return it.value }
        val fresh = classifierWeightsPairDao.get(packageName, channelId)
        pairWeightsCache[key] = CacheEntry(fresh)
        return fresh
    }

    override suspend fun savePairWeights(entity: ClassifierWeightsPairEntity) {
        classifierWeightsPairDao.upsert(entity)
        pairWeightsCache[AffinityKey(entity.packageName, entity.channelId)] = CacheEntry(entity)
        hideCacheInvalidator.invalidateFor(entity.packageName, entity.channelId)
    }

    override suspend fun deletePairWeightsFor(packageName: String, channelId: String) {
        classifierWeightsPairDao.deleteFor(packageName, channelId)
        pairWeightsCache[AffinityKey(packageName, channelId)] = CacheEntry(null)
        hideCacheInvalidator.invalidateFor(packageName, channelId)
    }

    override suspend fun clearPairWeights() {
        classifierWeightsPairDao.deleteAll()
        pairWeightsCache.clear()
        hideCacheInvalidator.invalidateAll()
    }

    override suspend fun clearContentAffinities() {
        contentAffinityDao.deleteAll()
        contentAffinityCache.clear()
        hideCacheInvalidator.invalidateAll()
    }

    override suspend fun clearAppAffinities() {
        appAffinityDao.deleteAll()
        affinityCache.clear()
        hideCacheInvalidator.invalidateAll()
    }

    override suspend fun clearSenderAffinities() {
        senderAffinityDao.deleteAll()
        senderAffinityCache.clear()
        hideCacheInvalidator.invalidateAll()
    }

    override suspend fun prunePersonalizationOlderThan(thresholdMillis: Long) {
        appAffinityDao.deleteOlderThan(thresholdMillis)
        classifierWeightsPairDao.deleteOlderThan(thresholdMillis)
        contentAffinityDao.deleteOlderThan(thresholdMillis)
        contentAffinityDao.deleteSingletonsOlderThan(thresholdMillis)
        senderAffinityDao.deleteOlderThan(thresholdMillis)
        affinityCache.clear()
        pairWeightsCache.clear()
        contentAffinityCache.clear()
        senderAffinityCache.clear()
        hideCacheInvalidator.invalidateAll()
    }

    override fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>> = classifierWeightsPairDao.observeAll()

    override fun invalidateCaches() {
        weightsCache = null
        affinityCache.clear()
        pairWeightsCache.clear()
        contentAffinityCache.clear()
        senderAffinityCache.clear()
        hideCacheInvalidator.invalidateAll()
    }

    override suspend fun clearAll() {
        appAffinityDao.deleteAll()
        contentAffinityDao.deleteAll()
        senderAffinityDao.deleteAll()
        classifierWeightsDao.upsert(ClassifierWeightsEntity.DEFAULT)
        classifierWeightsPairDao.deleteAll()
        affinityCache.clear()
        contentAffinityCache.clear()
        senderAffinityCache.clear()
        weightsCache = ClassifierWeightsEntity.DEFAULT
        pairWeightsCache.clear()
        hideCacheInvalidator.invalidateAll()
        ongoingSnoozeChannels.clear()
    }
}
