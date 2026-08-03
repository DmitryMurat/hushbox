package com.hushbox.app.notification

import com.hushbox.app.data.local.ClassifierWeightsEntity
import kotlin.math.exp

/**
 * Инкрементальная (online) логистическая регрессия — чистый Kotlin, без библиотек.
 * `predict` — вероятность "важно" (label=1) по текущим весам. `update` — один шаг SGD
 * на одном примере: `wi += learningRate * (label - predicted) * xi`.
 */
object OnlineLogisticRegression {

    const val DEFAULT_LEARNING_RATE = 0.1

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
        learningRate: Double = DEFAULT_LEARNING_RATE,
    ): ClassifierWeightsEntity {
        val error = label - predict(vector, weights)
        return weights.copy(
            wBias = weights.wBias + learningRate * error * vector.bias,
            wChannelImportance = weights.wChannelImportance + learningRate * error * vector.channelImportanceNorm,
            wCategoryPrior = weights.wCategoryPrior + learningRate * error * vector.categoryPrior,
            wAffinity = weights.wAffinity + learningRate * error * vector.affinityNorm,
            updatedAt = timestamp,
        )
    }

    private fun sigmoid(z: Double): Double = 1.0 / (1.0 + exp(-z))
}
