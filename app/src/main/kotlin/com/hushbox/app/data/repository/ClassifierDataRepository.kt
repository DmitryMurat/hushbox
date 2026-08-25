package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationFeatureEntity
import kotlinx.coroutines.flow.Flow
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

    suspend fun getWeights(): ClassifierWeightsEntity

    /** Как [getWeights], но без дефолт-фолбэка — `null` означает, что строки `classifier_weights`
     *  реально ещё нет, а не просто "веса не отличаются от дефолтных". Нужно для снимка состояния
     *  перед ручной коррекцией ([com.hushbox.app.notification.ClassifierAdjustmentSnapshot]) — откат
     *  должен уметь отличить "строки не было" от "были дефолтные значения". */
    suspend fun getRawWeights(): ClassifierWeightsEntity?
    suspend fun saveWeights(entity: ClassifierWeightsEntity)

    /** Персонализированные веса конкретной пары пакет+канал (см. [ClassifierWeightsPairEntity]) —
     *  `null`, если пара ещё не участвовала в обучении (см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]). */
    suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity?
    suspend fun savePairWeights(entity: ClassifierWeightsPairEntity)

    /** Удаляет персонализированные веса этой пары целиком — используется при откате коррекции для
     *  пары, которая до коррекции ещё не обучалась отдельно от общей модели. */
    suspend fun deletePairWeightsFor(packageName: String, channelId: String)

    /** Все пары сразу — для обогащения списка уведомлений, по аналогии с [observeAffinities]. */
    fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>>
}

@Singleton
class ClassifierDataRepositoryImpl @Inject constructor(
    private val notificationFeatureDao: NotificationFeatureDao,
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
) : ClassifierDataRepository {

    override suspend fun saveFeatures(entity: NotificationFeatureEntity) = notificationFeatureDao.upsert(entity)

    override suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity? =
        notificationFeatureDao.findFor(notificationId)

    override suspend fun getFeatures(notificationIds: List<Long>): Map<Long, NotificationFeatureEntity> =
        notificationFeatureDao.findFor(notificationIds).associateBy { it.notificationId }

    override suspend fun getAffinity(packageName: String, channelId: String): AppAffinityEntity? =
        appAffinityDao.find(packageName, channelId)

    override fun observeAffinities(): Flow<List<AppAffinityEntity>> = appAffinityDao.observeAll()

    override suspend fun incrementAffinityOpen(packageName: String, channelId: String, timestamp: Long, magnitude: Double) =
        appAffinityDao.incrementOpen(packageName, channelId, timestamp, magnitude)

    override suspend fun incrementAffinityDismiss(packageName: String, channelId: String, timestamp: Long, magnitude: Double) =
        appAffinityDao.incrementDismiss(packageName, channelId, timestamp, magnitude)

    override suspend fun saveAffinity(entity: AppAffinityEntity) = appAffinityDao.upsert(entity)

    override suspend fun deleteAffinityFor(packageName: String, channelId: String) = appAffinityDao.deleteFor(packageName, channelId)

    override suspend fun getWeights(): ClassifierWeightsEntity = classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT

    override suspend fun getRawWeights(): ClassifierWeightsEntity? = classifierWeightsDao.get()

    override suspend fun saveWeights(entity: ClassifierWeightsEntity) = classifierWeightsDao.upsert(entity)

    override suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity? =
        classifierWeightsPairDao.get(packageName, channelId)

    override suspend fun savePairWeights(entity: ClassifierWeightsPairEntity) = classifierWeightsPairDao.upsert(entity)

    override suspend fun deletePairWeightsFor(packageName: String, channelId: String) = classifierWeightsPairDao.deleteFor(packageName, channelId)

    override fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>> = classifierWeightsPairDao.observeAll()
}
