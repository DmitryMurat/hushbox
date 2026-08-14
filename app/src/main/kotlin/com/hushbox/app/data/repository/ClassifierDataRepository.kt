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
    suspend fun getWeights(): ClassifierWeightsEntity
    suspend fun saveWeights(entity: ClassifierWeightsEntity)

    /** Персонализированные веса конкретной пары пакет+канал (см. [ClassifierWeightsPairEntity]) —
     *  `null`, если пара ещё не участвовала в обучении (см. [com.hushbox.app.notification.ClassifierFeedbackUseCase]). */
    suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity?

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

    override suspend fun getWeights(): ClassifierWeightsEntity = classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT

    override suspend fun saveWeights(entity: ClassifierWeightsEntity) = classifierWeightsDao.upsert(entity)

    override suspend fun getPairWeights(packageName: String, channelId: String): ClassifierWeightsPairEntity? =
        classifierWeightsPairDao.get(packageName, channelId)

    override fun observePairWeights(): Flow<List<ClassifierWeightsPairEntity>> = classifierWeightsPairDao.observeAll()
}
