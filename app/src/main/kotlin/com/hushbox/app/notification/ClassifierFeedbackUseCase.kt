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
 *
 * `magnitude` — величина инкремента affinity (по умолчанию `1.0`, полноценное событие); меньшие
 * значения — для слабых implicit-сигналов (например, прочтение уже отфильтрованного уведомления
 * внутри приложения, см. [com.hushbox.app.data.repository.NotificationRepositoryImpl.markReadWithFeedback]).
 * `updateWeights = false` пропускает шаг SGD на общих весах — так слабый и неоднозначный сигнал
 * двигает только affinity именно этой пары приложение+канал, не влияя на классификацию остальных
 * приложений через общую модель.
 *
 * `weightMultiplier` (по умолчанию `1.0`) — отдельно от `magnitude` усиливает сам шаг SGD
 * ([OnlineLogisticRegression.update]), не трогая инкремент affinity: явная ручная коррекция
 * категории — более уверенный сигнал, чем implicit open/dismiss, и должна двигать веса заметнее,
 * но частота open/dismiss в `app_affinity` должна отражать реальное поведение, а не то, каким
 * способом получен конкретный сигнал.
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
        magnitude: Double = 1.0,
        updateWeights: Boolean = true,
        weightMultiplier: Double = 1.0,
    ) {
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        when {
            !revert && affinityLabel == 1 -> appAffinityDao.incrementOpen(packageName, channelId, timestamp, magnitude)
            !revert -> appAffinityDao.incrementDismiss(packageName, channelId, timestamp, magnitude)
            affinityLabel == 1 -> appAffinityDao.decrementOpen(packageName, channelId, timestamp, magnitude)
            else -> appAffinityDao.decrementDismiss(packageName, channelId, timestamp, magnitude)
        }

        if (!updateWeights || features == null) return
        val affinity = appAffinityDao.find(packageName, channelId)
        val vector = NotificationFeatureVector.from(features, affinity?.opens ?: 0.0, affinity?.dismissals ?: 0.0)
        val weights = classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT
        val updatedWeights = OnlineLogisticRegression.update(vector, weights, sgdLabel, timestamp, learningRateMultiplier = weightMultiplier)
        classifierWeightsDao.upsert(updatedWeights)
    }
}
