package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Единый шаг обратной связи классификатора: affinity связки приложение+канал ([AppAffinityDao])
 * и, если признаки уведомления известны, один шаг SGD ([OnlineLogisticRegression]) на текущих
 * весах. Раньше этот паттерн был продублирован в [com.hushbox.app.data.repository.NotificationRepositoryImpl]
 * трижды (реальные open/dismiss, ручная коррекция, отмена коррекции) с небольшими вариациями знака.
 *
 * `affinityLabel` определяет, какое действие фиксируется в affinity (1 — "открыто", 0 —
 * "скрыто/дизмисс"), `sgdLabel` — целевую метку для шага SGD. Для реальных open/dismiss и для
 * ручной коррекции они совпадают; для отмены коррекции ([revert] = true) — противоположны, так
 * как отмена компенсирует именно то действие, что применила коррекция, обратным шагом SGD.
 */
@Singleton
class ClassifierFeedbackUseCase @Inject constructor(
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
) {
    suspend fun apply(
        packageName: String,
        features: NotificationFeatureEntity?,
        affinityLabel: Int,
        sgdLabel: Int,
        timestamp: Long,
        revert: Boolean = false,
    ) {
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        when {
            !revert && affinityLabel == 1 -> appAffinityDao.incrementOpen(packageName, channelId, timestamp)
            !revert -> appAffinityDao.incrementDismiss(packageName, channelId, timestamp)
            affinityLabel == 1 -> appAffinityDao.decrementOpen(packageName, channelId, timestamp)
            else -> appAffinityDao.decrementDismiss(packageName, channelId, timestamp)
        }

        if (features == null) return
        val affinity = appAffinityDao.find(packageName, channelId)
        val vector = NotificationFeatureVector.from(features, affinity?.opens ?: 0.0, affinity?.dismissals ?: 0.0)
        val weights = classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT
        val updatedWeights = OnlineLogisticRegression.update(vector, weights, sgdLabel, timestamp)
        classifierWeightsDao.upsert(updatedWeights)
    }
}
