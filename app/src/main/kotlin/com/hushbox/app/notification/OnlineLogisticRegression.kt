package com.hushbox.app.notification

import com.hushbox.app.data.local.ClassifierWeightsEntity
import kotlin.math.exp

/**
 * Инкрементальная (online) логистическая регрессия — чистый Kotlin, без библиотек.
 * `predict` — вероятность "важно" (label=1) по текущим весам. `update` — один шаг SGD
 * на одном примере: `wi += learningRate_i * (label - predicted) * xi`.
 *
 * Learning rate теперь свой на каждый признак, а не общий: `channelImportanceNorm` — декларация
 * самого приложения, её недостоверность уже гасится per-notification через confidence-блендинг
 * в [NotificationFeatureVector.from], поэтому здесь она учится заметно медленнее остальных — иначе
 * один и тот же дрейф компенсировался бы дважды. `affinityNorm` — прямое поведение пользователя,
 * учится быстрее всех.
 *
 * `learningRateMultiplier` в [update] — общий масштаб шага для более уверенных сигналов (например,
 * явная ручная коррекция категории пользователем vs обычное implicit-событие open/dismiss),
 * не меняющий соотношение learning rate между признаками. Итоговые веса всегда ограничиваются
 * диапазоном [WEIGHT_CLAMP_MIN]..[WEIGHT_CLAMP_MAX] — защита от неограниченного дрейфа при частых
 * противоречивых сигналах (особенно актуально при multiplier > 1).
 */
object OnlineLogisticRegression {

    private const val LEARNING_RATE_BIAS = 0.1
    private const val LEARNING_RATE_CHANNEL_IMPORTANCE = 0.02
    private const val LEARNING_RATE_CATEGORY_PRIOR = 0.1
    private const val LEARNING_RATE_AFFINITY = 0.2

    private const val WEIGHT_CLAMP_MIN = -10.0
    private const val WEIGHT_CLAMP_MAX = 10.0

    fun predict(vector: FeatureVector, weights: ClassifierWeightsEntity): Double {
        val z = weights.wBias * vector.bias +
            weights.wChannelImportance * vector.channelImportanceNorm +
            weights.wCategoryPrior * vector.categoryPrior +
            weights.wAffinity * vector.affinityNorm
        return sigmoid(z)
    }

    fun update(
        vector: FeatureVector,
        weights: ClassifierWeightsEntity,
        label: Int,
        timestamp: Long,
        learningRateMultiplier: Double = 1.0,
    ): ClassifierWeightsEntity {
        val error = label - predict(vector, weights)
        val step = error * learningRateMultiplier
        return weights.copy(
            wBias = (weights.wBias + LEARNING_RATE_BIAS * step * vector.bias).clampToWeightRange(),
            wChannelImportance = (weights.wChannelImportance + LEARNING_RATE_CHANNEL_IMPORTANCE * step * vector.channelImportanceNorm).clampToWeightRange(),
            wCategoryPrior = (weights.wCategoryPrior + LEARNING_RATE_CATEGORY_PRIOR * step * vector.categoryPrior).clampToWeightRange(),
            wAffinity = (weights.wAffinity + LEARNING_RATE_AFFINITY * step * vector.affinityNorm).clampToWeightRange(),
            updatedAt = timestamp,
        )
    }

    private fun Double.clampToWeightRange(): Double = coerceIn(WEIGHT_CLAMP_MIN, WEIGHT_CLAMP_MAX)

    private fun sigmoid(z: Double): Double = 1.0 / (1.0 + exp(-z))
}
